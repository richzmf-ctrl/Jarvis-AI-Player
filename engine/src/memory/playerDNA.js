// ZMF PlayerDNA: each AI player's private, persistent memory.
//
// Knowledge rules (enforced here, tested in test/playerDNA.test.js):
//  * A memory is created only from (a) the agent's own client observations, (b) chat the agent's own
//    client actually received, or (c) information explicitly shared with it (gift, trade, told).
//  * Every place and fact carries its source. Nothing is copied between agents' memories, and the
//    administrator's world map never feeds agent memory.
//  * Another player's hidden base or inventory can only become known if this agent saw it or was told.
import { JsonStore } from '../util/store.js'
import { clamp } from '../util/ids.js'

const LIMITS = { conversations: 400, events: 600, places: 200, resources: 300, summaries: 60 }
const STOP = new Set('the a an and or to of in on at is are was were i you we he she they it me my your our for with this that be have has do did not no yes so but if then there here just'.split(' '))

export function tokenize (text) {
  return String(text || '').toLowerCase().split(/[^a-z0-9_]+/).filter(w => w.length > 1 && !STOP.has(w))
}

const POSITIVE = /\b(thanks|thank you|friend|ally|help|helped|gift|great|nice|love|trust|deal|agree|yes|sure|welcome|team)\b/i
const NEGATIVE = /\b(hate|kill you|die|liar|traitor|betray|stupid|enemy|war|attack|steal|stole|scam|never|go away)\b/i

export function emptyDNA (playerId, name) {
  return {
    v: 1,
    playerId,
    name,
    created: Date.now(),
    conversations: [], // {t, from, to, text, channel}
    relationships: {}, // name -> {affinity -1..1, trust 0..1, interactions, lastSeen, status: 'neutral'|'friend'|'ally'|'enemy'|'at-war', notes[]}
    alliances: [], // {with, since, terms, active, endedAt, endedBy, reason}
    betrayals: [], // {t, by, against, what}
    battles: [], // {t, opponent, outcome, position, dimension}
    deaths: [], // {t, cause, killer, position, dimension}
    places: [], // {name, x, y, z, dimension, source: 'seen'|'self-built'|'told:<name>', t, owner}
    resources: [], // {block, x, y, z, dimension, t}
    objectives: { longTerm: null, current: null, completed: [], failed: [] },
    promises: [], // {t, to|from, text, kept: null|true|false}
    trades: [], // {t, with, gave, got, status}
    seasons: [], // {seasonId, joined, left, summary}
    summaries: [], // compressed conversation/event summaries {t, text}
    explored: [], // chunk keys this agent has itself visited
    stats: { blocksMined: 0, itemsCrafted: 0, mobsKilled: 0, playersKilled: 0 }
  }
}

export class PlayerDNA {
  constructor (store, playerId, name) {
    if (!(store instanceof JsonStore)) throw new Error('PlayerDNA needs a JsonStore')
    this.store = store
    this.doc = 'dna-' + playerId
    this.data = store.read(this.doc, () => emptyDNA(playerId, name))
    if (name) this.data.name = name
    this._explored = new Set(this.data.explored)
  }

  save () { this.store.writeSoon(this.doc, () => this.data) }
  flush () { this.store.write(this.doc, this.data) }

  _push (list, entry, limit) {
    const arr = this.data[list]
    arr.push(entry)
    if (arr.length > limit) arr.splice(0, arr.length - limit)
    this.save()
    return entry
  }

  rel (name) {
    return (this.data.relationships[name] ||= { affinity: 0, trust: 0.3, interactions: 0, lastSeen: null, status: 'neutral', notes: [] })
  }

  adjust (name, { affinity = 0, trust = 0, note } = {}) {
    if (!name || name === this.data.name) return
    const r = this.rel(name)
    r.affinity = clamp(r.affinity + affinity, -1, 1)
    r.trust = clamp(r.trust + trust, 0, 1)
    r.interactions++
    r.lastSeen = Date.now()
    if (note) { r.notes.push(note); if (r.notes.length > 12) r.notes.shift() }
    if (r.status === 'neutral' && r.affinity > 0.5) r.status = 'friend'
    if (r.status !== 'at-war' && r.affinity < -0.5) r.status = 'enemy'
    this.save()
  }

