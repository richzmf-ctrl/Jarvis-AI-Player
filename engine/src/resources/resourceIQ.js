// ResourceIQ: the team's resource ledger, reservations, shortages, forecasts and the missing-resource
// procedure.
//
// The ledger is built only from what the server sent: each AI player's inventory (as mineflayer
// holds it from the server's window packets) and the contents of containers an AI player actually
// opened. Differences between consecutive observations become transactions. Nothing here adds,
// duplicates or edits items; when something is missing, the procedure finds a legitimate way to get
// it (take, craft, gather, farm, trade) or reports why it cannot.
import { zmfData } from '../oneblock/items.js'

const bare = s => String(s).replace(/^minecraft:/, '')

// Ledger key: vanilla items by id; ZMF items (coins, garments) by what they are.
export function itemKey (item) {
  const d = zmfData(item)
  if (d?.coin) return `zmf:coin/${d.currency}/${d.unit}`
  if (d?.garment) return `zmf:garment/${d.garment}`
  return item.name
}

export function countItems (items) {
  const out = {}
  for (const it of items || []) { const k = itemKey(it); out[k] = (out[k] || 0) + it.count }
  return out
}

export class ResourceIQ {
  constructor ({ harvest = null, now = () => Date.now(), historyLimit = 5000 } = {}) {
    this.harvest = harvest
    this.now = now
    this.holders = new Map() // holder id → { kind: 'player'|'container', name, pos, counts, t, observedBy }
    this.transactions = []
    this.historyLimit = historyLimit
    this.reservations = new Map()
    this.seq = 0
  }

  // ---- observations (server data only) ----
  observePlayer (name, items, { t = this.now() } = {}) { return this._observe(`player:${name}`, { kind: 'player', name }, countItems(items), t) }
  observeContainer (pos, items, { observedBy, t = this.now(), label } = {}) {
    const id = `container:${pos.x},${pos.y},${pos.z}`
    return this._observe(id, { kind: 'container', name: label || 'chest', pos: { x: pos.x, y: pos.y, z: pos.z }, observedBy }, countItems(items), t)
  }

  forget (holderId) { this.holders.delete(holderId) }

  _observe (id, meta, counts, t) {
    const prev = this.holders.get(id)
    if (prev) {
      const keys = new Set([...Object.keys(prev.counts), ...Object.keys(counts)])
      for (const k of keys) {
        const d = (counts[k] || 0) - (prev.counts[k] || 0)
        if (d) this.transactions.push({ t, holder: id, item: k, delta: d })
      }
      if (this.transactions.length > this.historyLimit) this.transactions.splice(0, this.transactions.length - this.historyLimit)
    }
    this.holders.set(id, { ...meta, id, counts, t })
    this._settleReservations()
    return this.holders.get(id)
  }

  // ---- ledger ----
  totals ({ kinds = ['player', 'container'] } = {}) {
    const out = {}
    for (const h of this.holders.values()) if (kinds.includes(h.kind)) for (const [k, n] of Object.entries(h.counts)) out[k] = (out[k] || 0) + n
    return out
  }

  holdersOf (item) {
    item = bare(item)
    return [...this.holders.values()].filter(h => h.counts[item] > 0).map(h => ({ id: h.id, kind: h.kind, name: h.name, pos: h.pos || null, count: h.counts[item], observedAt: h.t }))
  }

  reserved (item) { let n = 0; for (const r of this.reservations.values()) if (r.item === item && r.status === 'held') n += r.count; return n }
  available (item) { item = bare(item); return Math.max(0, (this.totals()[item] || 0) - this.reserved(item)) }

  // ---- reservations ----
  reserve ({ item, count, by, purpose }) {
    item = bare(item)
    if (!(count > 0)) throw new Error('count must be positive')
    const free = this.available(item)
    if (free < count) return { ok: false, item, wanted: count, available: free }
    const id = `res_${++this.seq}`
    const r = { id, item, count, by, purpose: purpose || '', status: 'held', t: this.now(), baseline: this.totals()[item] || 0 }
    this.reservations.set(id, r)
    return { ok: true, reservation: r }
  }

  release (id) { const r = this.reservations.get(id); if (r && r.status === 'held') r.status = 'released'; return r || null }

