// ZMF MindCraft engine: composition root and RPC surface used by the iOS host.
import fs from 'node:fs'
import path from 'node:path'
import { JsonStore } from './util/store.js'
import { logger, recentLogs, setLogSink } from './util/log.js'
import { newId, sleep } from './util/ids.js'
import { AccountManager, bridgeKeychain, memoryKeychain } from './accounts.js'
import { defaultServerProfile, probeServer, permissionProblem, HOSTING_NOTES } from './servers.js'
import { LiveVerification, supportedVersions, PRIMARY_TARGET } from './compat.js'
import { ClientManager } from './client/clientManager.js'
import { maxHealthOf } from './client/virtualClient.js'
import { configureMindcraft } from './mindcraftBridge.js'
import { AgentRuntime } from './agent/agent.js'
import { InferenceScheduler, hostBackend } from './agent/inference.js'
import { normalizeProfile, lifestealSeason1Roster } from './agent/personality.js'
import { ACTIONS, DISABLED_MINDCRAFT_COMMANDS } from './agent/skillRegistry.js'
import { PlayerDNA } from './memory/playerDNA.js'
import { LifestealTracker } from './season/lifesteal.js'
import { Journal } from './season/journal.js'
import { evaluate as chronosEvaluate } from './chronos.js'
import { WorldMap } from './world/worldMap.js'
import { PovFeed } from './render/povFeed.js'

export const ENGINE_VERSION = '0.1.0'
const log = logger('engine')

const DEFAULT_SETTINGS = {
  auth: { mode: 'azure', azureClientId: '' },
  maxClients: 5,
  loginSpacingMs: 6000,
  viewDistance: 6,
  reasoningScale: 1,
  humans: ['Zachary'],
  povHz: 8,
  snapshotHz: 1,
  chronosEnabled: false,
  activeServerId: null,
  activeSeasonId: null
}

class ChatLimiter {
  constructor (perSec = 0.5, burst = 2) { this.tokens = burst; this.burst = burst; this.perSec = perSec; this.t = Date.now() }
  take () {
    const now = Date.now(); this.tokens = Math.min(this.burst, this.tokens + (now - this.t) / 1000 * this.perSec); this.t = now
    if (this.tokens < 1) return false
    this.tokens -= 1; return true
  }
}

export class Engine {
  constructor ({ dataDir, bridge = null, keychain, createBot, inferenceBackend } = {}) {
    this.dataDir = dataDir
    this.bridge = bridge
    this.store = new JsonStore(path.join(dataDir, 'state'))
    this.settings = { ...DEFAULT_SETTINGS, ...this.store.read('settings', {}) }
    this.servers = this.store.read('servers', []).map(defaultServerProfile)
    this.players = this.store.read('players', []).map(normalizeProfile)
    this.seasons = this.store.read('seasons', [])
    this.plans = this.store.read('plans', defaultPlans())
    this.live = new LiveVerification(this.store)
    this.model = { ready: false, name: null }
    configureMindcraft({ bot_view_distance: this.settings.viewDistance })

    this.accounts = new AccountManager({
      store: this.store,
      keychain: keychain || (bridge ? bridgeKeychain(bridge) : memoryKeychain()),
      events: (n, d) => this.emit(n, d),
      getAuthConfig: () => this.settings.auth
    })
    this.clients = new ClientManager({ maxClients: this.settings.maxClients, loginSpacingMs: this.settings.loginSpacingMs, createBot })
    this.scheduler = new InferenceScheduler({ backend: inferenceBackend || (bridge ? hostBackend(bridge) : async () => { throw new Error('no inference backend') }) })
    this.agents = new Map()
    this.memories = new Map()
    this.chatLimiter = new ChatLimiter()
    this.map = new WorldMap({ emit: (n, d) => this.emit(n, d) })
    this.pov = new PovFeed()
    this.povSelected = null
    this.journals = new Map()
    this.lifesteal = new LifestealTracker({
      journal: { add: e => this.journal()?.add(e) ?? e },
      rosterNames: () => this._rosterNames(),
      aiNames: () => this.players.map(p => p.characterName)
    })
    this.lifesteal.load(this.store.read('lifesteal', null))
    this.recording = null
    this.timers = []
    this._wireClients()
    if (bridge) setLogSink(e => { if (e.level !== 'debug') bridge.emitEvent('log', e) })
  }

  emit (name, data) { this.bridge?.emitEvent(name, data) }

  // ---------------- persistence ----------------
  saveSettings () { this.store.write('settings', this.settings) }
  saveServers () { this.store.write('servers', this.servers) }
  savePlayers () { this.store.write('players', this.players) }
  saveSeasons () { this.store.write('seasons', this.seasons) }
  saveAll () {
    this.saveSettings(); this.saveServers(); this.savePlayers(); this.saveSeasons()
    this.store.write('lifesteal', this.lifesteal.toJSON())
    for (const m of this.memories.values()) m.flush()
  }

