// Universal Chronos: the speed controller.
//
// Multipliers are REQUESTED target rates. The world multiplier is applied with the vanilla
// `/tick rate` command over RCON (20 ticks/s = 1×); what the server actually achieves is measured
// with `/tick query` and reported next to the request. Nothing here creates items, blocks or
// progress: a faster world only means crops, furnaces, mobs and the day cycle advance faster, and
// every block the AI players place still comes from their inventories through the normal executor.
//
// Safety rules:
//  - Requires RCON to a server the user administers (RCON login is the administrator check).
//  - Only the user can change speed (app RPC). No agent action or skill can reach this module.
//  - While a human player is online the world is held at humanCap (default 1×): vanilla clients
//    follow the server tick rate, so a person would otherwise be moved at an accelerated rate.
//  - Auto-throttle lowers the applied rate when the server cannot keep up, instead of letting it
//    fall behind.
import { EventEmitter } from 'node:events'
import { parseTickQuery } from './rcon.js'

export const MULTIPLIERS = [0, 0.25, 0.5, 1, 2, 3, 5, 10, 20, 50, 100]
export const SUBSYSTEMS = {
  world: 'Server ticks: crops, smelting, mobs, redstone, day/night (vanilla /tick rate).',
  construction: 'AI build pacing: the pause between block placements, divided by this multiplier.',
  ai: 'AI deliberation: how often idle AI players plan their next task.',
  citizens: 'Persistent citizen records (Tier B/C): how fast their daily schedules advance.'
}
export const MODES = {
  strict: { name: 'Strict Survival', worldCap: 3, constructionCap: 1, note: 'Only the world ticks faster (up to 3×). AI players build at their watchable pace. All vanilla rules.' },
  engineering: { name: 'Engineering Survival', worldCap: 20, constructionCap: 10, note: 'World up to 20×; AI build pauses shortened. Every block still comes from inventory.' },
  fastforward: { name: 'Civilization Fast Forward', worldCap: 100, constructionCap: 100, note: 'Up to 100× requested, only while no human is online. The server decides what it can actually reach.' }
}
const BASE_TPS = 20
const MIN_RATE = 1 // /tick rate accepts 1.0 to 10000

export function effectiveRequest ({ requested, mode, humansOnline, humanCap = 1 }) {
  const m = MODES[mode] || MODES.strict
  const out = {}; const reasons = []
  for (const k of Object.keys(SUBSYSTEMS)) {
    let v = Number(requested[k] ?? 1)
    const cap = k === 'world' ? m.worldCap : k === 'construction' ? m.constructionCap : m.worldCap
    if (v > cap) { reasons.push(`${k} capped at ${cap}× by ${m.name}`); v = cap }
    if (humansOnline.length && (k === 'world' || k === 'construction') && v > humanCap) { reasons.push(`${k} held at ${humanCap}× while ${humansOnline.join(', ')} ${humansOnline.length > 1 ? 'are' : 'is'} online`); v = humanCap }
    out[k] = v
  }
  return { values: out, reasons }
}

export class ChronosSpeed extends EventEmitter {
  constructor ({ getRcon, humansOnline = () => [], record = () => {}, state = {} } = {}) {
    super()
    this.getRcon = getRcon; this.humansOnline = humansOnline; this.record = record
    this.state = {
      mode: 'strict',
      requested: { world: 1, construction: 1, ai: 1, citizens: 1 },
      humanCap: 1,
      autoThrottle: true,
      applied: { world: 1, construction: 1, ai: 1, citizens: 1 },
      reasons: [],
      measured: null, // last /tick query result
      throttledTo: null,
      lastError: null,
      ...state
    }
    this._slow = 0; this._ok = 0
  }

  toJSON () { const { measured, ...rest } = this.state; return { ...rest, measured: measured ? { ...measured, raw: undefined } : null } }

