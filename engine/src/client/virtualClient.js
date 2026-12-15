// ZMF VirtualClient: one independent, Microsoft-authenticated Minecraft Java connection per AI player.
// No graphical client is started. The client keeps the protocol state mineflayer maintains (world chunks,
// entities, inventory, physics) and exposes a compact snapshot for the UI, the agent and the renderer.
import { EventEmitter } from 'node:events'
import { createRequire } from 'node:module'
import { prepareBot } from '../mindcraftBridge.js'
import { logger } from '../util/log.js'
import { sleep } from '../util/ids.js'
const require = createRequire(import.meta.url)
const mineflayer = require('mineflayer')

export const STATES = ['idle', 'authenticating', 'connecting', 'configuring', 'spawned', 'dead', 'reconnecting', 'disconnected', 'kicked', 'banned', 'error']

// Kick reasons that must never trigger an automatic reconnect.
const FINAL_KICK = [
  [/banned|ban(ned)? (from|on)|you are banned/i, 'banned'],
  [/whitelist|white-listed|allowlist|not allowed/i, 'not-allowlisted'],
  [/outdated (client|server)|incompatible|version/i, 'version-mismatch'],
  [/failed to verify username|invalid session|authentication servers/i, 'auth-failed'],
  [/logged in from another location|duplicate login/i, 'duplicate-login'],
  [/eliminat|out of hearts|no hearts|lost all.*hearts|deathban|death ban/i, 'eliminated'],
  [/bot|automat|cheat|hack|flying is not enabled/i, 'anti-cheat-or-rules'],
  [/kicked by an operator|you have been kicked/i, 'operator-kick']
]
const TRANSIENT_KICK = [
  [/server is full|too many players/i, 'server-full'],
  [/connection throttled|please wait before reconnecting/i, 'throttled'],
  [/server (is )?(restarting|closed|stopping)/i, 'server-restart']
]

export function classifyKick (reasonText) {
  for (const [re, kind] of FINAL_KICK) if (re.test(reasonText)) return { kind, final: true }
  for (const [re, kind] of TRANSIENT_KICK) if (re.test(reasonText)) return { kind, final: false }
  return { kind: 'kicked', final: true } // unknown kick: honour it, no automatic reconnect
}

function reasonText (reason) {
  if (reason == null) return ''
  if (typeof reason === 'string') { try { return reasonText(JSON.parse(reason)) } catch { return reason } }
  if (typeof reason === 'object') {
    if (reason.value !== undefined && reason.type) return reasonText(reason.value) // NBT-wrapped
    let s = reason.text ?? reason.translate ?? ''
    if (typeof s === 'object') s = reasonText(s)
    if (Array.isArray(reason.extra)) s += reason.extra.map(reasonText).join('')
    if (Array.isArray(reason.with)) s += ' ' + reason.with.map(reasonText).join(' ')
    return String(s)
  }
  return String(reason)
}

export class VirtualClient extends EventEmitter {
  constructor ({ playerId, server, version, authOptions, createBot = mineflayer.createBot, viewDistance = 6, reconnect = {} }) {
    super()
    this.playerId = playerId
    this.server = server // { host, port, id }
    this.version = version
    this.authOptions = authOptions // from AccountManager.connectionAuthOptions (auth: 'microsoft')
    this.createBotImpl = createBot
    this.viewDistance = viewDistance
    this.reconnectPolicy = { enabled: true, maxAttempts: 5, baseDelayMs: 15000, ...reconnect }
    this.state = 'idle'
    this.bot = null
    this.attempts = 0
    this.lastError = null
    this.lastKick = null
    this.connectedAt = null
    this.chatLog = []
    this.deaths = 0
    this.wantConnected = false
    this.log = logger('client:' + playerId)
  }

  setState (state, info = {}) {
    if (!STATES.includes(state)) throw new Error('bad state ' + state)
    this.state = state
    this.emit('state', { playerId: this.playerId, state, ...info })
  }

  get isOnline () { return this.state === 'spawned' || this.state === 'dead' }

  async connect () {
    if (this.bot) return
    this.wantConnected = true
    this.lastError = null
    this.setState('authenticating')
    const options = {
      host: this.server.host,
      port: this.server.port,
      version: this.version,
      viewDistance: this.viewDistance,
      checkTimeoutInterval: 60000,
      hideErrors: true,
      respawn: false, // the agent decides when to respawn (and the UI shows the death screen state)
      logErrors: false,
      ...this.authOptions
    }
    let bot
    try {
      bot = this.createBotImpl(options)
    } catch (e) {
      this.lastError = e.message
      this.setState('error', { error: e.message })
      throw e
    }
    this.bot = bot
    prepareBot(bot)
    this._wire(bot)
    return new Promise((resolve, reject) => {
      const onSpawn = () => { cleanup(); resolve(this.snapshot()) }
      const onEnd = (why) => { cleanup(); reject(new Error(this.lastKick?.text || this.lastError || why || 'connection ended before spawn')) }
      const cleanup = () => { this.off('spawned', onSpawn); this.off('ended', onEnd) }
      this.once('spawned', onSpawn)
      this.once('ended', onEnd)
    })
  }