  server (id) { return this.servers.find(s => s.id === id) || null }
  player (id) { return this.players.find(p => p.id === id) || null }
  playerByName (name) { return this.players.find(p => p.characterName === name || this.clients.get(p.id)?.bot?.username === name) || null }
  season (id = this.settings.activeSeasonId) { return this.seasons.find(s => s.id === id) || null }
  journal (seasonId = this.settings.activeSeasonId) {
    if (!seasonId) return null
    if (!this.journals.has(seasonId)) this.journals.set(seasonId, new Journal(path.join(this.dataDir, 'journals'), seasonId, e => this._onJournal(e)))
    return this.journals.get(seasonId)
  }

  memory (playerId) {
    if (!this.memories.has(playerId)) {
      const p = this.player(playerId)
      this.memories.set(playerId, new PlayerDNA(this.store, playerId, p?.characterName))
    }
    return this.memories.get(playerId)
  }

  _rosterNames () {
    const s = this.season()
    const ai = s ? s.roster.map(id => this.clients.get(id)?.bot?.username || this.player(id)?.characterName).filter(Boolean) : this.players.map(p => p.characterName)
    return ai.concat(s?.humans || this.settings.humans)
  }

  // ---------------- client wiring ----------------
  _wireClients () {
    const c = this.clients
    c.on('state', d => { this.emit('client.state', d); if (d.state === 'spawned') this._onSpawned(d.playerId) })
    c.on('kicked', d => {
      const name = this.clients.get(d.playerId)?.bot?.username || this.player(d.playerId)?.characterName
      this.lifesteal.onKick({ name, text: d.text, kind: d.kind })
      this.journal()?.add({ type: 'kick', player: name, kind: d.kind, text: d.text, source: 'kick reason' })
      this.emit('client.kicked', d)
    })
    c.on('message', d => {
      const client = this.clients.get(d.playerId)
      const json = d.json
      this.lifesteal.onServerMessage({ text: d.text, json, heardBy: client?.bot?.username })
      if (this.recording) this._recordReplay({ k: 'chat', p: d.playerId, text: d.text })
      this.emit('client.message', { playerId: d.playerId, text: d.text, t: d.t })
    })
    c.on('death', d => {
      const client = this.clients.get(d.playerId)
      const name = client?.bot?.username
      const pos = d.position
      if (pos) this.map.addMarker({ type: 'death', name, x: pos.x, y: pos.y, z: pos.z, dim: d.dimension })
      this.emit('client.death', d)
    })
    c.on('emergencyStop', d => this.emit('clients.emergencyStop', d))
    c.on('parseWarning', d => this.emit('client.parseWarning', d))
  }

  _onSpawned (playerId) {
    const client = this.clients.get(playerId)
    const bot = client?.bot
    if (!bot || bot._zmfWired) return
    bot._zmfWired = true
    const srv = this.server(client.server.id)
    this.live.record(client.server.id, { protocol: bot.protocolVersion, stage: 'spawned', ok: true })
    if (srv) { srv.lastStatus = { ...(srv.lastStatus || {}), lastSpawn: Date.now() }; this.saveServers() }
    bot.on('chunkColumnLoad', (p) => { try { this.map.ingestColumn(bot, p.x >> 4, p.z >> 4) } catch {} })
    for (const key of Object.keys(bot.world?.async?.columns || {})) {
      const [x, z] = key.split(',').map(Number); try { this.map.ingestColumn(bot, x, z) } catch {}
    }
    bot.on('blockUpdate', (oldB, newB) => {
      if (this.povSelected === playerId && newB) this.emit('pov.blockUpdate', { playerId, x: newB.position.x, y: newB.position.y, z: newB.position.z, name: newB.name })
    })
    bot.on('entityAttributes', (e) => {
      if (e === bot.entity) {
        const mh = maxHealthOf(bot)
        this.lifesteal.onMaxHealth(bot.username, mh)
      }
    })
    bot.on('entitySwingArm', (e) => { if (e === bot.entity) bot._zmfSwing = Date.now() })
    const mh = maxHealthOf(bot); this.lifesteal.onMaxHealth(bot.username, mh)
  }

  // ---------------- connection ----------------
  _connectSpec (playerId) {
    const p = this.player(playerId)
    if (!p) throw new Error('unknown player ' + playerId)
    if (!p.accountId) throw new Error(`${p.characterName} has no Microsoft account assigned`)
    const srv = this.server(this.settings.activeServerId)
    if (!srv) throw new Error('select a server first')
    const problem = permissionProblem(srv)
    if (problem) throw new Error(problem)
    const st = srv.lastStatus
    const version = st?.compat?.clientVersion || PRIMARY_TARGET.minecraftVersion
    if (st?.compat && st.compat.level === 'unsupported') throw new Error(`server version not supported: ${st.compat.label}`)
    const host = st?.endpoint?.host || srv.address
    const port = st?.endpoint?.port || srv.port || 25565
    const authOptions = this.accounts.connectionAuthOptions(p.accountId, {
      onMsaCode: () => { throw new Error('session expired: re-authenticate this account in Microsoft Accounts') }
    })
    return { playerId, server: { id: srv.id, host, port }, version, authOptions, viewDistance: this.settings.viewDistance }
  }