  // Chat this agent's client actually received (or sent).
  heard ({ from, text, channel = 'public', to = null }) {
    this._push('conversations', { t: Date.now(), from, to, text: String(text).slice(0, 256), channel }, LIMITS.conversations)
    if (from && from !== this.data.name) {
      let affinity = 0.02
      if (POSITIVE.test(text)) affinity += 0.08
      if (NEGATIVE.test(text)) affinity -= 0.15
      this.adjust(from, { affinity })
      // Coordinates someone tells us become "told" knowledge, attributed to the teller.
      const m = String(text).match(/(-?\d{1,7})[ ,]+(-?\d{1,3})[ ,]+(-?\d{1,7})/)
      if (m) {
        const label = (String(text).match(/\b(base|home|farm|village|portal|stronghold|meeting|mine|chest|house)\b/i) || [])[1] || 'mentioned place'
        this.rememberPlace(`${label} (${from})`, { x: +m[1], y: +m[2], z: +m[3] }, { source: 'told:' + from, owner: /\b(my|our)\b/i.test(text) ? from : null })
      }
    }
  }

  said (text, to = null) { this._push('conversations', { t: Date.now(), from: this.data.name, to, text: String(text).slice(0, 256), channel: to ? 'whisper' : 'public' }, LIMITS.conversations) }

  rememberPlace (name, pos, { source = 'seen', dimension = 'overworld', owner = null } = {}) {
    if (!['seen', 'self-built'].includes(source) && !String(source).startsWith('told:') && source !== 'shared-map') throw new Error('places need a legitimate source')
    const existing = this.data.places.find(p => p.name.toLowerCase() === String(name).toLowerCase())
    const entry = { name: String(name).slice(0, 48), x: Math.round(pos.x), y: Math.round(pos.y), z: Math.round(pos.z), dimension, source, owner, t: Date.now() }
    if (existing) Object.assign(existing, entry)
    else this._push('places', entry, LIMITS.places)
    this.save()
    return entry
  }

  findPlace (name) {
    const n = String(name).toLowerCase()
    return this.data.places.find(p => p.name.toLowerCase() === n) || this.data.places.find(p => p.name.toLowerCase().includes(n)) || null
  }

  noteResource (block, pos, dimension = 'overworld') {
    if (this.data.resources.some(r => r.block === block && Math.abs(r.x - pos.x) < 4 && Math.abs(r.z - pos.z) < 4)) return
    this._push('resources', { block, x: Math.round(pos.x), y: Math.round(pos.y), z: Math.round(pos.z), dimension, t: Date.now() }, LIMITS.resources)
  }

  noteExplored (pos) {
    const key = `${Math.floor(pos.x / 16)},${Math.floor(pos.z / 16)}`
    if (this._explored.has(key)) return
    this._explored.add(key)
    this.data.explored.push(key)
    if (this.data.explored.length > 5000) { const drop = this.data.explored.splice(0, 1000); drop.forEach(k => this._explored.delete(k)) }
    this.save()
  }

  exploredChunks () { return this._explored }

  recordDeath (d) { this._push('deaths', { t: Date.now(), ...d }, LIMITS.events); if (d.killer) this.adjust(d.killer, { affinity: -0.4, trust: -0.2, note: 'killed me' }) }
  recordBattle (b) { this._push('battles', { t: Date.now(), ...b }, LIMITS.events) }
  recordTrade (t) { this._push('trades', { t: Date.now(), ...t }, LIMITS.events); if (t.with && t.status === 'completed') this.adjust(t.with, { affinity: 0.15, trust: 0.15, note: 'traded' }) }
  recordPromise (p) { return this._push('promises', { t: Date.now(), kept: null, ...p }, LIMITS.events) }

  startAlliance (withName, terms) {
    const a = this.data.alliances.find(x => x.with === withName && x.active)
    if (a) return a
    this.rel(withName).status = 'ally'
    this.adjust(withName, { affinity: 0.2, trust: 0.2, note: 'alliance' })
    return this._push('alliances', { with: withName, since: Date.now(), terms: terms || '', active: true }, LIMITS.events)
  }

  endAlliance (withName, { by, reason } = {}) {
    const a = this.data.alliances.find(x => x.with === withName && x.active)
    if (!a) return null
    a.active = false; a.endedAt = Date.now(); a.endedBy = by; a.reason = reason || ''
    this.rel(withName).status = 'neutral'
    if (by && by !== this.data.name) {
      this._push('betrayals', { t: Date.now(), by, against: this.data.name, what: reason || 'ended our alliance' }, LIMITS.events)
      this.adjust(withName, { affinity: -0.5, trust: -0.6, note: 'betrayed me' })
    }
    this.save()
    return a
  }

  declareWar (withName, by) {
    this.rel(withName).status = 'at-war'
    this.adjust(withName, { affinity: -0.4, note: by === this.data.name ? 'I declared war' : 'declared war on me' })
  }