  // A reservation is consumed when the server shows the team's stock of that item fell by the
  // reserved amount (the items were used). It is never marked consumed by assumption.
  _settleReservations () {
    const totals = this.totals()
    for (const r of this.reservations.values()) {
      if (r.status !== 'held' || !r.awaitingUse) continue
      if ((totals[r.item] || 0) <= r.baseline - r.count) { r.status = 'consumed'; r.consumedAt = this.now() }
    }
  }

  markInUse (id) { const r = this.reservations.get(id); if (r) { r.awaitingUse = true; r.baseline = this.totals()[r.item] || 0 } return r }
  listReservations (status) { return [...this.reservations.values()].filter(r => !status || r.status === status) }

  // ---- shortages and forecasts ----
  shortages (materials) {
    const out = []
    for (const [item, need] of Object.entries(materials)) {
      const k = bare(item)
      const have = this.available(k)
      if (have < need) out.push({ item: k, need, available: have, missing: need - have })
    }
    return out
  }

  // Net rate per hour over the window, from observed transactions.
  rates ({ windowMs = 3600000 } = {}) {
    const since = this.now() - windowMs
    const out = {}
    for (const tx of this.transactions) if (tx.t >= since) out[tx.item] = (out[tx.item] || 0) + tx.delta
    for (const k of Object.keys(out)) out[k] = out[k] * (3600000 / windowMs)
    return out
  }

  forecast (materials = {}, { windowMs = 3600000 } = {}) {
    const rates = this.rates({ windowMs })
    const totals = this.totals()
    const items = new Set([...Object.keys(materials).map(bare), ...Object.keys(rates)])
    return [...items].map(item => {
      const stock = totals[item] || 0
      const rate = rates[item] || 0
      const need = materials[item] || materials['minecraft:' + item] || 0
      const hoursToEmpty = rate < 0 ? stock / -rate : null
      const hoursToNeed = need > stock ? (rate > 0 ? (need - stock) / rate : null) : 0
      return { item, stock, reserved: this.reserved(item), perHour: Math.round(rate * 10) / 10, need, hoursToEmpty, hoursToNeed, basis: 'observed inventory changes' }
    })
  }

  // ---- the missing-resource procedure ----
  // 1 own inventory → 2 team inventories and known containers → 3 reservations that could be released
  // → 4 craft from what the team holds → 5 gather from the One Block or a farm → 6 ask (job board or
  // trade) → 7 report blocked with the reason. Each step reports what it found; the first step that can
  // cover the need is the resolution. The procedure plans; agents carry it out through normal actions.
  resolveMissing ({ item, count = 1, requester, currentPhase = null, farms = [] }) {
    item = bare(item)
    const steps = []
    let need = count
    const mine = this.holders.get(`player:${requester}`)?.counts[item] || 0
    steps.push({ step: 1, check: 'own inventory', found: mine })
    need -= Math.min(need, mine)
    if (need <= 0) return { item, count, resolved: true, by: 'own inventory', steps }

    const others = this.holdersOf(item).filter(h => h.id !== `player:${requester}`)
    const freeOthers = Math.max(0, others.reduce((n, h) => n + h.count, 0) - this.reserved(item))
    steps.push({ step: 2, check: 'team inventories and containers', found: freeOthers, holders: others.map(h => ({ name: h.name, kind: h.kind, pos: h.pos, count: h.count })) })
    if (freeOthers >= need) return { item, count, resolved: true, by: 'take or ask a teammate', from: others, steps }
    need -= freeOthers

    const held = this.listReservations('held').filter(r => r.item === item && r.by !== requester)
    steps.push({ step: 3, check: 'reservations by others', reservedElsewhere: held.reduce((n, r) => n + r.count, 0), reservations: held.map(r => ({ id: r.id, by: r.by, count: r.count, purpose: r.purpose })) })

    const craft = this._craftOption(item, need)
    steps.push({ step: 4, check: 'craft from team stock', option: craft })
    if (craft?.possible) return { item, count, resolved: true, by: 'craft', craft, steps }

    const gather = this._gatherOptions(item, currentPhase, farms)
    steps.push({ step: 5, check: 'gather from the One Block, farms or mobs', options: gather })
    if (gather.length) return { item, count, resolved: true, by: 'gather', gather, steps }

    steps.push({ step: 6, check: 'request', action: 'post a job on the job board or offer a trade', item, count: need })
    const why = this._whyBlocked(item)
    steps.push({ step: 7, check: 'blocked', reason: why })
    return { item, count, resolved: false, by: 'request', blocked: why, steps }
  }