  async connectPlayer (playerId) {
    const spec = this._connectSpec(playerId)
    try {
      const snap = await this.clients.connect(spec)
      this.startAgent(playerId)
      return snap
    } catch (e) {
      this.live.record(spec.server.id, { protocol: null, stage: 'connect', ok: false, error: e.message })
      throw e
    }
  }

  async connectPlayers (playerIds, onProgress) {
    const specs = []
    const errors = []
    for (const id of playerIds) { try { specs.push(this._connectSpec(id)) } catch (e) { errors.push({ playerId: id, ok: false, error: e.message }) } }
    const results = await this.clients.connectSequence(specs, { onProgress })
    for (const r of results) if (r.ok) this.startAgent(r.playerId)
    return errors.concat(results)
  }

  async disconnectPlayer (playerId) { this.stopAgent(playerId); await this.clients.disconnect(playerId) }
  async disconnectAll () { for (const id of [...this.agents.keys()]) this.stopAgent(id); await this.clients.disconnectAll(); this.saveAll() }

  emergencyStop () {
    for (const id of [...this.agents.keys()]) this.stopAgent(id)
    this.clients.emergencyStop()
    this.journal()?.add({ type: 'emergencyStop', source: 'user' })
    this.saveAll()
  }

  // ---------------- agents ----------------
  _agentCtx () {
    const self = this
    return {
      permissions (playerId) {
        const srv = self.server(self.settings.activeServerId)
        const season = self.season()
        return { pvp: !!srv?.permission?.pvpAllowed && (season ? season.rules?.pvp !== false : true) }
      },
      plans: () => self.plans,
      chatLimiter: this.chatLimiter,
      isHuman: (name) => (self.settings.humans || []).includes(name) || (self.season()?.humans || []).includes(name) || !self.playerByName(name),
      modelReady: () => self.model.ready,
      reasoningScale: () => self.settings.reasoningScale * (self.scheduler.thermal === 'serious' ? 2 : self.scheduler.thermal === 'critical' ? 4 : 1),
      maxHealth: (playerId) => { const b = self.clients.get(playerId)?.bot; return b ? maxHealthOf(b) : 20 },
      lastDeathMessageFor: (name) => self.lifesteal.lastDeathMessageFor(name),
      isEliminated: (name) => self.lifesteal.isEliminated(name),
      seasonContext: (playerId) => self._seasonContext(playerId),
      emit: (n, d) => self._agentEvent(n, d)
    }
  }

  _seasonContext (playerId) {
    const s = this.season()
    if (!s || s.status !== 'running') return ''
    const me = this.clients.get(playerId)?.bot?.username
    const standings = this.lifesteal.standings().slice(0, 8).map(p => `${p.name}${p.hearts != null && p.name === me ? ` ${p.hearts} hearts` : ''} K${p.kills}/D${p.deaths}${p.eliminated ? ' (eliminated)' : ''}`)
    return `Season: ${s.name}. Lifesteal rules: killing a player takes a heart from them; dying to a player loses one. Known scores: ${standings.join(', ') || 'none yet'}.`
  }

  _agentEvent (name, data) {
    if (name === 'social') {
      const type = { alliance: 'alliance', allianceEnded: 'allianceEnded', betrayal: 'betrayal', war: 'war', meeting: 'meeting' }[data.kind] || 'social'
      this.journal()?.add({ type, ...data, source: 'agent chat (declared in game)' })
    } else if (name === 'battle') {
      this.map.addMarker({ type: 'battle', x: data.position.x, y: data.position.y, z: data.position.z, a: data.attacker, b: data.target })
      this.journal()?.add({ type: 'battleStarted', attacker: data.attacker, target: data.target, source: 'agent action' })
    }
    this.emit('agent.' + name, data)
  }

  startAgent (playerId) {
    if (this.agents.has(playerId)) return this.agents.get(playerId)
    const client = this.clients.get(playerId)
    const profile = this.player(playerId)
    if (!client || !profile) return null
    const agent = new AgentRuntime({ profile, client, memory: this.memory(playerId), scheduler: this.scheduler, ctx: this._agentCtx() })
    for (const ev of ['status', 'decision', 'action', 'actionResult', 'reflex']) agent.on(ev, d => this.emit('agent.' + ev, d))
    if (this.season()?.status === 'paused') agent.pause()
    agent.start()
    this.agents.set(playerId, agent)
    return agent
  }

  stopAgent (playerId) { const a = this.agents.get(playerId); if (a) { a.stop(); this.agents.delete(playerId) } }

