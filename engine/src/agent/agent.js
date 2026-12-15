// AI player runtime: deterministic reflexes for real-time safety, J.A.R.V.I.S. (local LLM) for
// higher-level decisions and conversation, the skill registry for every action.
import { EventEmitter } from 'node:events'
import { mcdata, skills, world, runSkill } from '../mindcraftBridge.js'
import { validateAction, describeActionsForPrompt, ACTIONS_BY_NAME, ValidationError } from './skillRegistry.js'
import { buildDecisionGrammar, parseDecision } from './grammar.js'
import { ruleDecision } from './rulePlanner.js'
import { describeProfile } from './personality.js'
import { logger } from '../util/log.js'

const ACTION_TIMEOUT_MS = 180000
const SOCIAL_PATTERNS = {
  accept: /\b(deal|accept|agreed|i'?m in|we'?re allies|let'?s team|sure,? let'?s)\b/i,
  propose: /\b(alliance|team up|ally with|join (me|us)|truce)\b/i,
  breakAlliance: /\b(alliance is over|end(ing)? (our|the) alliance|break(ing)? (our|the) alliance|no longer allies)\b/i,
  war: /\b(declare war|this means war|we are at war|i declare war)\b/i
}

export class AgentRuntime extends EventEmitter {
  constructor ({ profile, client, memory, scheduler, ctx }) {
    super()
    this.profile = profile
    this.client = client
    this.memory = memory
    this.scheduler = scheduler
    this.ctx = ctx
    this.log = logger('agent:' + profile.characterName)
    this.state = { mode: 'offline', action: null, lastDecision: null, lastResult: null, lastError: null, decisionsBy: { jarvis: 0, rules: 0 }, invalidModelOutputs: 0 }
    this.paused = false
    this.current = null // { name, args, controller, source, started }
    this.lastThinkAt = 0
    this.lastChatAt = 0
    this.conversationDepth = new Map()
    this.recentHeard = []
    this.pendingProposals = new Map()
    this.timers = []
    this._onChat = d => this._handleChat(d)
    this._onDeath = d => this._handleDeath(d)
    this._onSpawn = () => this._onSpawned()
  }

  get bot () { return this.client.bot }
  get name () { return this.profile.characterName }

  start () {
    this.client.on('chat', this._onChat)
    this.client.on('whisper', this._onChat)
    this.client.on('death', this._onDeath)
    this.client.on('spawned', this._onSpawn)
    this.client.on('respawned', this._onSpawn)
    if (this.client.isOnline) this._onSpawned()
    this.timers.push(setInterval(() => this._reflexTick(), 500))
    this.timers.push(setInterval(() => this._plannerTick(), 2000))
    this.timers.push(setInterval(() => this._observe(), 5000))
  }

  stop () {
    for (const t of this.timers) clearInterval(t)
    this.timers = []
    this.client.off('chat', this._onChat); this.client.off('whisper', this._onChat)
    this.client.off('death', this._onDeath); this.client.off('spawned', this._onSpawn); this.client.off('respawned', this._onSpawn)
    this.interrupt('agent stopped')
    this.scheduler.cancelAgent(this.profile.id)
    this.memory.flush()
    this._setMode('offline')
  }

  pause () { this.paused = true; this.interrupt('paused'); this.scheduler.cancelAgent(this.profile.id); this._setMode('paused') }
  resume () { this.paused = false; this._setMode('idle') }

  _setMode (mode, extra = {}) {
    this.state.mode = mode
    Object.assign(this.state, extra)
    this.emit('status', this.status())
  }

  status () {
    return { playerId: this.profile.id, name: this.name, paused: this.paused, ...this.state, action: this.current ? { name: this.current.name, args: this.current.args, source: this.current.source, since: this.current.started } : null }
  }

  _onSpawned () {
    if (!this.bot) return
    this.memory.noteExplored(this.bot.entity.position)
    if (!this.paused) this._setMode('idle')
  }

  // ---------- actions ----------
  interrupt (reason) {
    if (!this.current) return
    this.log.info(`interrupt ${this.current.name}: ${reason}`)
    this.current.controller.abort()
  }

