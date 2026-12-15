// ZMF MindCraft engine: composition root and RPC surface used by the iOS host.
import fs from 'node:fs'
import path from 'node:path'
import { createRequire } from 'node:module'
import { JsonStore } from './util/store.js'
import { logger, recentLogs, setLogSink } from './util/log.js'
import { newId, sleep } from './util/ids.js'
import { AccountManager, bridgeKeychain, memoryKeychain } from './accounts.js'
import { defaultServerProfile, probeServer, permissionProblem, HOSTING_NOTES, rconKeyFor } from './servers.js'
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
import { migrate, listBackups, createBackup, restoreBackup } from './util/migrate.js'
import { InfiniteHarvest } from './harvest/infiniteHarvest.js'
import { ResourceIQ } from './resources/resourceIQ.js'
import { EconomyLedger } from './economy/ledger.js'
import { JobBoard, Civilization, PROFESSIONS, GOVERNMENTS } from './society/society.js'
import { chooseOutfit, tailorOptions, catalogSummary } from './wardrobe/wardrobe.js'
import { WardrobeBook } from './wardrobe/book.js'
import { wardrobeRpc } from './wardrobe/service.js'
import { Chronicle } from './chronicle/chronicle.js'
import { regions as earthRegions, loadBlueprint, tileLayout, tileCount, BuildLedger, MODES as EARTH_MODES, worldBlockFor } from './earth/builder.js'
import { ATTRIBUTION as GEO_ATTRIBUTION } from './earth/geo.js'
import { makePlan } from './build/planner.js'
import { PlanExecutor, verifyProduction } from './build/executor.js'
import { OneBlockState, presetDefinition, isOneBlockPreset, ROLES as ONEBLOCK_ROLES } from './oneblock/season.js'
import { garmentsFromItems } from './oneblock/items.js'
import { loadCurrencies, loadAges, readJSON } from './content/index.js'
import { POV_PROFILES } from './render/povProfiles.js'
import { Rcon, engineCommandAllowed } from './server/rcon.js'
import { ChronosSpeed, buildPauseMs, PACE_MS } from './server/speed.js'
import { LifeDNA, MANNEQUIN_COMMAND } from './society/lifedna.js'
import { WorkMode, WORK_GOALS } from './workmode/workmode.js'
import { Colonies, COLONY_STAGES, atlas as cosmosAtlas, verifyHabitat } from './cosmos/colonies.js'