  // ---------------- seasons ----------------
  createLifestealSeason1 ({ serverId } = {}) {
    const roster = lifestealSeason1Roster()
    for (const r of roster) {
      const existing = this.players.find(p => p.characterName === r.characterName)
      if (!existing) this.players.push(r)
    }
    this.savePlayers()
    const ids = ['Asher', 'Kai', 'Rowan', 'Theo', 'Jasper'].map(n => this.players.find(p => p.characterName === n).id)
    let s = this.seasons.find(x => x.preset === 'lifesteal-s1')
    if (!s) {
      s = {
        id: newId('season_'), name: 'LIFESTEAL SMP — SEASON 1', preset: 'lifesteal-s1', serverId: serverId || this.settings.activeServerId,
        status: 'draft', roster: ids, humans: ['Zachary'], includeHuman: true,
        rules: { pvp: true, lifesteal: { mechanism: 'server plugin or datapack', note: 'Hearts come from the server; ZMF never simulates transfers.' } },
        events: [], createdAt: Date.now(), launchLog: []
      }
      this.seasons.push(s)
    }
    this.saveSeasons()
    return s
  }

  async launchSeason (seasonId, { onStep } = {}) {
    const s = this.season(seasonId) || this.seasons.find(x => x.id === seasonId)
    if (!s) throw new Error('unknown season')
    const steps = []
    const step = (id, ok, detail) => { const e = { id, ok, detail, t: Date.now() }; steps.push(e); onStep?.(e); this.emit('season.launchStep', { seasonId: s.id, ...e }); return ok }
    this.settings.activeSeasonId = s.id
    this.settings.activeServerId = s.serverId || this.settings.activeServerId
    this.saveSettings()
    const srv = this.server(this.settings.activeServerId)
    if (!srv) { step('server', false, 'No server selected for this season.'); return this._launchDone(s, steps, false) }
    const perm = permissionProblem(srv)
    if (perm) { step('permission', false, perm); return this._launchDone(s, steps, false) }
    step('permission', true, 'Owner and host permission confirmed by user.')

    const status = await probeServer(srv)
    srv.lastStatus = status; this.saveServers()
    if (!step('online', status.online, status.online ? `${status.versionName}, ${status.latencyMs} ms` : (status.error || 'Server is offline. Start it from your host panel.'))) return this._launchDone(s, steps, false)
    const compatOk = status.compat.level === 'primary' || status.compat.level === 'upstream'
    if (!step('version', compatOk, status.compat.label + (status.compat.level === 'upstream' ? ' (not the 26.4 target)' : ''))) return this._launchDone(s, steps, false)

    const accountProblems = []
    for (const id of s.roster) {
      const p = this.player(id)
      if (!p?.accountId) { accountProblems.push(`${p?.characterName || id}: no account`); continue }
      const a = await this.accounts.verify(p.accountId)
      if (a.status !== 'active') accountProblems.push(`${p.characterName}: account ${a.status}${a.lastError ? ' (' + a.lastError + ')' : ''}`)
    }
    const uuids = new Set(s.roster.map(id => this.accounts.get(this.player(id)?.accountId)?.uuid).filter(Boolean))
    if (uuids.size !== s.roster.length) accountProblems.push('every founding player needs a different Minecraft account')
    if (!step('accounts', accountProblems.length === 0, accountProblems.length ? accountProblems.join('; ') : `${s.roster.length} verified Java accounts`)) return this._launchDone(s, steps, false)

    const free = status.players?.max != null ? status.players.max - (status.players.online || 0) : null
    if (!step('capacity', free == null || free >= s.roster.length, free == null ? 'Server did not report capacity.' : `${free} free slots for ${s.roster.length} players`)) return this._launchDone(s, steps, false)

    this.journal(s.id).add({ type: 'seasonLaunch', season: s.name, server: srv.address, version: status.versionName, source: 'user' })
    const results = await this.connectPlayers(s.roster, (pr) => this.emit('season.loginProgress', { seasonId: s.id, ...pr }))
    const spawned = results.filter(r => r.ok)
    for (const r of results) this.journal(s.id).add({ type: r.ok ? 'playerJoined' : 'playerJoinFailed', player: this.player(r.playerId)?.characterName, error: r.error || null, source: r.ok ? 'server spawn' : 'connection' })
    if (!step('login', spawned.length === s.roster.length, `${spawned.length}/${s.roster.length} players spawned`)) {
      if (spawned.length === 0) return this._launchDone(s, steps, false)
    }
    // Opening event: each founder gets its ambition as long-term goal and an opening objective.
    for (const id of s.roster) {
      const p = this.player(id); const mem = this.memory(id)
      mem.setObjective('longTerm', p.ambitions || 'Win the season')
      mem.setObjective('current', 'Opening day: gather wood, make tools, find food and shelter before night.')
      mem.data.seasons.push({ seasonId: s.id, joined: Date.now() }); mem.save()
    }
    this.journal(s.id).add({ type: 'openingEvent', text: 'Season 1 begins. Founders spawned and started their opening objectives.', players: spawned.map(r => this.player(r.playerId)?.characterName), source: 'engine' })
    s.status = 'running'; s.launchedAt = Date.now()
    step('agents', true, 'Autonomous survival objectives active.')
    return this._launchDone(s, steps, true)
  }