  setObjective (kind, text) {
    const o = this.data.objectives
    if (kind === 'longTerm') o.longTerm = { text, t: Date.now() }
    else {
      if (o.current && o.current.text !== text) o.completed.length < 200 && (o.current.status = 'replaced')
      o.current = { text, t: Date.now(), status: 'active' }
    }
    this.save()
  }

  completeObjective (ok, note) {
    const o = this.data.objectives
    if (!o.current) return
    const done = { ...o.current, ended: Date.now(), note }
    ;(ok ? o.completed : o.failed).push(done)
    if (o.completed.length > 200) o.completed.shift()
    if (o.failed.length > 200) o.failed.shift()
    o.current = null
    this.save()
  }

  // Context compression: fold old conversations into a summary line (deterministic; the agent may
  // replace it with a model-written summary via addSummary).
  compress (keep = 40) {
    const conv = this.data.conversations
    if (conv.length <= keep * 2) return null
    const old = conv.splice(0, conv.length - keep)
    const speakers = {}
    for (const c of old) speakers[c.from] = (speakers[c.from] || 0) + 1
    const topics = {}
    for (const c of old) for (const w of tokenize(c.text)) topics[w] = (topics[w] || 0) + 1
    const top = Object.entries(topics).sort((a, b) => b[1] - a[1]).slice(0, 8).map(x => x[0])
    const text = `Between ${new Date(old[0].t).toISOString().slice(0, 16)} and ${new Date(old[old.length - 1].t).toISOString().slice(0, 16)}: ${old.length} messages, mostly from ${Object.entries(speakers).sort((a, b) => b[1] - a[1]).slice(0, 4).map(x => x[0]).join(', ')}; topics: ${top.join(', ')}.`
    return this.addSummary(text)
  }

  addSummary (text) { return this._push('summaries', { t: Date.now(), text: String(text).slice(0, 600) }, LIMITS.summaries) }

  // Local retrieval: rank memories by keyword overlap with the query and by recency.
  retrieve (query, k = 8) {
    const q = new Set(tokenize(query))
    const now = Date.now()
    const items = []
    const add = (text, t, kind) => {
      const toks = tokenize(text)
      let overlap = 0
      for (const w of toks) if (q.has(w)) overlap++
      const recency = Math.exp(-(now - t) / (1000 * 60 * 60 * 6))
      const score = overlap * 2 + recency + (kind === 'summary' ? 0.3 : 0)
      if (overlap > 0 || recency > 0.5) items.push({ score, kind, text })
    }
    for (const c of this.data.conversations.slice(-150)) add(`${c.from}: ${c.text}`, c.t, 'chat')
    for (const p of this.data.places) add(`place ${p.name} at ${p.x} ${p.y} ${p.z} (${p.source})`, p.t, 'place')
    for (const d of this.data.deaths) add(`died: ${d.cause || ''} ${d.killer ? 'killed by ' + d.killer : ''}`, d.t, 'death')
    for (const b of this.data.betrayals) add(`betrayal by ${b.by}: ${b.what}`, b.t, 'betrayal')
    for (const s of this.data.summaries) add(s.text, s.t, 'summary')
    for (const p of this.data.promises.filter(x => x.kept === null)) add(`promise ${p.to ? 'to ' + p.to : 'from ' + p.from}: ${p.text}`, p.t, 'promise')
    return items.sort((a, b) => b.score - a.score).slice(0, k).map(x => `[${x.kind}] ${x.text}`)
  }

  relationshipSummary (limit = 8) {
    return Object.entries(this.data.relationships)
      .sort((a, b) => b[1].interactions - a[1].interactions)
      .slice(0, limit)
      .map(([n, r]) => `${n}: ${r.status}, affinity ${r.affinity.toFixed(2)}, trust ${r.trust.toFixed(2)}${r.notes.length ? ' (' + r.notes.slice(-2).join('; ') + ')' : ''}`)
  }

  // What the UI's Player Relationships screen shows.
  publicView () {
    const d = this.data
    return {
      playerId: d.playerId,
      name: d.name,
      relationships: d.relationships,
      alliances: d.alliances,
      betrayals: d.betrayals,
      battles: d.battles.slice(-50),
      deaths: d.deaths.slice(-50),
      objectives: d.objectives,
      promises: d.promises.slice(-30),
      trades: d.trades.slice(-30),
      places: d.places,
      resources: d.resources.slice(-50),
      summaries: d.summaries.slice(-10),
      conversations: d.conversations.slice(-60),
      stats: d.stats,
      seasons: d.seasons,
      explored: d.explored.length
    }
  }
}