  async execute (proposal, source = 'jarvis') {
    if (!this.bot || !this.client.isOnline) throw new Error('not in game')
    const { def, args } = validateAction(proposal, { registry: this.bot.registry, permissions: this.ctx.permissions(this.profile.id) })
    if (this.current) { this.interrupt(`replaced by ${def.name}`); await this.current.done.catch(() => {}) }
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), ACTION_TIMEOUT_MS)
    const ctx = this._actionContext()
    const cur = { name: def.name, args, controller, source, started: Date.now() }
    this.current = cur
    this._setMode(source === 'reflex' ? 'reflex' : 'acting')
    this.emit('action', { playerId: this.profile.id, name: def.name, args, source })
    cur.done = runSkill(this.bot, (bot, ...a) => def.run(ctx, args, controller.signal), [], { signal: controller.signal })
    const result = await cur.done.finally(() => clearTimeout(timer))
    if (this.current === cur) this.current = null
    result.action = def.name
    result.source = source
    this.state.lastResult = { ...result, output: (result.output || '').slice(-600), t: Date.now() }
    if (!this.paused && this.client.isOnline) this._setMode('idle')
    this.emit('actionResult', { playerId: this.profile.id, ...this.state.lastResult })
    return result
  }

  _actionContext () {
    const self = this
    return {
      bot: this.bot,
      memory: this.memory,
      plans: this.ctx.plans(),
      rememberPlace (name) { const e = self.memory.rememberPlace(name, self.bot.entity.position, { source: 'seen', dimension: self.bot.game?.dimension }); skills.log(self.bot, `Remembered ${e.name} at ${e.x} ${e.y} ${e.z}.`); return true },
      async goToRememberedPlace (name) {
        const p = self.memory.findPlace(name)
        if (!p) { skills.log(self.bot, `I don't know a place called ${name}.`); return false }
        return skills.goToPosition(self.bot, p.x, p.y, p.z, 2)
      },
      setGoal (goal) { self.memory.setObjective('current', goal); return true },
      async giveTracked (player, item, num) {
        const ok = await skills.giveToPlayer(self.bot, item, player, num)
        if (ok) { self.memory.recordTrade({ with: player, gave: `${num} ${item}`, got: null, status: 'gift' }); self.memory.adjust(player, { affinity: 0.1, note: 'I gave a gift' }) }
        return ok
      },
      async attackPlayer (player) {
        const target = self.bot.players[player]?.entity
        if (!target) { skills.log(self.bot, `I can't see ${player}.`); return false }
        self.memory.recordBattle({ opponent: player, outcome: 'started', position: target.position, dimension: self.bot.game?.dimension })
        self.ctx.emit('battle', { playerId: self.profile.id, attacker: self.name, target: player, position: target.position })
        return skills.attackEntity(self.bot, target, true)
      },
      async social (kind, a) { return self._social(kind, a) },
      name: self.name,
      services: self.ctx.services ? self.ctx.services(self.profile.id) : null
    }
  }

  async _social (kind, a) {
    const say = (text) => this._say(text, true)
    switch (kind) {
      case 'proposeAlliance':
        this.pendingProposals.set(a.player, { t: Date.now(), terms: a.terms })
        await say(`${a.player}, want to form an alliance? ${a.terms}`)
        break
      case 'acceptAlliance': {
        const offered = this.memory.data.conversations.slice(-60).some(c => c.from === a.player && SOCIAL_PATTERNS.propose.test(c.text) && Date.now() - c.t < 30 * 60000)
        if (!offered) { skills.log(this.bot, `${a.player} has not offered an alliance.`); return false }
        this.memory.startAlliance(a.player, 'accepted their offer')
        await say(`Deal, ${a.player}. We're allies.`)
        this.ctx.emit('social', { kind: 'alliance', a: this.name, b: a.player, source: 'chat' })
        break
      }
      case 'breakAlliance': {
        const ended = this.memory.endAlliance(a.player, { by: this.name, reason: a.reason })
        if (!ended) { skills.log(this.bot, `No alliance with ${a.player}.`); return false }
        await say(`${a.player}, our alliance is over. ${a.reason}`)
        this.ctx.emit('social', { kind: 'allianceEnded', a: this.name, b: a.player, reason: a.reason, source: 'chat' })
        break
      }
      case 'declareWar':
        this.memory.declareWar(a.player, this.name)
        await say(`${a.player}, I declare war on you. ${a.reason}`)
        this.ctx.emit('social', { kind: 'war', a: this.name, b: a.player, reason: a.reason, source: 'chat' })
        break
      case 'offerTrade':
        this.memory.recordTrade({ with: a.player, gave: `${a.giveCount} ${a.give}`, got: `${a.wantCount} ${a.want}`, status: 'offered' })
        await say(`${a.player}, I'll trade ${a.giveCount} ${a.give} for ${a.wantCount} ${a.want}.`)
        break
      case 'makePromise':
        this.memory.recordPromise({ to: a.player, text: a.promise })
        await say(`${a.player}, I promise: ${a.promise}`)
        break
      case 'callMeeting': {
        const place = this.memory.findPlace(a.place)
        const where = place ? `${place.x} ${place.y} ${place.z}` : (/^-?\d+ -?\d+ -?\d+$/.test(a.place) ? a.place : null)
        if (!where) { skills.log(this.bot, `I don't know where ${a.place} is.`); return false }
        await say(`Meeting at ${where}: ${a.topic}`)
        this.ctx.emit('social', { kind: 'meeting', a: this.name, where, topic: a.topic, source: 'chat' })
        break
      }
      default: return false
    }
    return true
  }

  async _say (text, force = false) {
    const clean = String(text || '').replace(/[\r\n§]/g, ' ').trim().slice(0, 240)
    if (!clean || !this.client.isOnline) return false
    if (!force && Date.now() - this.lastChatAt < 6000) return false
    if (!this.ctx.chatLimiter.take()) return false
    this.lastChatAt = Date.now()
    this.client.say(clean)
    this.memory.said(clean)
    this.ctx.emit('agentChat', { playerId: this.profile.id, name: this.name, text: clean })
    return true
  }

  // ---------- reflexes (no LLM) ----------
  _reflexTick () {
    const bot = this.bot
    if (!bot || !bot.entity || this.paused) return
    if (this.client.state === 'dead') return
    if (this.current?.source === 'reflex') return
    try {
      if (bot.entity.isInLava) return this._reflex({ name: 'moveAway', args: { blocks: 4 } }, 'in lava', () => skills.escapeLava(bot))
      if (bot.oxygenLevel != null && bot.oxygenLevel < 8 && bot.entity.isInWater) return this._reflex(null, 'drowning', () => skills.swimToSurface(bot))
      const me = bot.entity.position
      const hostiles = Object.values(bot.entities).filter(e => e !== bot.entity && e.position && e.position.distanceTo(me) < 8 && mcdata.isHostile(e))
      if (hostiles.length) {
        const t = this.profile.traits
        const retreatAt = 6 + (10 - t.riskTolerance) * 0.8 - t.pvpSkill * 0.3
        if (bot.health <= retreatAt) return this._reflex({ name: 'avoidEnemies', args: { distance: 20 } }, `low health (${bot.health}) near ${hostiles[0].name}`)
        return this._reflex({ name: 'defendSelf', args: {} }, `${hostiles[0].name} nearby`)
      }
      if (bot.food < 14 && !this.current) {
        const foods = Object.keys(bot.registry.foodsByName || {})
        const inv = world.getInventoryCounts(bot)
        if (foods.some(f => inv[f] > 0)) return this._reflex({ name: 'eat', args: {} }, 'hungry')
      }
    } catch (e) { this.log.debug('reflex error ' + e.message) }
  }

  _reflex (proposal, why, fn) {
    this.emit('reflex', { playerId: this.profile.id, why })
    if (fn) {
      if (this.current) this.interrupt('reflex: ' + why)
      const controller = new AbortController()
      const cur = { name: 'reflex', args: { why }, controller, source: 'reflex', started: Date.now() }
      this.current = cur
      cur.done = runSkill(this.bot, fn, [], { signal: controller.signal }).finally(() => { if (this.current === cur) this.current = null })
      return
    }
    this.execute(proposal, 'reflex').catch(e => { this.state.lastError = e.message })
  }

  _handleDeath () {
    const bot = this.bot
    const cause = this.ctx.lastDeathMessageFor(this.name)
    this.memory.recordDeath({ cause: cause?.text || 'unknown', killer: cause?.killer || null, position: bot?.entity?.position && { x: Math.round(bot.entity.position.x), y: Math.round(bot.entity.position.y), z: Math.round(bot.entity.position.z) }, dimension: bot?.game?.dimension })
    this.interrupt('died')
    setTimeout(() => {
      if (this.ctx.isEliminated(this.name)) { this.log.info('eliminated: not respawning'); return }
      this.client.respawn()
    }, 3000 + Math.random() * 3000)
  }

  // ---------- perception ----------
  _observe () {
    const bot = this.bot
    if (!bot?.entity) return
    this.memory.noteExplored(bot.entity.position)
    for (const name of ['diamond_ore', 'deepslate_diamond_ore', 'iron_ore', 'deepslate_iron_ore', 'ancient_debris', 'chest', 'nether_portal', 'end_portal_frame', 'spawner']) {
      const def = bot.registry.blocksByName[name]
      if (!def) continue
      const b = bot.findBlock({ matching: def.id, maxDistance: 24 })
      if (b && bot.canSeeBlock?.(b)) {
        if (/ore|debris/.test(name)) this.memory.noteResource(name, b.position, bot.game?.dimension)
        else if (!this.memory.findPlace(`${name} ${b.position.x} ${b.position.z}`)) this.memory.rememberPlace(`${name} ${b.position.x} ${b.position.z}`, b.position, { source: 'seen', dimension: bot.game?.dimension })
      }
    }
    for (const p of Object.values(bot.players)) {
      if (p.username !== bot.username && p.entity && p.entity.position.distanceTo(bot.entity.position) < 24) this.memory.rel(p.username).lastSeen = Date.now()
    }
  }

  observationText () {
    const bot = this.bot
    const inv = world.getInventoryCounts(bot)
    const t = bot.time?.timeOfDay ?? 0
    const phase = t < 12000 ? 'day' : t < 13800 ? 'sunset' : t < 22200 ? 'night' : 'sunrise'
    const players = world.getNearbyPlayerNames(bot).map(n => `${n} (${this.memory.rel(n).status})`)
    const maxHp = this.ctx.maxHealth(this.profile.id)
    const lines = [
      `Day ${bot.time?.day ?? '?'}, ${phase}${bot.isRaining ? ', raining' : ''}. Dimension: ${bot.game?.dimension}. Biome: ${safe(() => world.getBiomeName(bot))}.`,
      `Health ${Math.round(bot.health)}/${Math.round(maxHp)} (${(maxHp / 2).toFixed(0)} hearts max), food ${bot.food}/20.`,
      `Position: ${Math.round(bot.entity.position.x)} ${Math.round(bot.entity.position.y)} ${Math.round(bot.entity.position.z)}.`,
      `Inventory: ${Object.entries(inv).map(([k, v]) => `${k} x${v}`).join(', ') || 'empty'}.`,
      `Blocks around: ${safe(() => world.getNearbyBlockTypes(bot, 12).slice(0, 18).join(', '))}.`,
      `Creatures around: ${safe(() => world.getNearbyEntityTypes(bot).slice(0, 10).join(', ')) || 'none'}.`,
      `Players you can see: ${players.join(', ') || 'none'}.`,
      `Your long-term goal: ${this.memory.data.objectives.longTerm?.text || this.profile.ambitions || 'survive'}. Current goal: ${this.memory.data.objectives.current?.text || 'none'}.`,
      this.ctx.seasonContext(this.profile.id),
      this.state.lastResult ? `Last action ${this.state.lastResult.action}: ${this.state.lastResult.ok ? 'succeeded' : 'failed'}. ${(this.state.lastResult.output || this.state.lastResult.error || '').slice(-300)}` : '',
      `Recent chat:\n${this.recentHeard.slice(-8).map(c => `  ${c.from}: ${c.message}`).join('\n') || '  (none)'}`,
      `Relationships:\n${this.memory.relationshipSummary(6).map(s => '  ' + s).join('\n') || '  (none yet)'}`,
      `Memories:\n${this.memory.retrieve(this.recentHeard.slice(-3).map(c => c.message).join(' ') + ' ' + (this.memory.data.objectives.current?.text || ''), 6).map(s => '  ' + s).join('\n') || '  (none)'}`
    ]
    return lines.filter(Boolean).join('\n')
  }

  _messages (trigger) {
    const perms = this.ctx.permissions(this.profile.id)
    const system = [
      describeProfile(this.profile),
      '',
      'You play legitimately through the actions below. You never use commands, cheats or exploits. You only know what you have seen, been told, or remember. Do not invent coordinates or claim to know other players\' bases or inventories unless your memories say so.',
      'Reply with one JSON object: {"thought": "<short private reasoning>", "say": "<public chat message or empty>", "action": {"name": "<action>", "args": {...}}}. Keep chat short, casual and in character.',
      'Actions:',
      describeActionsForPrompt(a => !a.requires || !!perms[a.requires])
    ].join('\n')
    return [{ role: 'system', content: system }, { role: 'user', content: `${this.observationText()}\n\n${trigger}` }]
  }

  // ---------- planning ----------
  _plannerTick () {
    if (this.paused || !this.bot?.entity || !this.client.isOnline || this.client.state === 'dead') return
    if (this.current || this.state.mode === 'thinking') return
    if (this.ctx.aiPaused?.()) return // Universal Chronos AI subsystem at 0×
    const interval = this.profile.reasoningIntervalSec * 1000 * this.ctx.reasoningScale()
    if (Date.now() - this.lastThinkAt < Math.min(interval, 8000) && this.state.lastResult) return
    this.lastThinkAt = Date.now()
    this.decide('What do you do next?', 3, 'plan').catch(e => { this.state.lastError = e.message })
  }

  async decide (trigger, priority, kind) {
    let decision = null
    const perms = this.ctx.permissions(this.profile.id)
    if (this.ctx.modelReady() && this.state.invalidModelOutputs < 5) {
      this._setMode('thinking')
      try {
        const res = await this.scheduler.submit({
          agentId: this.profile.id,
          kind,
          priority,
          messages: this._messages(trigger),
          grammar: buildDecisionGrammar({ allow: a => !a.requires || !!perms[a.requires] }),
          maxTokens: 200,
          temperature: 0.6 + this.profile.traits.riskTolerance * 0.03
        })
        decision = parseDecision(res.text)
        validateAction(decision.action, { registry: this.bot?.registry, permissions: perms })
        decision.source = 'jarvis'
        this.state.invalidModelOutputs = 0
      } catch (e) {
        if (['ESUPERSEDED', 'ECANCELLED'].includes(e.code)) { this._setMode('idle'); return null }
        if (e instanceof ValidationError || e instanceof SyntaxError) this.state.invalidModelOutputs++
        this.state.lastError = 'model: ' + e.message
        decision = null
      }
    }
    if (!this.bot?.entity || !this.client.isOnline) return null
    if (!decision) {
      if (kind !== 'plan') { this._setMode('idle'); return null } // no rule-based chat replies: rules don't talk
      decision = ruleDecision({ bot: this.bot, profile: this.profile, memory: this.memory, perms })
    }
    this.state.decisionsBy[decision.source]++
    this.state.lastDecision = { ...decision, t: Date.now() }
    this.emit('decision', { playerId: this.profile.id, ...this.state.lastDecision })
    // Replies to a human skip the per-player 6 s cooldown; the shared chat rate limiter still applies.
    if (decision.say) await this._say(decision.say, kind === 'chat' && priority <= 1)
    if (decision.action && decision.action.name !== 'idle') {
      try { await this.execute(decision.action, decision.source) } catch (e) { this.state.lastError = e.message; this._setMode('idle') }
    } else this._setMode('idle')
    return decision
  }

  // ---------- conversation ----------
  _handleChat ({ from, message }) {
    if (!from || from === this.bot?.username) return
    this.recentHeard.push({ from, message, t: Date.now() })
    if (this.recentHeard.length > 30) this.recentHeard.shift()
    this.memory.heard({ from, text: message })
    this._detectSocial(from, message)
    if (this.paused) return
    const isHuman = this.ctx.isHuman(from)
    const addressed = new RegExp(`\\b${this.name}\\b`, 'i').test(message) || new RegExp(`\\b${this.bot?.username}\\b`, 'i').test(message)
    const depth = (this.conversationDepth.get(from) || 0)
    if (!isHuman && depth >= 4) return // stop AI-to-AI chat loops
    // A human who addresses a player by name always gets an answer; other chatter is probabilistic.
    const p = addressed && isHuman ? 1 : addressed ? 0.95 : isHuman ? 0.6 * this.profile.chatty + 0.2 : 0.35 * this.profile.chatty
    if (Math.random() > p) return
    this.conversationDepth.set(from, isHuman ? 0 : depth + 1)
    setTimeout(() => this.conversationDepth.set(from, 0), 120000).unref?.()
    this.decide(`${from} said in chat: "${message}". Respond in character (set "say"), and choose an action (idle is fine).`, isHuman ? 1 : 2, 'chat')
      .catch(e => { this.state.lastError = e.message })
  }

  _detectSocial (from, message) {
    const mine = this.pendingProposals.get(from)
    if (mine && SOCIAL_PATTERNS.accept.test(message) && Date.now() - mine.t < 30 * 60000) {
      this.pendingProposals.delete(from)
      this.memory.startAlliance(from, mine.terms)
      this.ctx.emit('social', { kind: 'alliance', a: this.name, b: from, source: 'chat' })
    }
    if (SOCIAL_PATTERNS.breakAlliance.test(message) && new RegExp(`\\b${this.name}\\b`, 'i').test(message)) {
      if (this.memory.endAlliance(from, { by: from, reason: message })) this.ctx.emit('social', { kind: 'betrayal', by: from, against: this.name, source: 'chat' })
    }
    if (SOCIAL_PATTERNS.war.test(message) && new RegExp(`\\b${this.name}\\b`, 'i').test(message)) this.memory.declareWar(from, from)
  }
}

function safe (fn) { try { return fn() } catch { return '?' } }
export { ACTIONS_BY_NAME }