  _launchDone (s, steps, ok) {
    s.launchLog = (s.launchLog || []).concat([{ t: Date.now(), ok, steps }]).slice(-20)
    this.saveSeasons()
    return { ok, steps, season: s }
  }

  _onJournal (e) {
    this.emit('journal.event', e)
    this.store.writeSoon('lifesteal', () => this.lifesteal.toJSON())
    if (e.type === 'kill' || e.type === 'death') {
      const victim = this.playerByName(e.victim)
      if (victim) {
        const client = this.clients.get(victim.id)
        const p = client?.bot?.entity?.position
        if (p) this.map.addMarker({ type: e.type === 'kill' ? 'battle' : 'death', name: e.victim, killer: e.killer, x: p.x, y: p.y, z: p.z, dim: client.bot.game?.dimension })
      }
      if (e.killer) {
        const killer = this.playerByName(e.killer)
        if (killer) { const m = this.memory(killer.id); m.data.stats.playersKilled++; m.recordBattle({ opponent: e.victim, outcome: 'won' }) }
        if (victim) this.memory(victim.id).recordBattle({ opponent: e.killer, outcome: 'lost' })
      }
    }
  }

  recap (seasonId) {
    const j = this.journal(seasonId)
    const s = this.seasons.find(x => x.id === seasonId)
    if (!j || !s) throw new Error('unknown season')
    const ev = j.list({ limit: 5000 })
    const count = t => ev.filter(e => e.type === t).length
    const lines = [`${s.name}`, `${ev.length} journal events since ${s.launchedAt ? new Date(s.launchedAt).toLocaleString() : 'creation'}.`,
      `Server-confirmed: ${count('kill')} player kills, ${count('death')} other deaths, ${count('elimination')} eliminations, ${count('revival')} revivals, ${count('heartGained') + count('heartLost')} heart changes.`,
      `Declared in chat by players: ${count('alliance')} alliances, ${count('betrayal')} betrayals, ${count('war')} wars, ${count('meeting')} meetings.`]
    for (const e of ev.filter(x => ['kill', 'elimination', 'alliance', 'betrayal', 'war', 'revival'].includes(x.type)).slice(-25)) {
      lines.push(`• ${new Date(e.t).toLocaleString()}: ${e.text || `${e.type} ${e.a || e.killer || e.player || ''} ${e.b || e.victim || ''}`.trim()} [${e.source}]`)
    }
    lines.push('Standings (server data only):')
    for (const p of this.lifesteal.standings()) lines.push(`  ${p.name}: ${p.hearts != null ? p.hearts + ' hearts (' + p.heartsSource + ')' : 'hearts unknown'}, ${p.kills} kills, ${p.deaths} deaths${p.eliminated ? ', eliminated' : ''}`)
    return { text: lines.join('\n'), events: ev.length, generatedBy: 'journal (deterministic)' }
  }

  // ---------------- chronos ----------------
  async chronosTick () {
    if (!this.settings.chronosEnabled || this.clients.stopped) return null
    const s = this.season()
    const profiles = (s ? s.roster.map(id => this.player(id)) : this.players).filter(Boolean)
    const plan = chronosEvaluate({ profiles, events: s?.events || [], objectiveBias: (id) => { const a = this.agents.get(id); return a?.current ? 0.5 : 0 } })
    const toConnect = []
    for (const [id, want] of Object.entries(plan)) {
      const c = this.clients.get(id)
      const online = !!c?.bot
      if (want.online && !online && this.player(id)?.accountId) toConnect.push(id)
      if (!want.online && online) { this.journal()?.add({ type: 'scheduledLogout', player: this.player(id)?.characterName, reason: want.reason, source: 'chronos' }); await this.disconnectPlayer(id) }
    }
    if (toConnect.length) {
      for (const id of toConnect) this.journal()?.add({ type: 'scheduledLogin', player: this.player(id)?.characterName, reason: plan[id].reason, source: 'chronos' })
      this.connectPlayers(toConnect).catch(e => log.warn('chronos connect: ' + e.message))
    }
    this.emit('chronos.plan', plan)
    return plan
  }