  _wire (bot) {
    const c = bot._client
    c.on('connect', () => this.setState('connecting'))
    c.on('session', () => this.emit('session', { playerId: this.playerId, name: c.username }))
    c.on('state', (s) => { if (s === 'configuration') this.setState('configuring') })
    bot.once('login', () => {
      this.log.info(`logged in as ${bot.username} (protocol ${bot.protocolVersion}, ${bot.version})`)
      this.emit('login', { playerId: this.playerId, username: bot.username, version: bot.version })
    })
    bot.on('spawn', () => {
      const first = this.state !== 'dead'
      this.attempts = 0
      this.connectedAt ||= Date.now()
      this.setState('spawned')
      if (first) this.emit('spawned', this.snapshot())
      else this.emit('respawned', this.snapshot())
    })
    bot.on('death', () => {
      this.deaths++
      this.setState('dead')
      this.emit('death', { playerId: this.playerId, position: bot.entity?.position?.clone?.(), dimension: bot.game?.dimension })
    })
    bot.on('health', () => this.emit('health', { playerId: this.playerId, health: bot.health, food: bot.food, saturation: bot.foodSaturation }))
    bot.on('messagestr', (text, position, jsonMsg, sender) => {
      const entry = { t: Date.now(), text, position, sender: sender || null }
      this.chatLog.push(entry)
      if (this.chatLog.length > 300) this.chatLog.shift()
      this.emit('message', { playerId: this.playerId, ...entry, json: jsonMsg?.json ?? null })
    })
    bot.on('chat', (username, message) => {
      if (username === bot.username) return
      this.emit('chat', { playerId: this.playerId, from: username, message })
    })
    bot.on('whisper', (username, message) => this.emit('whisper', { playerId: this.playerId, from: username, message }))
    bot.on('resourcePack', () => {
      // Server resource packs: accepted (the vanilla default prompt answer for a required pack). Assets
      // are not downloaded by the engine; BlockRender uses its own palette (see docs/RENDERING.md).
      try { bot.acceptResourcePack() } catch {}
      this.emit('resourcePack', { playerId: this.playerId })
    })
    bot.on('kicked', (reason, loggedIn) => {
      const text = reasonText(reason)
      const cls = classifyKick(text)
      this.lastKick = { t: Date.now(), text, loggedIn, ...cls }
      this.log.warn(`kicked: ${text} [${cls.kind}]`)
      this.emit('kicked', { playerId: this.playerId, ...this.lastKick })
    })
    bot.on('error', (e) => {
      this.lastError = e?.message || String(e)
      this.log.warn('error: ' + this.lastError)
      this.emit('clientError', { playerId: this.playerId, error: this.lastError })
    })
    bot.on('zmf:parseWarning', msg => this.emit('parseWarning', { playerId: this.playerId, msg }))
    bot.on('end', (why) => this._onEnd(why))
  }

  async _onEnd (why) {
    const kick = this.lastKick && Date.now() - this.lastKick.t < 5000 ? this.lastKick : null
    this.bot?.removeAllListeners()
    this.bot = null
    this.connectedAt = null
    let next = 'disconnected'
    if (kick) next = kick.kind === 'banned' ? 'banned' : 'kicked'
    else if (this.lastError && this.wantConnected) next = 'error'
    this.setState(next, { reason: kick?.text || this.lastError || why })
    this.emit('ended', why)
    if (!this.wantConnected || !this.reconnectPolicy.enabled) return
    if (kick?.final) { this.wantConnected = false; return }
    if (/session expired|re-authenticate|EAUTHCONFIG/i.test(this.lastError || '')) { this.wantConnected = false; return }
    if (this.attempts >= this.reconnectPolicy.maxAttempts) { this.wantConnected = false; this.log.warn('giving up reconnecting'); return }
    this.attempts++
    const delay = this.reconnectPolicy.baseDelayMs * Math.pow(2, this.attempts - 1) * (kick?.kind === 'throttled' ? 2 : 1)
    this.setState('reconnecting', { attempt: this.attempts, delayMs: delay })
    await sleep(delay)
    if (!this.wantConnected || this.bot) return
    this.connect().catch(() => {})
  }