  view () {
    const m = this.state.measured
    return {
      ...this.toJSON(),
      modes: MODES,
      multipliers: MULTIPLIERS,
      subsystems: SUBSYSTEMS,
      humansOnline: this.humansOnline(),
      achievedWorld: m ? m.achieved ?? achievedMultiplier(m) : null,
      honesty: 'Requested rates are targets, not guarantees. The achieved world rate is measured from the server.'
    }
  }

  async set ({ mode, requested, humanCap, autoThrottle } = {}) {
    if (mode !== undefined) { if (!MODES[mode]) throw new Error(`unknown mode ${mode}`); this.state.mode = mode }
    if (requested) {
      for (const [k, v] of Object.entries(requested)) {
        if (!(k in SUBSYSTEMS)) throw new Error(`unknown subsystem ${k}`)
        if (!MULTIPLIERS.includes(Number(v))) throw new Error(`multiplier must be one of ${MULTIPLIERS.join(', ')}`)
        this.state.requested[k] = Number(v)
      }
    }
    if (humanCap !== undefined) { if (![0.25, 0.5, 1].includes(Number(humanCap))) throw new Error('humanCap must be 0.25, 0.5 or 1'); this.state.humanCap = Number(humanCap) }
    if (autoThrottle !== undefined) this.state.autoThrottle = !!autoThrottle
    this.state.throttledTo = null; this._slow = 0; this._ok = 0
    return this.apply('user')
  }

  // Sends the world rate to the server; other subsystems are engine-side and apply immediately.
  async apply (source) {
    const eff = effectiveRequest({ requested: this.state.requested, mode: this.state.mode, humansOnline: this.humansOnline(), humanCap: this.state.humanCap })
    let world = eff.values.world
    if (this.state.throttledTo != null && world > this.state.throttledTo) { world = this.state.throttledTo; eff.reasons.push(`world throttled to ${world}× (server could not keep up)`) }
    const before = this.state.applied.world
    if (world !== before || source === 'user' || source === 'restore') await this._sendWorld(world)
    this.state.applied = { ...eff.values, world }
    this.state.reasons = eff.reasons
    this.state.lastError = null
    if (world !== before) this.record({ type: 'speed', text: `World speed ${before}× → ${world}× (${source})`, source: source === 'user' ? 'user' : 'engine', data: { requested: this.state.requested, applied: this.state.applied, reasons: eff.reasons } })
    this.emit('change', this.view())
    return this.view()
  }

  async _sendWorld (mult) {
    const rcon = await this.getRcon()
    if (mult === 0) { await rcon.command('tick freeze'); return }
    const q = await rcon.command('tick query')
    if (/frozen/i.test(q)) await rcon.command('tick unfreeze')
    const rate = Math.max(MIN_RATE, Math.round(BASE_TPS * mult * 100) / 100)
    const out = await rcon.command(`tick rate ${rate}`)
    if (!/rate|set/i.test(out)) throw new Error(`server did not accept the tick rate: ${out.trim() || 'no reply'}`)
  }