  // ---------------- periodic feeds ----------------
  startFeeds () {
    this.timers.push(setInterval(() => {
      const snaps = this.clients.list().map(c => c.snapshot())
      for (const s of snaps) if (s.position) this.map.updatePosition(s.username, s.position, s.dimension, { ai: true, playerId: s.playerId })
      for (const c of this.clients.online()) {
        for (const p of Object.values(c.bot.players)) {
          if (p.entity && !this.playerByName(p.username)) this.map.updatePosition(p.username, p.entity.position, c.bot.game?.dimension, { ai: false })
        }
      }
      this.emit('clients.snapshot', snaps)
      const tiles = this.map.flushTiles()
      if (tiles.length) this.emit('map.tiles', tiles)
      this.emit('map.positions', [...this.map.positions.values()])
    }, 1000 / this.settings.snapshotHz))
    this.timers.push(setInterval(() => {
      if (!this.povSelected) return
      const bot = this.clients.get(this.povSelected)?.bot
      if (!bot?.entity) return
      const frame = { playerId: this.povSelected, camera: this.pov.camera(bot), entities: this.pov.entities(bot) }
      this.emit('pov.frame', frame)
      if (this.recording?.playerId === this.povSelected) this._recordReplay({ k: 'frame', ...frame })
    }, 1000 / this.settings.povHz))
    this.timers.push(setInterval(() => this.chronosTick().catch(() => {}), 30000))
    this.timers.push(setInterval(() => { for (const m of this.memories.values()) m.compress() }, 120000))
  }

  stopFeeds () { for (const t of this.timers) clearInterval(t); this.timers = [] }

  _recordReplay (rec) {
    try { fs.appendFileSync(this.recording.file, JSON.stringify({ t: Date.now(), ...rec }) + '\n') } catch {}
  }

  dashboard () {
    const srv = this.server(this.settings.activeServerId)
    const season = this.season()
    const online = this.clients.online()
    const any = online[0]?.bot
    const mem = process.memoryUsage()
    return {
      engine: ENGINE_VERSION,
      connected: online.length,
      clients: this.clients.list().map(c => ({ playerId: c.playerId, state: c.state, name: c.bot?.username || this.player(c.playerId)?.characterName })),
      server: srv ? { id: srv.id, name: srv.name, address: srv.address, status: srv.lastStatus } : null,
      season: season ? { id: season.id, name: season.name, status: season.status } : null,
      worldDay: any?.time?.day ?? null,
      timeOfDay: any?.time?.timeOfDay ?? null,
      activities: [...this.agents.values()].map(a => a.status()),
      recentEvents: this.journal()?.list({ limit: 15 }) || [],
      inference: this.scheduler.status(),
      model: this.model,
      engineMemoryMB: { rss: Math.round(mem.rss / 1048576), heap: Math.round(mem.heapUsed / 1048576) },
      recording: this.recording ? { playerId: this.recording.playerId, since: this.recording.since } : null,
      emergencyStop: this.clients.stopped
    }
  }