  respawn () {
    if (this.state !== 'dead' || !this.bot) return false
    this.bot.respawn()
    return true
  }

  say (text) {
    if (!this.bot || !this.isOnline) throw new Error('not connected')
    const clean = String(text).replace(/[\r\n§]/g, ' ').slice(0, 256)
    if (clean.startsWith('/')) throw new Error('commands must go through the command allowlist')
    this.bot.chat(clean)
  }

  // Runs a server command the user explicitly allowed for this server (e.g. /spawn, /msg).
  command (text, allowlist = []) {
    if (!this.bot || !this.isOnline) throw new Error('not connected')
    const cmd = String(text).replace(/^\//, '').split(/\s+/)[0].toLowerCase()
    if (!allowlist.map(s => s.toLowerCase()).includes(cmd)) throw new Error(`/${cmd} is not on this server's command allowlist`)
    this.bot.chat('/' + String(text).replace(/^\//, '').replace(/[\r\n§]/g, ' ').slice(0, 255))
  }

  async disconnect (reason = 'ZMF: disconnected by user') {
    this.wantConnected = false
    const bot = this.bot
    if (!bot) { if (this.state !== 'idle') this.setState('disconnected'); return }
    try { bot.pathfinder?.stop() } catch {}
    bot.quit(reason)
    await new Promise(resolve => { const t = setTimeout(resolve, 3000); bot.once('end', () => { clearTimeout(t); resolve() }) })
    if (this.bot === bot) { this.bot = null; this.setState('disconnected') }
  }

  // Immediate teardown with no graceful quit (emergency stop).
  kill () {
    this.wantConnected = false
    try { this.bot?._client?.socket?.destroy() } catch {}
    try { this.bot?.end?.('emergency stop') } catch {}
  }

  snapshot () {
    const bot = this.bot
    const base = { playerId: this.playerId, state: this.state, server: this.server.id, lastError: this.lastError, lastKick: this.lastKick, attempts: this.attempts, deaths: this.deaths }
    if (!bot || !bot.entity) return base
    const p = bot.entity.position
    const inv = bot.inventory?.items?.() || []
    return {
      ...base,
      username: bot.username,
      uuid: bot.player?.uuid || null,
      version: bot.version,
      dimension: bot.game?.dimension,
      gameMode: bot.game?.gameMode,
      position: { x: +p.x.toFixed(2), y: +p.y.toFixed(2), z: +p.z.toFixed(2) },
      yaw: bot.entity.yaw,
      pitch: bot.entity.pitch,
      onGround: bot.entity.onGround,
      health: bot.health,
      maxHealth: maxHealthOf(bot),
      food: bot.food,
      saturation: bot.foodSaturation,
      xpLevel: bot.experience?.level,
      heldItem: bot.heldItem ? { name: bot.heldItem.name, count: bot.heldItem.count } : null,
      quickBarSlot: bot.quickBarSlot,
      hotbar: Array.from({ length: 9 }, (_, i) => { const it = bot.inventory?.slots?.[36 + i]; return it ? { name: it.name, count: it.count } : null }),
      armor: [5, 6, 7, 8].map(s => bot.inventory?.slots?.[s]?.name || null),
      inventory: inv.map(i => ({ name: i.name, count: i.count })),
      timeOfDay: bot.time?.timeOfDay,
      day: bot.time?.day,
      isRaining: bot.isRaining,
      loadedChunks: Object.keys(bot.world?.async?.columns || bot.world?.columns || {}).length,
      nearbyEntities: Object.values(bot.entities || {}).filter(e => e !== bot.entity && e.position && e.position.distanceTo(p) < 32).length,
      connectedAt: this.connectedAt
    }
  }
}

export function maxHealthOf (bot) {
  const attrs = bot.entity?.attributes || {}
  const a = attrs['generic.max_health'] || attrs['minecraft:max_health'] || attrs['minecraft:generic.max_health'] || attrs['generic.maxHealth'] || attrs.max_health
  if (a && typeof a.value === 'number') {
    let v = a.value
    let mulBase = 0; let mulTotal = 1
    for (const m of a.modifiers || []) {
      const op = m.operation
      if (op === 0 || op === 'add_value') v += m.amount
      else if (op === 1 || op === 'add_multiplied_base') mulBase += m.amount
      else if (op === 2 || op === 'add_multiplied_total') mulTotal *= 1 + m.amount
    }
    return (v + a.value * mulBase) * mulTotal
  }
  return 20
}