export const ENGINE_VERSION = '0.3.0'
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
  activeSeasonId: null,
  povProfile: 'BALANCED',
  earthPlacement: 'atlas',
  buildPace: 'normal', // normal | steady | slow: pause between block placements so builds can be watched
  alternateHistory: false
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
  constructor ({ dataDir, bridge = null, keychain, createBot, inferenceBackend, onRestart = null } = {}) {
    this.dataDir = dataDir
    this.onRestart = onRestart
    this.bridge = bridge
    this.store = new JsonStore(path.join(dataDir, 'state'))
    // Back up and migrate older saves before anything is written (never overwrites SMP data).
    this.migration = migrate({ dataDir, store: this.store, engineVersion: ENGINE_VERSION })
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
    // One Block Earth subsystems (server data in, plans out; none of them creates items).
    this._harvest = null
    this.resources = new ResourceIQ(); this.resources.load(this.store.read('resources', null))
    this.economy = new EconomyLedger({ currencies: loadCurrencies() }); this.economy.load(this.store.read('economy', null))
    this.jobs = new JobBoard(); this.jobs.load(this.store.read('jobs', null))
    this.civ = new Civilization(); this.civ.load(this.store.read('society', null))
    this.oneblock = new OneBlockState(); this.oneblock.load(this.store.read('oneblock', null))
    const earth = this.store.read('earth', null) || {}
    this.buildLedger = new BuildLedger(); this.buildLedger.load(earth.ledger)
    this.farms = this.store.read('farms', [])
    this.wardrobe = new WardrobeBook(); this.wardrobe.load(this.store.read('wardrobe', null))
    this.chronicles = new Map()
    this._seenServerMsgs = new Map()
    this.life = new LifeDNA(); this.life.load(this.store.read('lifedna', null))
    this.colonies = new Colonies(); this.colonies.load(this.store.read('colonies', null))
    this.work = new WorkMode({
      snapshot: () => ({ resources: this.resources.totals(), blocksPlaced: this.buildLedger.placed.size, census: this.census() }),
      entries: (t0, t1) => (this.chronicle()?.list({ since: t0, limit: 5000 }) || []).filter(x => x.t <= t1),
      jobsDone: (t0, t1) => this.jobs.list('done').filter(j => j.doneAt >= t0 && j.doneAt <= t1).map(j => ({ ...j, completedBy: j.claimedBy, evidence: j.history?.findLast?.(h => h.event === 'verified')?.evidence || null })),
      postJob: j => this.jobs.post(j)
    })
    this.work.load(this.store.read('workmode', null))
    this._day = this.store.read('gameday', 0) || 0
    // Saves from before V0.3.0: register the founders and humans of existing One Block seasons.
    for (const se of this.seasons.filter(x => isOneBlockPreset(x.preset))) {
      for (const id of se.roster || []) { const pl = this.player(id); if (pl) this.life.addFounder(pl.characterName, pl.traits || {}, { day: this._day }) }
      for (const h of se.humans || []) this.life.addHuman(h, { day: this._day })
    }
    // Universal Chronos speed controller: administrator-only, over RCON, started by the user.
    this._rconConn = null; this._humans = ''
    this.speed = new ChronosSpeed({
      getRcon: () => this._rcon(),
      humansOnline: () => this.humansOnline(),
      record: ev => { this.chronicle()?.add(ev); this.store.writeSoon('speed', () => this.speed.toJSON()) },
      state: this.store.read('speed', undefined)
    })
    this.speed.on('change', v => this.emit('speed.state', v))
    this._wireClients()
    if (bridge) setLogSink(e => { if (e.level !== 'debug') bridge.emitEvent('log', e) })
  }

  emit (name, data) { this.bridge?.emitEvent(name, data) }

  // Human players currently seen on the server by any online AI player: everyone who is not one of
  // this app's AI characters.
  humansOnline () {
    const names = new Set()
    for (const c of this.clients.online()) for (const n of Object.keys(c.bot?.players || {})) if (!this.playerByName(n)) names.add(n)
    return [...names].sort()
  }

  // Current in-game day as an online AI player sees it (the last known day while nobody is online).
  gameDay () {
    const d = this.clients.online().map(c => c.bot?.time?.day).find(x => Number.isFinite(x))
    if (Number.isFinite(d) && d !== this._day) { this._day = d; this.store.writeSoon('gameday', () => this._day) }
    return this._day
  }

  saveLife () { this.store.writeSoon('lifedna', () => this.life.toJSON()) }

  // Shows Tier A citizens as mannequins. Needs the administrator RCON connection; only the fixed,
  // validated mannequin templates are sent. A citizen counts as rendered only after the server
  // confirms the entity exists.
  async renderCitizens () {
    const rcon = await this._rcon()
    const day = this.gameDay()
    const want = this.life.wantRendered()
    const out = []
    for (const [i, p] of want.entries()) {
      const h = this.life.households.get(p.householdId)
      if (!h?.home) { out.push({ name: p.name, rendered: false, reason: 'household has no home' }); continue }
      const pos = { x: h.home.x + 1 + (i % 3), y: h.home.y, z: h.home.z + 1 + Math.floor(i / 3) % 3 }
      const cmds = [`forceload add ${Math.floor(pos.x)} ${Math.floor(pos.z)}`, ...this.life.mannequinCommands(p, pos, day)]
      for (const c of cmds) { if (!MANNEQUIN_COMMAND.test(c)) throw new Error('refused citizen command'); await rcon.command(c) }
      const found = /Count: 1\b/.test(await rcon.command(`execute if entity @e[type=minecraft:mannequin,tag=${p.entityTag}]`))
      this.life.markRendered(p.name, found)
      out.push({ name: p.name, rendered: found, at: pos })
    }
    this.saveLife()
    return { citizens: out, census: this.census() }
  }

  census () { const ai = this.clients.online().map(c => this.player(c.playerId)?.characterName).filter(Boolean); return this.life.census({ humansOnline: this.humansOnline(), foundersOnline: ai }) }

  buildPause () { return buildPauseMs(this.settings.buildPace, this.speed.state.applied.construction) }

  // RCON connection to the active server. Only for servers the user marked as administered by them;
  // the password comes from the keychain. Never handed to agents.
  async _rcon (serverId = this.settings.activeServerId) {
    const s = this.server(serverId)
    if (!s) throw new Error('no server selected')
    if (s.hosting === 'aternos') throw new Error('Aternos does not provide RCON, so speed control is not available there. The world runs at normal speed.')
    if (!s.rcon?.enabled) throw new Error('RCON is not enabled for this server profile. Enable it in Server Manager (enable-rcon=true in server.properties).')
    if (!s.rcon.administrator) throw new Error('Speed control requires administrator access: confirm in Server Manager that you administer this server.')
    const host = s.rcon.host || s.address
    const key = `${serverId}|${host}|${s.rcon.port}`
    if (this._rconConn?.key === key && this._rconConn.rcon.sock) return this._rconConn.rcon
    this._rconConn?.rcon.close()
    const password = await this.accounts.keychain.get(rconKeyFor(serverId))
    if (!password) throw new Error('No RCON password saved for this server.')
    const rcon = new Rcon({ host, port: s.rcon.port, password })
    await rcon.connect()
    this._rconConn = { key, rcon }
    return rcon
  }

  // ---------------- persistence ----------------
  saveSettings () { this.store.write('settings', this.settings) }
  saveServers () { this.store.write('servers', this.servers) }
  savePlayers () { this.store.write('players', this.players) }
  saveSeasons () { this.store.write('seasons', this.seasons) }
  saveAll () {
    this.saveSettings(); this.saveServers(); this.savePlayers(); this.saveSeasons()
    this.store.write('lifesteal', this.lifesteal.toJSON())
    this.store.write('resources', this.resources.toJSON())
    this.store.write('economy', this.economy.toJSON())
    this.store.write('jobs', this.jobs.toJSON())
    this.store.write('society', this.civ.toJSON())
    this.store.write('oneblock', this.oneblock.toJSON())
    this.store.write('earth', { placement: this.settings.earthPlacement, ledger: this.buildLedger.toJSON() })
    this.store.write('farms', this.farms)
    this.store.write('wardrobe', this.wardrobe.toJSON())
    this.store.write('lifedna', this.life.toJSON())
    this.store.write('colonies', this.colonies.toJSON())
    this.store.write('workmode', this.work.toJSON())
    this.store.write('speed', this.speed.toJSON())
    this.store.write('gameday', this._day)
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

  get harvest () {
    if (!this._harvest) { this._harvest = new InfiniteHarvest(); this.resources.harvest = this._harvest }
    return this._harvest
  }

  chronicle (seasonId = this.settings.activeSeasonId) {
    if (!seasonId) return null
    if (!this.chronicles.has(seasonId)) this.chronicles.set(seasonId, new Chronicle(path.join(this.dataDir, 'chronicle', seasonId)))
    return this.chronicles.get(seasonId)
  }

  isOneBlock () { return isOneBlockPreset(this.season()?.preset) }

  // Server broadcasts reach every connected client; each is handled once.
  // POV frames at settings.povHz; restarted when the rate or the POV profile changes.
  _startPovTimer () {
    if (this._povTimer) { clearInterval(this._povTimer); this.timers = this.timers.filter(t => t !== this._povTimer) }
    const hz = Math.max(1, Math.min(20, Number(this.settings.povHz) || 8))
    this._povTimer = setInterval(() => {
      if (!this.povSelected) return
      const bot = this.clients.get(this.povSelected)?.bot
      if (!bot?.entity) return
      const frame = { playerId: this.povSelected, camera: this.pov.camera(bot), entities: this.pov.entities(bot) }
      this.emit('pov.frame', frame)
      if (this.recording?.playerId === this.povSelected) this._recordReplay({ k: 'frame', ...frame })
    }, 1000 / hz)
    this.timers.push(this._povTimer)
  }

  _onServerText (text) {
    const now = Date.now()
    for (const [k, t] of this._seenServerMsgs) if (now - t > 3000) this._seenServerMsgs.delete(k)
    if (this._seenServerMsgs.has(text)) return
    this._seenServerMsgs.set(text, now)
    const ev = this.oneblock.onServerMessage(text)
    if (!ev) return
    this.chronicle()?.add({ ...ev, source: 'server message' })
    this.store.writeSoon('oneblock', () => this.oneblock.toJSON())
    this.emit('oneblock.state', this.oneblock.state)
  }

  // Inventories (and worn armour) of every online AI player, as the server sent them.
  _observeInventories () {
    for (const c of this.clients.online()) {
      const bot = c.bot
      const items = bot.inventory.slots.filter(Boolean)
      const name = this.player(c.playerId)?.characterName || bot.username
      this.resources.observePlayer(name, items)
      this.economy.observe(name, items)
    }
  }

  farmsService () {
    const e = this
    return {
      record (f) { const rec = { ...f, status: f.done ? 'built' : 'incomplete', operational: false, t: Date.now() }; e.farms = e.farms.filter(x => x.id !== f.id).concat([rec]); e.store.writeSoon('farms', () => e.farms); return rec },
      verified (id, v) { const f = e.farms.find(x => x.id === id); if (f) { f.operational = !!v.operational; f.verification = { ...v, t: Date.now() }; f.status = v.operational ? 'operational' : 'built'; e.chronicle()?.add({ type: 'farm', text: `${f.design} ${v.operational ? 'verified producing' : 'built, no output yet'}`, source: 'server data' }) } },
      isOperational (id) { return !!e.farms.find(x => x.id === id)?.operational }
    }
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
      if (d.text) this._onServerText(d.text)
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
    // Containers enter the resource ledger when an AI player opens them (what the server shows).
    const name = this.player(playerId)?.characterName || bot.username
    const openContainer = bot.openContainer.bind(bot)
    bot.openContainer = async (block, ...rest) => {
      const w = await openContainer(block, ...rest)
      if (block?.position && w?.containerItems) {
        const look = () => { try { this.resources.observeContainer(block.position, w.containerItems(), { observedBy: name }); this.economy.observe(`container:${block.position.x},${block.position.y},${block.position.z}`, w.containerItems()) } catch {} }
        look(); w.once?.('close', look)
      }
      return w
    }
    if (bot.openChest === openContainer || bot.openChest) bot.openChest = bot.openContainer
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
        return { pvp: !!srv?.permission?.pvpAllowed && (season ? season.rules?.pvp !== false : true), oneblock: isOneBlockPreset(season?.preset) }
      },
      plans: () => self.plans,
      chatLimiter: this.chatLimiter,
      isHuman: (name) => (self.settings.humans || []).includes(name) || (self.season()?.humans || []).includes(name) || !self.playerByName(name),
      modelReady: () => self.model.ready,
      aiPaused: () => self.speed.state.applied.ai === 0,
      reasoningScale: () => self.settings.reasoningScale / Math.max(self.speed.state.applied.ai || 1, 0.25) * (self.scheduler.thermal === 'serious' ? 2 : self.scheduler.thermal === 'critical' ? 4 : 1),
      maxHealth: (playerId) => { const b = self.clients.get(playerId)?.bot; return b ? maxHealthOf(b) : 20 },
      lastDeathMessageFor: (name) => self.lifesteal.lastDeathMessageFor(name),
      isEliminated: (name) => self.lifesteal.isEliminated(name),
      seasonContext: (playerId) => self._seasonContext(playerId),
      services: (playerId) => ({
        jobs: self.jobs,
        civ: self.civ,
        buildPace: () => self.buildPause(),
        life: { answer: (id, name, accept) => { const r = self.life.answer(id, name, accept, self.gameDay()); self.saveLife(); self.chronicle()?.add({ type: 'family', text: `${name} ${accept ? 'accepted' : 'declined'} household proposal ${id}${r.status === 'formed' ? ' — household formed' : ''}`, source: 'engine', data: { via: 'answerHousehold action' } }); return r } },
        farms: self.farmsService(),
        era: () => self.oneblock.state.age,
        resourcesMissing: (name, items) => { for (const [item, n] of Object.entries(items)) self.jobs.post({ title: `Bring ${n} ${item.replace('minecraft:', '')} to ${name}`, kind: 'gather', item: item.replace('minecraft:', ''), count: n, postedBy: name, verify: { type: 'inventory', count: n } }) },
        minted: (name, currency, minor) => self.economy.recordMint({ by: name, currency, minor }),
        jobDone: (name, job) => { self.civ.creditJob(name, job.profession); self.chronicle()?.add({ type: 'job', text: `${name} completed: ${job.title}`, source: 'server data' }) }
      }),
      emit: (n, d) => self._agentEvent(n, d)
    }
  }

  _seasonContext (playerId) {
    const s = this.season()
    if (!s || s.status !== 'running') return ''
    if (isOneBlockPreset(s.preset)) {
      const name = this.player(playerId)?.characterName
      const open = this.jobs.list('open').slice(0, 5).map(j => `${j.id}: ${j.title}`)
      const el = this.civ.elections.find(x => x.status === 'open')
      const hp = this.life.openProposalsFor(name).map(p => `${p.id} from ${p.by}: live together as ${p.name || 'a household'} with ${p.members.filter(m => m !== name).join(', ')} (answer with answerHousehold)`)
      return [this.oneblock.context(name), hp.length ? `Household proposals: ${hp.join('; ')}.` : '', open.length ? `Open jobs: ${open.join('; ')}.` : '', el ? `Election open for ${el.office}: candidates ${el.candidates.join(', ')}.` : ''].filter(Boolean).join(' ')
    }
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

  createOneBlockUniverseSeason1 (opts = {}) { return this.createOneBlockEarthSeason1({ ...opts, universe: true }) }

  createOneBlockEarthSeason1 ({ serverId, universe = false } = {}) {
    const def = presetDefinition({ universe })
    const roster = oneBlockRoster()
    for (const r of roster) if (!this.players.find(p => p.characterName === r.characterName)) this.players.push(r) // existing profiles are kept as the user edited them
    this.savePlayers()
    const ids = def.founders.map(n => this.players.find(p => p.characterName === n).id)
    let s = this.seasons.find(x => x.preset === def.preset)
    if (!s) {
      s = { id: newId('season_'), name: def.name, preset: def.preset, serverId: serverId || this.settings.activeServerId, status: 'draft', roster: ids, humans: def.humans, includeHuman: true, roles: def.roles, rules: def.rules, population: def.population, events: [], createdAt: Date.now(), launchLog: [] }
      this.seasons.push(s)
    }
    for (const n of def.founders) this.civ.addCitizen(n, { profession: def.roles[n]?.profession || 'laborer' })
    for (const h of def.humans) this.civ.addCitizen(h, { human: true })
    for (const n of def.founders) this.life.addFounder(n, this.players.find(p => p.characterName === n)?.traits || {}, { day: this.gameDay() })
    for (const h of def.humans) this.life.addHuman(h, { day: this.gameDay() })
    this.saveLife()
    this.saveSeasons(); this.saveAll()
    return s
  }

  // Asks the server for the One Block state through an online player's /trigger (allowed for every
  // player by the datapack); the reply arrives as a chat message and updates oneblock.state.
  requestOneBlockStatus () {
    const bot = this.clients.online()[0]?.bot
    if (!bot) return false
    bot.chat('/trigger zmf.status')
    return true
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
      mem.setObjective('current', isOneBlockPreset(s.preset) ? 'One Block day one: break the block carefully for wood, make tools, keep food, and help the team.' : 'Opening day: gather wood, make tools, find food and shelter before night.')
      mem.data.seasons.push({ seasonId: s.id, joined: Date.now() }); mem.save()
    }
    this.journal(s.id).add({ type: 'openingEvent', text: 'Season 1 begins. Founders spawned and started their opening objectives.', players: spawned.map(r => this.player(r.playerId)?.characterName), source: 'engine' })
    s.status = 'running'; s.launchedAt = Date.now()
    if (isOneBlockPreset(s.preset)) { this.chronicle(s.id)?.add({ type: 'seasonLaunch', text: `${s.name} began with ${spawned.length} founders.`, source: 'engine' }); setTimeout(() => this.requestOneBlockStatus(), 3000) }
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
      const humans = this.humansOnline().join(',')
      if (humans !== this._humans) { this._humans = humans; this.speed.onHumans().catch(err => { this.speed.state.lastError = err.message }) }
      this.emit('clients.snapshot', snaps)
      const tiles = this.map.flushTiles()
      if (tiles.length) this.emit('map.tiles', tiles)
      this.emit('map.positions', [...this.map.positions.values()])
    }, 1000 / this.settings.snapshotHz))
    this._startPovTimer()
    this.timers.push(setInterval(() => this.chronosTick().catch(() => {}), 30000))
    this.timers.push(setInterval(() => {
      if (!this.work.session) return
      const done = this.work.heartbeat(this.clients.online().length > 0)
      if (done) { this.emit('work.report', done); this.chronicle()?.add({ type: 'work', text: 'Work Mode finished: Return Home report ready', source: 'engine' }) }
      this.store.writeSoon('workmode', () => this.work.toJSON())
    }, 60000))
    this.timers.push(setInterval(() => {
      const ch = this.life.advance(this.gameDay())
      if (ch.length) { this.saveLife(); for (const c of ch) this.chronicle()?.add({ type: 'family', text: c.departed ? `${c.name} is remembered` : `${c.name} grew from ${c.from} to ${c.to}`, source: 'engine', data: { gameDay: this._day } }) }
      if (ch.some(c => this.life.people.get(c.name)?.tier === 'A')) this.renderCitizens().catch(() => {})
    }, 60000))
    this.timers.push(setInterval(() => {
      if (this.speed.state.applied.world === 1 && !this.speed.state.throttledTo) return
      this.speed.sample().then(m => this.emit('speed.sample', m)).catch(err => { this.speed.state.lastError = err.message })
    }, 15000))
    this.timers.push(setInterval(() => { try { this._observeInventories() } catch {} }, 5000))
    this.timers.push(setInterval(() => {
      const r = this.economy.checkpoint()
      if (r.anomalies.length) this.emit('economy.anomaly', r.anomalies)
      this.store.writeSoon('resources', () => this.resources.toJSON())
      this.store.writeSoon('economy', () => this.economy.toJSON())
    }, 60000))
    this.timers.push(setInterval(() => {
      if (!this.isOneBlock()) return
      const totals = this.resources.totals()
      const top = Object.fromEntries(Object.entries(totals).sort((a, b) => b[1] - a[1]).slice(0, 40))
      this.chronicle()?.snapshot({ oneblock: this.oneblock.state, population: this.clients.online().length, government: this.civ.government, offices: this.civ.offices, supply: this.economy.totalSupply(), stock: top, farms: this.farms.filter(f => f.operational).length }, 'periodic')
      this.requestOneBlockStatus()
    }, 600000))
    this.timers.push(setInterval(() => { for (const m of this.memories.values()) m.compress() }, 120000))
  }

  stopFeeds () { for (const t of this.timers) clearInterval(t); this.timers = []; this._povTimer = null }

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
      oneblock: this.isOneBlock() ? this.oneblock.state : null,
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
        if ('povProfile' in patch && !POV_PROFILES[patch.povProfile]) throw new Error(`unknown POV profile ${patch.povProfile}`)
        if ('buildPace' in patch && !(patch.buildPace in PACE_MS)) throw new Error(`buildPace must be one of ${Object.keys(PACE_MS).join(', ')}`)
        if ('earthPlacement' in patch && !['atlas', 'true'].includes(patch.earthPlacement)) throw new Error('earthPlacement must be atlas or true')
        if ('earthPlacement' in patch && patch.earthPlacement !== e.settings.earthPlacement && e.buildLedger.placed.size) throw new Error('Earth placement cannot change after blocks have been placed: the placed blocks would no longer match their regions.')
        const before = e.settings.povHz
        for (const k of Object.keys(patch)) if (allowed.includes(k)) e.settings[k] = patch[k]
        if ('povProfile' in patch && !('povHz' in patch)) e.settings.povHz = POV_PROFILES[patch.povProfile].povHz
        if (e.settings.povHz !== before && e._povTimer) e._startPovTimer()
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
      'rcon.configure': async ({ serverId, enabled, host, port, administrator, password }) => {
        const s = e.server(serverId); if (!s) throw new Error('unknown server')
        s.rcon = { enabled: !!enabled, host: host ? String(host).trim() : null, port: port ? Number(port) : 25575, administrator: !!administrator }
        if (typeof password === 'string' && password) await e.accounts.keychain.set(rconKeyFor(serverId), password)
        e._rconConn?.rcon.close(); e._rconConn = null
        e.saveServers()
        return { ...s.rcon, passwordSaved: !!(await e.accounts.keychain.get(rconKeyFor(serverId))) }
      },
      'rcon.forgetPassword': async ({ serverId }) => { await e.accounts.keychain.delete(rconKeyFor(serverId)); e._rconConn?.rcon.close(); e._rconConn = null; return true },
      'rcon.test': async ({ serverId }) => { const r = await e._rcon(serverId); return { list: (await r.command('list')).trim(), tick: (await r.command('tick query')).trim() } },
      // The administrator's own console (typed by the user in the app). Logged to the chronicle.
      'rcon.command': async ({ serverId, command }) => {
        const r = await e._rcon(serverId)
        const out = await r.command(String(command))
        e.chronicle()?.add({ type: 'console', text: `Administrator ran /${String(command).replace(/^\//, '').slice(0, 200)}`, source: 'user' })
        return { output: out, engineCommand: engineCommandAllowed(String(command).replace(/^\//, '')) }
      },

      'work.goals': () => ({ goals: WORK_GOALS_LIST(), session: e.work.session }),
      'work.start': (p) => {
        const s = e.work.start(p || {})
        e.chronicle()?.add({ type: 'work', text: `Work Mode started for ${p?.hours || 8} h (${s.runtime})`, source: 'user' })
        e.store.writeSoon('jobs', () => e.jobs.toJSON()); e.store.writeSoon('workmode', () => e.work.toJSON()); return s
      },
      'work.report': () => e.work.report(),
      'work.stop': () => { const r = e.work.stop(); e.chronicle()?.add({ type: 'work', text: 'Work Mode stopped', source: 'user' }); e.store.writeSoon('workmode', () => e.work.toJSON()); return r },
      'work.history': () => e.work.history,

      'cosmos.atlas': () => ({ ...cosmosAtlas(), stages: COLONY_STAGES }),
      'cosmos.map': () => e.colonies.map(),
      'colony.list': () => e.colonies.list,
      'colony.found': ({ body, name, site }) => { const c = e.colonies.found({ body, name, site, by: (e.season()?.humans || e.settings.humans)[0] }); e.store.writeSoon('colonies', () => e.colonies.toJSON()); return c },
      // Reads each founder's landing score from the server (administrator RCON).
      'colony.checkLandings': async ({ colonyId }) => {
        const rcon = await e._rcon(); const out = []
        for (const n of e.players.map(p => p.characterName).filter(n => /^[A-Za-z0-9_]{1,16}$/.test(n))) {
          const m = /has (\d+)/.exec(await rcon.command(`scoreboard players get ${n} zmf.landings`))
          if (m && Number(m[1]) >= 1) out.push(e.colonies.recordLanding(colonyId, { player: n, score: Number(m[1]), source: 'server scoreboard zmf.landings' }))
        }
        e.store.writeSoon('colonies', () => e.colonies.toJSON())
        return { colony: e.colonies.get(colonyId), landings: out.length }
      },
      'colony.checkHabitat': ({ colonyId, playerId, x, y, z }) => {
        const bot = e.clients.get(playerId)?.bot; if (!bot) throw new Error('the AI player must be online in the colony')
        const c = e.colonies.get(colonyId)
        const origin = x != null ? { x: Math.floor(x), y: Math.floor(y), z: Math.floor(z) } : c.site
        if (!origin) throw new Error('no habitat position')
        const r = e.colonies.recordHabitat(colonyId, verifyHabitat(bot, origin))
        if (r.advanced) e.chronicle()?.add({ type: 'colony', text: `${c.name} reached stage ${r.to}`, source: 'server data' })
        e.store.writeSoon('colonies', () => e.colonies.toJSON())
        return r
      },

      'life.census': () => e.census(),
      'life.tree': () => e.life.tree(),
      'life.events': ({ limit }) => e.life.events.slice(-(limit || 200)),
      'life.options': (o = {}) => {
        if ('immortalFounders' in o) e.life.options.immortalFounders = !!o.immortalFounders
        if ('naturalLifespanDays' in o) { const n = Number(o.naturalLifespanDays); if (!(n === 0 || (n >= 60 && n <= 100000))) throw new Error('lifespan must be 0 (off) or at least 60 game days'); e.life.options.naturalLifespanDays = n }
        if ('tierALimit' in o) { const n = Number(o.tierALimit); if (!(n >= 0 && n <= 64)) throw new Error('tierALimit must be 0 to 64'); e.life.options.tierALimit = n }
        e.saveLife(); return e.life.options
      },
      'life.propose': ({ name, members, home, by }) => { const pr = e.life.propose({ name, members, home, by: by || (e.season()?.humans || e.settings.humans)[0], day: e.gameDay() }); e.saveLife(); return pr },
      'life.proposals': () => [...(e.life.proposals?.values() || [])].slice(-50).reverse(),
      'life.answer': ({ proposalId, name, accept }) => {
        if (e.playerByName(name)) throw new Error('AI players answer for themselves in game')
        const r = e.life.answer(proposalId, name, !!accept, e.gameDay()); e.saveLife(); return r
      },
      'life.setHome': ({ householdId, x, y, z }) => { const h = e.life.households.get(householdId); if (!h) throw new Error('unknown household'); h.home = { x: Math.floor(x), y: Math.floor(y), z: Math.floor(z) }; e.saveLife(); return h },
      'life.welcome': ({ householdId, name, playerId }) => {
        const h = e.life.households.get(householdId); if (!h?.home) throw new Error('the household needs a home first')
        const bot = e.clients.get(playerId)?.bot || e.clients.online()[0]?.bot
        if (!bot) throw new Error('an AI player must be online to check the home')
        const { Vec3 } = e._vec3()
        const bedIds = Object.values(bot.registry.blocksByName).filter(b => /_bed$/.test(b.name)).map(b => b.id)
        const beds = bot.findBlocks({ matching: bedIds, point: new Vec3(h.home.x, h.home.y, h.home.z), maxDistance: 8, count: 64 }).filter(p => bot.blockAt(p)?.getProperties?.().part === 'head').length
        const foods = [['bread', 16], ['baked_potato', 16], ['cooked_beef', 10], ['cooked_porkchop', 10], ['carrot', 24]]
        let reservation = null
        if (beds > h.adults.length + h.children.length) {
          for (const [item, count] of foods) { const r = e.resources.reserve({ item, count, by: h.name, purpose: 'food reserve for a new citizen' }); if (r.ok) { reservation = r.reservation; break } }
        }
        try {
          const c = e.life.welcomeChild({ householdId, name, day: e.gameDay(), checks: { beds, reservation } })
          e.chronicle()?.add({ type: 'family', text: `${h.name} welcomed ${c.name} (${reservation.count} ${reservation.item} set aside)`, source: 'server data' })
          e.saveLife(); e.store.writeSoon('resources', () => e.resources.toJSON())
          return { citizen: c, beds, reservation }
        } catch (err) { if (reservation) e.resources.release(reservation.id); throw err }
      },
      'life.render': () => e.renderCitizens(),
      'life.advance': () => { const ch = e.life.advance(e.gameDay()); e.saveLife(); return ch },

      'speed.state': () => e.speed.view(),
      'speed.set': async (p) => { const v = await e.speed.set(p || {}); e.store.writeSoon('speed', () => e.speed.toJSON()); return v },
      'speed.sample': () => e.speed.sample(),
      'speed.restore': async () => { const v = await e.speed.restoreNormal(); e.store.writeSoon('speed', () => e.speed.toJSON()); return v },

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
        return e.pov.meshDataAsync(bot, { radius: Math.min(radius || 20, 40), up: up || 16, down: down || 12 })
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

      'engine.migration': () => ({ ...e.migration, backups: listBackups(e.dataDir) }),
      'backup.list': () => listBackups(e.dataDir),
      'backup.create': ({ label }) => { e.saveAll(); return createBackup(e.dataDir, label || 'manual') },
      // Explicit approval and the exact backup name are required; the current save is backed up first.
      'backup.restore': async ({ name, approve, confirmName }) => {
        if (approve !== true || confirmName !== name) throw new Error('Restoring replaces the current civilisation. Approve it explicitly and confirm the backup name.')
        if (!listBackups(e.dataDir).some(b => b.name === name)) throw new Error('unknown backup')
        for (const id of [...e.agents.keys()]) e.stopAgent(id)
        await e.clients.disconnectAll('restoring a backup').catch(() => {})
        e.saveAll(); e.stopFeeds(); e.store.freeze()
        const r = restoreBackup(e.dataDir, { name, approve, confirmName })
        // The host starts a fresh engine on the restored files (main.js / the Windows runtime).
        r.reloaded = e.onRestart ? (await e.onRestart(), true) : false
        e.emit('engine.restored', r)
        return r
      },

      'season.createOneBlockEarthS1': (p) => e.createOneBlockEarthSeason1(p || {}),
      'season.createOneBlockUniverseS1': (p) => e.createOneBlockUniverseSeason1(p || {}),
      'oneblock.state': () => ({ state: e.oneblock.state, phases: e.oneblock.phases.map(p => ({ id: p.id, name: p.name, at: p.at, requires: (p.requires || []).map(r => r.why) })), roles: ONEBLOCK_ROLES }),
      'oneblock.refresh': () => e.requestOneBlockStatus(),
      'population.plan': () => {
        const pop = readJSON('population/oneblock-earth.json')
        const accounts = e.accounts.list().filter(a => a.status === 'active').length
        return { ...pop, activeAccounts: accounts, online: e.clients.online().length, maxClients: e.settings.maxClients }
      },

      'harvest.summary': () => { const c = e.harvest.classify(); return { counts: c.counts, byPhase: e.harvest.byPhase().map(p => ({ phase: p.phase, total: p.total, added: p.added.length })), progression: e.harvest.checkProgression(), closedCycles: e.harvest.cycles().filter(x => x.closed) } },
      'harvest.items': ({ status, phase, q, limit }) => e.harvest.classify().items.filter(i => (!status || i.status === status) && (!phase || i.firstPhase === phase) && (!q || i.id.includes(q) || i.name.toLowerCase().includes(String(q).toLowerCase()))).slice(0, Math.min(limit || 200, 2000)).map(i => ({ id: i.id, name: i.name, status: i.status, firstPhase: i.firstPhase, renewable: i.renewable, via: i.via?.kind || null })),
      'harvest.entry': ({ item }) => e.harvest.entry(item),

      'resources.ledger': () => ({ totals: e.resources.totals(), holders: [...e.resources.holders.values()].map(h => ({ id: h.id, kind: h.kind, name: h.name, pos: h.pos || null, items: Object.keys(h.counts).length, observedAt: h.t })), reservations: e.resources.listReservations(), forecast: e.resources.forecast(), basis: 'Server inventories of AI players and containers they opened.' }),
      'resources.reserve': (a) => e.resources.reserve(a),
      'resources.release': ({ id }) => e.resources.release(id),
      'resources.resolve': ({ item, count, requester }) => { void e.harvest; return e.resources.resolveMissing({ item, count, requester, currentPhase: e.oneblock.state.phaseId, farms: e.farms.map(f => ({ ...f, outputs: farmOutputs(f.design) })) }) },

      'farms.designs': () => readJSON('farms/farms.json'),
      'farms.list': () => e.farms,
      'farms.plan': ({ design, x, y, z, playerId }) => {
        const bot = e.clients.get(playerId)?.bot || e.clients.online()[0]?.bot
        const f = readJSON('farms/farms.json').farms.find(d => d.id === design); if (!f) throw new Error('unknown design')
        const { Vec3 } = e._vec3()
        const plan = makePlan(f.layout, { x, y, z }, { isSolidAt: (bx, by, bz) => bot ? bot.blockAt(new Vec3(bx, by, bz))?.boundingBox === 'block' : false, existing: (bx, by, bz) => bot?.blockAt(new Vec3(bx, by, bz))?.name })
        return { design, origin: { x, y, z }, materials: plan.materials, unsupported: plan.unsupported.length, actions: plan.actions.length, shortages: e.resources.shortages(plan.materials), checkedAgainst: bot ? 'the world as an online player sees it' : 'nothing (no player online): support not checked' }
      },
      'farms.build': async ({ playerId, design, x, y, z }) => {
        const a = e.agents.get(playerId); if (!a) throw new Error('player not online')
        return a.execute({ name: 'buildFarm', args: { design, x, y, z } }, 'user')
      },

      'jobs.list': ({ status }) => e.jobs.list(status),
      'jobs.post': (j) => { const job = e.jobs.post({ ...j, postedBy: j.postedBy || 'Zachary' }); e.store.writeSoon('jobs', () => e.jobs.toJSON()); return job },
      'jobs.assign': () => e.resources.assign(e.jobs.list('open'), e.clients.online().map(c => { const n = e.player(c.playerId)?.characterName; return { name: n, professions: e.civ.professions[n] || {}, position: c.bot?.entity?.position, busy: !!e.agents.get(c.playerId)?.current } })),

      'society.view': () => ({ ...e.civ.view(), professionsCatalog: PROFESSIONS, governments: GOVERNMENTS }),
      'society.setGovernment': ({ id }) => { const tech = e.oneblock.state.age ? loadAges().ages.get(e.oneblock.state.age)?.tech ?? 0 : 0; const g = e.civ.setGovernment(id, tech); e.chronicle()?.add({ type: 'government', text: `Government changed to ${g.name}`, source: 'user' }); e.store.writeSoon('society', () => e.civ.toJSON()); return g },
      'society.callElection': (a) => { const el = e.civ.callElection({ ...a, calledBy: a.calledBy || 'Zachary' }); e.chronicle()?.add({ type: 'election', text: `Election called for ${el.office}: ${el.candidates.join(', ')}`, source: 'user' }); e.store.writeSoon('society', () => e.civ.toJSON()); return el },
      'society.vote': ({ electionId, choice, reason }) => { const r = e.civ.vote(electionId, (e.season()?.humans || e.settings.humans)[0], choice, reason); e.store.writeSoon('society', () => e.civ.toJSON()); return r },
      'society.closeElection': ({ electionId }) => { const el = e.civ.close(electionId); e.chronicle()?.add({ type: 'election', text: el.result.winner ? `${el.result.winner} elected ${el.office} (${el.result.ballots} ballots)` : `Election for ${el.office} ended without a winner`, source: 'engine', data: el.result }); e.store.writeSoon('society', () => e.civ.toJSON()); return el },
      'society.proposeLaw': ({ text }) => { const r = e.civ.proposeLaw({ text, proposedBy: (e.season()?.humans || e.settings.humans)[0] }); e.store.writeSoon('society', () => e.civ.toJSON()); return r },

      'economy.view': () => e.economy.view(),
      'economy.checkpoint': () => e.economy.checkpoint(),

      ...wardrobeRpc(e),
      'wardrobe.catalog': () => catalogSummary(),
      'wardrobe.outfit': ({ playerId, occasion, temperature }) => {
        const bot = e.clients.get(playerId)?.bot; if (!bot) throw new Error('player not online')
        return { owned: Object.values(garmentsFromItems(bot.inventory.slots.filter(Boolean))), ...chooseOutfit(garmentsFromItems(bot.inventory.slots.filter(Boolean)), { occasion, temperature, era: e.oneblock.state.age }) }
      },
      'wardrobe.tailorOptions': () => {
        const ages = loadAges()
        const track = ages.tracks.find(t => t.id === (e.oneblock.state.trackId || 'history'))
        const idx = track ? track.ages.indexOf(e.oneblock.state.age) : -1
        const unlocked = idx >= 0 ? track.ages.slice(0, idx + 1) : ['paleolithic']
        return tailorOptions({ unlockedEras: unlocked, stock: e.resources.totals(), limit: 60 })
      },

      'ages.timeline': () => { const a = loadAges(); return { tracks: a.tracks, alternateHistory: a.alternateHistory, ages: [...a.ages.values()].map(x => ({ id: x.id, name: x.name, region: x.region, dates: x.dates, layer: x.layer, pack: x.pack, labels: x.labels, tech: x.tech, milestones: x.milestones, events: x.events, sources: x.sources, clothing: x.clothing, currency: x.currency })), current: e.oneblock.state } },

      'chronicle.list': ({ since, types, limit }) => e.chronicle()?.list({ since, types, limit }) || [],
      'chronicle.timeline': () => e.chronicle()?.timeline() || [],
      'chronicle.stateAt': ({ i }) => e.chronicle()?.stateAt(i) ?? null,

      'earth.regions': () => {
        const cfg = earthRegions()
        return { modes: EARTH_MODES, placement: e.settings.earthPlacement, attribution: GEO_ATTRIBUTION, regions: cfg.regions.map((r, i) => { const bp = loadBlueprint(r.id); return { ...r, world: worldBlockFor(r, { placement: e.settings.earthPlacement, anchorY: cfg.defaults.anchorY, index: i }), blueprint: !!bp, tiles: bp ? tileCount(bp) : 0, ...(bp ? e.buildLedger.regionStatus(bp) : { status: 'planned' }) } }) }
      },
      'earth.blueprint': ({ id, step }) => {
        const bp = loadBlueprint(id); if (!bp) throw new Error('no blueprint')
        const k = Math.max(1, step || 4); const out = []
        for (let j = 0; j < bp.size; j += k) for (let i = 0; i < bp.size; i += k) out.push(bp.heightsArr[j * bp.size + i], bp.surfaceArr[j * bp.size + i])
        return { id, name: bp.name, size: bp.size, step: k, origin: bp.origin, anchor: bp.anchor, elevation: bp.elevation, palette: bp.palette, samples: out, water: bp.water, attribution: bp.attribution, distortionAtCorner: bp.distortionAtCorner, landmarks: bp.landmarks }
      },
      'earth.survey': ({ id }) => { e.buildLedger.survey(id, { by: (e.season()?.humans || e.settings.humans)[0] }); e.store.writeSoon('earth', () => ({ placement: e.settings.earthPlacement, ledger: e.buildLedger.toJSON() })); e.chronicle()?.add({ type: 'earth', text: `Region surveyed: ${id}`, source: 'user' }); return true },
      'earth.planTile': ({ id, tx, tz, playerId }) => {
        const bp = loadBlueprint(id); if (!bp) throw new Error('no blueprint')
        const bot = e.clients.get(playerId)?.bot || e.clients.online()[0]?.bot
        const { Vec3 } = e._vec3()
        const layout = tileLayout(bp, tx, tz)
        const plan = makePlan(layout, { x: 0, y: 0, z: 0 }, { isSolidAt: (x, y, z) => bot ? bot.blockAt(new Vec3(x, y, z))?.boundingBox === 'block' : false, existing: (x, y, z) => bot?.blockAt(new Vec3(x, y, z))?.name })
        return { id, tile: { tx, tz }, blocks: layout.blocks.length, materials: plan.materials, shortages: e.resources.shortages(plan.materials), unsupported: plan.unsupported.length, note: plan.unsupported.length ? 'Some blocks have nothing to be placed against yet: build outward from existing ground or a bridge.' : '' }
      },
      'earth.buildTile': async ({ id, tx, tz, playerId }) => {
        const bp = loadBlueprint(id); if (!bp) throw new Error('no blueprint')
        const c = e.clients.get(playerId); if (!c?.bot) throw new Error('player not online')
        const { Vec3 } = e._vec3()
        const bot = c.bot
        e.agents.get(playerId)?.pause()
        try {
          const plan = makePlan(tileLayout(bp, tx, tz), { x: 0, y: 0, z: 0 }, { isSolidAt: (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.boundingBox === 'block', existing: (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name })
          const res = await new PlanExecutor(bot, { pace: () => e.buildPause() }).run(plan)
          const n = e.buildLedger.recordResults(id, res.results, e.player(playerId)?.characterName)
          e.buildLedger.verify((x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name ?? null)
          e.store.writeSoon('earth', () => ({ placement: e.settings.earthPlacement, ledger: e.buildLedger.toJSON() }))
          e.chronicle()?.add({ type: 'earth', text: `${e.player(playerId)?.characterName} placed ${n} blocks of ${bp.name} tile ${tx},${tz}`, source: 'server data' })
          return { placed: n, done: res.done, stopReason: res.stopReason || null, failed: (res.failed || []).length, status: e.buildLedger.regionStatus(bp) }
        } finally { e.agents.get(playerId)?.resume() }
      },
      'earth.verify': ({ playerId }) => {
        const bot = e.clients.get(playerId)?.bot || e.clients.online()[0]?.bot; if (!bot) throw new Error('no player online')
        const { Vec3 } = e._vec3()
        return e.buildLedger.verify((x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name ?? null)
      },
      'earth.milestones': () => e.buildLedger.milestones(earthRegions().regions.map(r => loadBlueprint(r.id)).filter(Boolean).map(bp => e.buildLedger.regionStatus(bp))),

      'pov.profiles': () => ({ profiles: POV_PROFILES, selected: e.settings.povProfile }),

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

function WORK_GOALS_LIST () { return Object.entries(WORK_GOALS).map(([id, g]) => ({ id, ...g })) }

function farmOutputs (designId) {
  const f = readJSON('farms/farms.json').farms.find(d => d.id === designId)
  if (!f?.output) return []
  return [String(f.output.block || f.output.item || '').replace(/^minecraft:/, '')].filter(Boolean)
}

function oneBlockRoster () {
  const base = { traits: { intelligence: 7, pvpSkill: 3, buildingSkill: 6, survivalSkill: 7, exploration: 5, sociability: 7, loyalty: 8, riskTolerance: 3, leadership: 5, negotiation: 5 }, moralAlignment: 'neutral good', chatty: 0.5 }
  const p = (characterName, personality, ambitions, traits) => normalizeProfile({ ...base, characterName, personality, ambitions, traits: { ...base.traits, ...traits } })
  return [
    p('Asher', 'Confident, ambitious builder who loves big plans and finishing them.', 'Design and build the first city of One Block Earth.', { buildingSkill: 9, leadership: 7 }),
    p('Kai', 'Calm, inventive engineer who automates everything twice.', 'Make the island self-sufficient with working farms and machines.', { intelligence: 9 }),
    p('Rowan', 'Patient, caring farmer who keeps everyone fed and the land green.', 'Never let the team go hungry; grow every crop.', { survivalSkill: 9 }),
    p('Theo', 'Curious, upbeat explorer who mines with care and loves discoveries.', 'Unlock every One Block phase and reach the Nether.', { exploration: 10, riskTolerance: 5 }),
    p('Jasper', 'Charming organiser and storyteller: keeps the accounts, makes the clothes, writes the history.', 'Run a fair economy and record the history of the world.', { sociability: 10, negotiation: 9 })
  ]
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

Engine.prototype._vec3 = function () { return { Vec3: requireVec3() } }
let _Vec3 = null
function requireVec3 () { if (!_Vec3) _Vec3 = createRequire(import.meta.url)('vec3').Vec3; return _Vec3 }

export { sleep }