  // ---------------- RPC table ----------------
  rpc () {
    const e = this
    return {
      'engine.ping': () => ({ ok: true, version: ENGINE_VERSION, node: process.version, jitless: process.execArgv.includes('--jitless') || null }),
      'engine.dashboard': () => e.dashboard(),
      'engine.capabilities': () => ({ actions: ACTIONS.map(a => ({ name: a.name, cat: a.cat, desc: a.desc, source: a.source || 'mindcraft', params: a.params })), disabled: DISABLED_MINDCRAFT_COMMANDS, supportedVersions: supportedVersions(), primaryTarget: PRIMARY_TARGET, hostingNotes: HOSTING_NOTES }),
      'logs.recent': ({ n }) => recentLogs(n || 300),

      'settings.get': () => e.settings,
      'settings.set': (patch) => {
        const allowed = Object.keys(DEFAULT_SETTINGS)
        for (const k of Object.keys(patch)) if (allowed.includes(k)) e.settings[k] = patch[k]
        e.clients.maxClients = e.settings.maxClients; e.clients.loginSpacingMs = e.settings.loginSpacingMs
        e.saveSettings(); return e.settings
      },

      'servers.list': () => e.servers.map(s => ({ ...s, live: e.live.get(s.id) })),
      'servers.save': (input) => {
        const i = e.servers.findIndex(s => s.id === input.id)
        const prof = defaultServerProfile({ ...(i >= 0 ? e.servers[i] : {}), ...input })
        if (!prof.address) throw new Error('server address required')
        if (prof.permission.ownerApproved && prof.permission.hostAllowsBots && !prof.permission.confirmedAt) prof.permission.confirmedAt = Date.now()
        if (i >= 0) e.servers[i] = prof; else e.servers.push(prof)
        if (!e.settings.activeServerId) { e.settings.activeServerId = prof.id; e.saveSettings() }
        e.saveServers(); return prof
      },
      'servers.remove': ({ id }) => { e.servers = e.servers.filter(s => s.id !== id); e.saveServers(); return true },
      'servers.select': ({ id }) => { if (!e.server(id)) throw new Error('unknown server'); e.settings.activeServerId = id; e.saveSettings(); return true },
      'servers.probe': async ({ id }) => {
        const s = e.server(id); if (!s) throw new Error('unknown server')
        s.lastStatus = await probeServer(s); e.saveServers(); return s.lastStatus
      },

      'accounts.list': () => e.accounts.list(),
      'accounts.add': (p) => e.accounts.add(p),
      'accounts.verify': ({ id }) => e.accounts.verify(id),
      'accounts.reauthenticate': ({ id }) => e.accounts.reauthenticate(id),
      'accounts.remove': ({ id }) => e.accounts.remove(id),
      'accounts.assign': ({ accountId, playerId }) => {
        const p = e.player(playerId); if (!p) throw new Error('unknown player')
        const a = e.accounts.assign(accountId, playerId)
        for (const other of e.players) if (other.accountId === accountId && other.id !== playerId) other.accountId = null
        p.accountId = accountId; e.savePlayers(); return a
      },

      'players.list': () => e.players,
      'players.save': (input) => {
        const i = e.players.findIndex(p => p.id === input.id)
        const prof = normalizeProfile({ ...(i >= 0 ? e.players[i] : {}), ...input })
        if (i >= 0) e.players[i] = prof; else e.players.push(prof)
        e.savePlayers()
        const a = e.agents.get(prof.id); if (a) a.profile = prof
        return prof
      },
      'players.remove': async ({ id }) => { await e.disconnectPlayer(id); e.players = e.players.filter(p => p.id !== id); e.savePlayers(); return true },

      'clients.connect': ({ playerId }) => e.connectPlayer(playerId),
      'clients.connectSelected': ({ playerIds }) => e.connectPlayers(playerIds, pr => e.emit('clients.loginProgress', pr)),
      'clients.disconnect': ({ playerId }) => e.disconnectPlayer(playerId),
      'clients.disconnectAll': () => e.disconnectAll(),
      'clients.emergencyStop': () => { e.emergencyStop(); return true },
      'clients.clearEmergencyStop': () => { e.clients.clearEmergencyStop(); return true },
      'clients.diagnostics': () => ({ clients: e.clients.diagnostics(), live: Object.fromEntries(e.servers.map(s => [s.id, e.live.get(s.id)])) }),
      'clients.respawn': ({ playerId }) => e.clients.get(playerId)?.respawn() ?? false,

      'agents.status': () => [...e.agents.values()].map(a => a.status()),
      'agents.pauseAll': () => { for (const a of e.agents.values()) a.pause(); return true },
      'agents.resumeAll': () => { for (const a of e.agents.values()) a.resume(); return true },
      'agents.pause': ({ playerId }) => { e.agents.get(playerId)?.pause(); return true },
      'agents.resume': ({ playerId }) => { e.agents.get(playerId)?.resume(); return true },
      'agents.runAction': async ({ playerId, action }) => {
        const a = e.agents.get(playerId); if (!a) throw new Error('player not online')
        return a.execute(action, 'user')
      },
      'agents.say': async ({ playerId, text }) => { const a = e.agents.get(playerId); if (!a) throw new Error('player not online'); return a._say(text, true) },
      'agents.think': async ({ playerId, prompt }) => { const a = e.agents.get(playerId); if (!a) throw new Error('player not online'); return a.decide(prompt || 'What do you do next?', 1, 'plan') },

      'memory.get': ({ playerId }) => e.memory(playerId).publicView(),
      'memory.reset': ({ playerId }) => { e.store.remove('dna-' + playerId); e.memories.delete(playerId); return true },

      'plans.list': () => e.plans,
      'plans.save': (plan) => {
        if (!plan?.name || !Array.isArray(plan.blocks)) throw new Error('plan needs name and blocks')
        const clean = { name: String(plan.name).slice(0, 48), blocks: plan.blocks.slice(0, 2000).map(b => ({ x: b.x | 0, y: b.y | 0, z: b.z | 0, block: String(b.block).replace(/^minecraft:/, '') })) }
        e.plans = e.plans.filter(p => p.name !== clean.name).concat([clean]); e.store.write('plans', e.plans); return clean
      },

      'season.list': () => e.seasons,
      'season.createLifestealS1': (p) => e.createLifestealSeason1(p || {}),
      'season.save': (input) => {
        const i = e.seasons.findIndex(s => s.id === input.id); if (i < 0) throw new Error('unknown season')
        const keep = e.seasons[i]
        e.seasons[i] = { ...keep, ...input, id: keep.id, launchLog: keep.launchLog }
        e.saveSeasons(); return e.seasons[i]
      },
      'season.launch': ({ seasonId }) => e.launchSeason(seasonId),
      'season.pause': ({ seasonId }) => { const s = e.seasons.find(x => x.id === seasonId); s.status = 'paused'; for (const a of e.agents.values()) a.pause(); e.journal(s.id).add({ type: 'seasonPaused', source: 'user' }); e.saveSeasons(); return s },
      'season.resume': ({ seasonId }) => { const s = e.seasons.find(x => x.id === seasonId); s.status = 'running'; for (const a of e.agents.values()) a.resume(); e.journal(s.id).add({ type: 'seasonResumed', source: 'user' }); e.saveSeasons(); return s },
      'season.end': async ({ seasonId }) => { const s = e.seasons.find(x => x.id === seasonId); s.status = 'ended'; s.endedAt = Date.now(); e.journal(s.id).add({ type: 'seasonFinale', source: 'user' }); await e.disconnectAll(); e.saveSeasons(); return s },
      'season.journal': ({ seasonId, since, types, limit }) => e.journal(seasonId)?.list({ since, types, limit }) || [],
      'season.standings': () => e.lifesteal.standings(),
      'season.recap': ({ seasonId }) => e.recap(seasonId),

      'chronos.setEnabled': ({ enabled }) => { e.settings.chronosEnabled = !!enabled; e.saveSettings(); return e.settings.chronosEnabled },
      'chronos.evaluate': () => e.chronosTick(),
      'chronos.preview': ({ at }) => {
        const s = e.season()
        const profiles = (s ? s.roster.map(id => e.player(id)) : e.players).filter(Boolean)
        return chronosEvaluate({ profiles, events: s?.events || [], now: at ? new Date(at) : new Date() })
      },

      'map.state': () => e.map.state(),
      'map.tiles': ({ dim, x, z, radius }) => e.map.tilesNear(dim || 'overworld', x || 0, z || 0, radius || 8),
      'map.addWaypoint': ({ name, x, y, z, dim }) => e.map.addMarker({ type: 'waypoint', name, x, y, z, dim: dim || 'overworld' }),
      'map.removeMarker': ({ id }) => { e.map.removeMarker(id); return true },
      'map.knownBases': () => [...e.memories.values()].flatMap(m => m.data.places.filter(p => /base|home|shelter/i.test(p.name)).map(p => ({ ...p, knownBy: m.data.name }))),

      'pov.select': ({ playerId }) => { e.povSelected = playerId || null; return true },
      'pov.mesh': ({ playerId, radius, up, down }) => {
        const bot = e.clients.get(playerId || e.povSelected)?.bot
        if (!bot?.entity) throw new Error('player not in game')
        return e.pov.meshData(bot, { radius: Math.min(radius || 20, 40), up: up || 16, down: down || 12 })
      },
      'pov.frame': ({ playerId }) => {
        const bot = e.clients.get(playerId || e.povSelected)?.bot
        if (!bot?.entity) throw new Error('player not in game')
        return { camera: e.pov.camera(bot), entities: e.pov.entities(bot) }
      },

      'recording.start': ({ playerId, recordingId }) => {
        const dir = path.join(e.dataDir, 'replays'); fs.mkdirSync(dir, { recursive: true })
        e.recording = { playerId, id: recordingId || newId('rec_'), since: Date.now(), file: path.join(dir, `${recordingId || 'rec'}.jsonl`) }
        e.journal()?.add({ type: 'recordingStarted', player: e.player(playerId)?.characterName, recordingId: e.recording.id, source: 'user' })
        return { id: e.recording.id, replayFile: e.recording.file }
      },
      'recording.stop': () => {
        const r = e.recording; e.recording = null
        if (!r) return null
        const events = e.journal()?.between(r.since, Date.now()) || []
        return { id: r.id, since: r.since, until: Date.now(), events, replayFile: r.file }
      },

      'model.status': ({ ready, name, contextSize, backend }) => { e.model = { ready: !!ready, name: name || null, contextSize, backend }; return e.model },
      'inference.status': () => e.scheduler.status(),
      'inference.setPaused': ({ paused }) => { e.scheduler.paused = !!paused; if (!paused) e.scheduler._pump(); return true },
      'lifecycle.thermal': ({ state }) => { e.scheduler.setThermal(state); return true },
      'lifecycle.willSuspend': () => { e.saveAll(); for (const a of e.agents.values()) a.interrupt('app suspending'); return true },
      'lifecycle.didResume': () => ({ clients: e.clients.list().map(c => ({ playerId: c.playerId, state: c.state })) }),
      'lifecycle.memoryWarning': () => {
        // Memory pressure: shrink world caches of non-selected clients by lowering the render target and dropping map tiles far away.
        for (const t of [...e.map.tiles.keys()].slice(0, Math.floor(e.map.tiles.size / 2))) e.map.tiles.delete(t)
        if (global.gc) global.gc()
        return { rssMB: Math.round(process.memoryUsage().rss / 1048576) }
      }
    }
  }
}

function defaultPlans () {
  // A small starter hut (5x5, cobblestone walls, oak plank roof) as an example user-editable plan.
  const blocks = []
  for (let y = 0; y < 3; y++) {
    for (let x = 0; x < 5; x++) {
      for (let z = 0; z < 5; z++) {
        const edge = x === 0 || z === 0 || x === 4 || z === 4
        if (!edge) continue
        if (x === 2 && z === 0 && y < 2) continue // doorway
        blocks.push({ x, y, z, block: 'cobblestone' })
      }
    }
  }
  for (let x = 0; x < 5; x++) for (let z = 0; z < 5; z++) blocks.push({ x, y: 3, z, block: 'oak_planks' })
  return [{ name: 'Starter hut', blocks }]
}

export { sleep }
