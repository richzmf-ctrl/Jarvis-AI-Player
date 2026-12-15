// Roster-level control of VirtualClients: connect one / selected / all with a controlled login
// sequence, disconnect, pause/resume agent decisions, diagnostics and emergency stop.
import { EventEmitter } from 'node:events'
import { VirtualClient } from './virtualClient.js'
import { logger } from '../util/log.js'
import { sleep } from '../util/ids.js'

const log = logger('clients')

export class ClientManager extends EventEmitter {
  constructor ({ maxClients = 5, loginSpacingMs = 6000, createBot } = {}) {
    super()
    this.maxClients = maxClients // V0.1.0 target is 5; raise after device benchmarks
    this.loginSpacingMs = loginSpacingMs
    this.createBot = createBot // injected only by tests; production uses mineflayer.createBot
    this.clients = new Map()
    this.stopped = false
  }

  get (playerId) { return this.clients.get(playerId) || null }
  list () { return [...this.clients.values()] }
  online () { return this.list().filter(c => c.isOnline) }

  ensure ({ playerId, server, version, authOptions, viewDistance }) {
    let c = this.clients.get(playerId)
    if (c && (c.server.id !== server.id || c.version !== version)) {
      if (c.bot) throw new Error(`${playerId} is connected to another server; disconnect first`)
      this.clients.delete(playerId); c = null
    }
    if (!c) {
      const active = this.list().filter(x => x.bot).length
      if (active >= this.maxClients) throw new Error(`client limit reached (${this.maxClients})`)
      c = new VirtualClient({ playerId, server, version, authOptions, viewDistance, createBot: this.createBot })
      for (const ev of ['state', 'spawned', 'respawned', 'death', 'health', 'message', 'chat', 'whisper', 'kicked', 'clientError', 'login', 'session', 'parseWarning', 'resourcePack']) {
        c.on(ev, data => this.emit(ev, data))
      }
      this.clients.set(playerId, c)
    } else {
      c.authOptions = authOptions
    }
    return c
  }

  async connect (spec) {
    if (this.stopped) throw new Error('emergency stop is active; clear it in Diagnostics first')
    const c = this.ensure(spec)
    return c.connect()
  }

  // Controlled login sequence: one at a time, spaced, stops early on a server-wide failure.
  async connectSequence (specs, { onProgress } = {}) {
    const results = []
    for (let i = 0; i < specs.length; i++) {
      if (this.stopped) break
      const spec = specs[i]
      onProgress?.({ index: i, total: specs.length, playerId: spec.playerId, phase: 'connecting' })
      try {
        const snap = await this.connect(spec)
        results.push({ playerId: spec.playerId, ok: true, snapshot: snap })
        onProgress?.({ index: i, total: specs.length, playerId: spec.playerId, phase: 'spawned' })
      } catch (e) {
        results.push({ playerId: spec.playerId, ok: false, error: e.message })
        onProgress?.({ index: i, total: specs.length, playerId: spec.playerId, phase: 'failed', error: e.message })
        const kick = this.get(spec.playerId)?.lastKick
        if (kick && ['version-mismatch', 'not-allowlisted', 'server-full'].includes(kick.kind) && i === 0) {
          log.warn(`stopping login sequence: ${kick.kind}`)
          break
        }
      }
      if (i < specs.length - 1) await sleep(this.loginSpacingMs)
    }
    return results
  }

  async disconnect (playerId, reason) { await this.get(playerId)?.disconnect(reason) }

  async disconnectAll (reason = 'ZMF: session ended') {
    await Promise.all(this.list().map(c => c.disconnect(reason).catch(() => {})))
  }

  emergencyStop () {
    this.stopped = true
    for (const c of this.list()) c.kill()
    log.warn('EMERGENCY STOP: all connections destroyed')
    this.emit('emergencyStop', { t: Date.now() })
  }

  clearEmergencyStop () { this.stopped = false }

  diagnostics () {
    return this.list().map(c => {
      const s = c.snapshot()
      const client = c.bot?._client
      return {
        ...s,
        protocolState: client?.state || null,
        compressionThreshold: client?.compressionThreshold ?? null,
        encrypted: !!client?.cipher,
        latencyMs: c.bot?.player?.ping ?? null,
        reconnectPolicy: c.reconnectPolicy
      }
    })
  }
}