  _craftOption (item, count) {
    const h = this.harvest
    if (!h) return null
    const recipes = h.recipesFor.get(item) || []
    const totals = this.totals()
    for (const r of recipes) {
      const times = Math.ceil(count / (r.count || 1))
      const inputs = r.in.map(i => {
        const pick = i.any.slice().sort((a, b) => (totals[b] || 0) - (totals[a] || 0))[0]
        return { item: pick, need: i.n * times, have: Math.max(0, (totals[pick] || 0) - this.reserved(pick)) }
      })
      const station = r.station === 'crafting' ? ((r.grid || 3) > 2 ? 'crafting_table' : null) : r.station
      const possible = inputs.every(x => x.have >= x.need)
      if (possible) return { possible, recipe: r.id, station, times, inputs }
    }
    return recipes.length ? { possible: false, recipes: recipes.slice(0, 3).map(r => r.id) } : null
  }

  _gatherOptions (item, currentPhase, farms) {
    const h = this.harvest
    if (!h) return []
    const out = []
    const phaseIdx = currentPhase == null ? null : h.phases.phases.findIndex(p => p.id === currentPhase)
    if (phaseIdx != null && phaseIdx >= 0) {
      const ph = h.phases.phases[phaseIdx]
      for (const b of Object.keys(ph.blocks)) for (const d of h.data.blockDrops[bare(b)] || []) if (d.item === item) out.push({ source: 'one block', block: bare(b), weight: ph.blocks[b], cond: d.cond, tools: h.harvestTools[bare(b)] || null })
      for (const [c] of ph.chest || []) if (bare(c) === item) out.push({ source: 'one block chest', phase: ph.id })
      for (const m of Object.keys(ph.mobs || {})) for (const d of h.data.entityDrops[bare(m)] || []) if (d.item === item) out.push({ source: 'mob', mob: bare(m) })
    }
    for (const f of farms) if (f.operational && (f.outputs || []).includes(item)) out.push({ source: 'farm', farm: f.id, at: f.origin })
    return out
  }

  _whyBlocked (item) {
    const h = this.harvest
    if (!h) return 'no resource graph loaded'
    const e = h.classifyOne(item)
    if (e.status === 'unreachable') return `${item} cannot be obtained in this One Block preset (no source in any phase).`
    if (e.status === 'creative-only') return `${item} is creative-only.`
    const byPhase = h.byPhase().find(p => p.added.includes(item))
    return `${item} needs: ${JSON.stringify(e.via)}${byPhase ? `; first obtainable in phase ${byPhase.phase}` : ''}`
  }

  // ---- task assignment ----
  // Greedy: each open job goes to the free player with the best profession match, then nearest.
  assign (jobs, players) {
    const free = new Map(players.filter(p => !p.busy).map(p => [p.name, p]))
    const out = []
    for (const j of jobs.filter(x => x.status === 'open').sort((a, b) => (b.priority || 0) - (a.priority || 0))) {
      let best = null; let bestScore = -Infinity
      for (const p of free.values()) {
        const skill = (p.professions || {})[j.profession] || 0
        const dist = j.location && p.position ? Math.hypot(j.location.x - p.position.x, j.location.z - p.position.z) : 0
        const score = skill * 10 - dist / 50
        if (score > bestScore) { bestScore = score; best = p }
      }
      if (best) { out.push({ job: j.id, player: best.name, score: Math.round(bestScore * 10) / 10 }); free.delete(best.name) }
    }
    return out
  }

  toJSON () { return { holders: [...this.holders.values()], transactions: this.transactions.slice(-1000), reservations: [...this.reservations.values()], seq: this.seq } }
  load (s) {
    if (!s) return
    this.holders = new Map((s.holders || []).map(h => [h.id, h]))
    this.transactions = s.transactions || []
    this.reservations = new Map((s.reservations || []).map(r => [r.id, r]))
    this.seq = s.seq || 0
  }
}