  // Measures the world rate actually reached: game time advanced per real second between two
  // samples (falls back to the server's tick-time estimate on the first sample), and throttles if
  // the server cannot sustain the applied rate for three samples in a row.
  async sample () {
    const rcon = await this.getRcon()
    const m = parseTickQuery(await rcon.command('tick query'))
    const gt = Number(/(\d+)/.exec(await rcon.command('time query gametime'))?.[1])
    m.t = Date.now(); m.gameTime = Number.isFinite(gt) ? gt : null
    const prev = this.state.measured
    m.achieved = prev?.gameTime != null && m.gameTime != null && prev.targetRate === m.targetRate && m.t - prev.t >= 500
      ? Math.round((m.gameTime - prev.gameTime) / ((m.t - prev.t) / 1000) / BASE_TPS * 100) / 100
      : achievedMultiplier(m)
    m.basis = m.achieved != null && prev?.gameTime != null && prev.targetRate === m.targetRate ? 'game time advanced between samples' : "server's average tick time"
    this.state.measured = m
    // Drift: the server's own rate no longer matches what ZMF applied. Vanilla does not keep
    // /tick rate across a restart, so a server back at the default 20 ticks/s (not frozen) after a
    // crash or restart gets the applied rate again. Any other value was set by someone in the
    // console: ZMF adopts it and reports it instead of fighting the administrator.
    const appliedWorld = this.state.applied.world
    const serverMult = m.frozen ? 0 : (m.targetRate != null ? m.targetRate / BASE_TPS : null)
    if (serverMult != null && Math.abs(serverMult - appliedWorld) > 1e-6) {
      if (serverMult === 1 && !m.frozen) {
        this.state.drift = { t: m.t, server: serverMult, applied: appliedWorld, action: 're-applied', note: 'The server was back at normal speed (restarted?); the applied rate was sent again.' }
        this.state.applied.world = 1
        await this.apply('server restarted')
      } else {
        this.state.drift = { t: m.t, server: serverMult, applied: appliedWorld, action: 'adopted', note: `The server's rate was changed outside ZMF (${serverMult}×); ZMF now shows that rate.` }
        this.state.applied.world = serverMult
        this.emit('change', this.view())
      }
      return { ...m, raw: undefined, requested: this.state.requested.world, applied: this.state.applied.world, throttledTo: this.state.throttledTo, drift: this.state.drift }
    }
    const achieved = m.achieved
    const target = this.state.applied.world
    if (this.state.autoThrottle && target > 1 && achieved != null && achieved < target * 0.85) {
      if (++this._slow >= 3) {
        const to = MULTIPLIERS.filter(x => x >= 1 && x <= achieved * 0.95).pop() || 1
        this.state.throttledTo = to; this._slow = 0
        await this.apply('auto-throttle')
      }
    } else {
      this._slow = 0
      // Recovery: after five comfortable samples, step a throttled rate back up toward the request.
      if (this.state.throttledTo != null && achieved != null && achieved >= target * 0.95 && ++this._ok >= 5) {
        this._ok = 0
        const next = MULTIPLIERS.find(x => x > this.state.throttledTo)
        this.state.throttledTo = next == null || next >= this.state.requested.world ? null : next
        await this.apply('recovered')
      }
    }
    this.emit('sample', { measured: m, achieved })
    return { ...m, raw: undefined, requested: this.state.requested.world, applied: this.state.applied.world, throttledTo: this.state.throttledTo }
  }

  // Called by the engine when the set of online human players changes.
  async onHumans () {
    const eff = effectiveRequest({ requested: this.state.requested, mode: this.state.mode, humansOnline: this.humansOnline(), humanCap: this.state.humanCap })
    const want = this.state.throttledTo != null ? Math.min(eff.values.world, this.state.throttledTo) : eff.values.world
    if (want !== this.state.applied.world) return this.apply('human players ' + (this.humansOnline().length ? 'joined' : 'left'))
    return null
  }

  async restoreNormal () {
    this.state.requested = { world: 1, construction: 1, ai: 1, citizens: 1 }
    this.state.throttledTo = null
    const rcon = await this.getRcon()
    await rcon.command('tick unfreeze').catch(() => {})
    return this.apply('restore')
  }
}

// Ticks per second the server is actually managing: limited both by the target rate and by the
// time each tick takes. Returned as a multiple of 20 TPS.
export function achievedMultiplier (m) {
  if (m.frozen) return 0
  if (m.targetRate == null) return null
  const possible = m.msPerTick ? 1000 / Math.max(m.msPerTick, 1e-3) : Infinity
  return Math.round(Math.min(m.targetRate, possible) / BASE_TPS * 100) / 100
}

// Build pause between block placements, from the watch-pace setting and construction multiplier.
export const PACE_MS = { normal: 0, steady: 600, slow: 1500 }
export function buildPauseMs (buildPace, constructionMultiplier = 1) {
  if (constructionMultiplier <= 0) return null // 0× = construction paused
  const base = PACE_MS[buildPace] ?? 0
  if (!base) return 0
  return Math.round(base / constructionMultiplier)
}
