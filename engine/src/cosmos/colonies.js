// Cosmos atlas and colonies.
//
// A colony moves up a stage only with evidence from the server: a landing score the datapack
// recorded, a habitat whose blocks an AI player in that dimension can see, residents that actually
// landed. Announcing a mission in chat changes nothing. Planned bodies and colonies stay "planned"
// on every map until evidence exists.
import { readJSON } from '../content/index.js'

export const COLONY_STAGES = [
  { id: 'planned', name: 'Planned', needs: 'A colony site chosen in the app.' },
  { id: 'landed', name: 'Landed', needs: 'A landing recorded by the server (zmf.landings score) for a founder.' },
  { id: 'habitat', name: 'Habitat', needs: 'A sealed habitat (air vent under a roof, walls) seen in the colony dimension by an AI player.' },
  { id: 'settlement', name: 'Settlement', needs: 'A verified habitat and at least three founders with recorded landings.' }
]
const rank = id => COLONY_STAGES.findIndex(s => s.id === id)

export function atlas () {
  const a = readJSON('cosmos/solar-system.json')
  return { ...a, moon: readJSON('cosmos/moon.json') }
}

// Habitat check from what an AI player sees, matching the ZMF gameplay rule (moon.json
// habitatRule): in the colony dimension, a copper grate (air vent) at the origin, a full 3x3 roof
// 2 to 4 blocks above it, and at least four supports around the vent at body height. This is a
// game rule for shelter, not an airtightness simulation.
export function verifyHabitat (bot, origin, { dimension = /moon|lunar/ } = {}) {
  const Vec3 = bot.entity.position.constructor
  const at = (x, y, z) => bot.blockAt(new Vec3(x, y, z))
  const solid = b => !!b && b.boundingBox === 'block'
  const out = { ok: false, origin, dimension: bot.game?.dimension || null, vent: null, roofAt: null, roofCells: 0, supports: 0, checkedBy: bot.username, t: Date.now() }
  if (!dimension.test(String(out.dimension))) { out.reason = 'not in the colony dimension'; return out }
  out.vent = at(origin.x, origin.y, origin.z)?.name || null
  if (!/copper_grate$/.test(out.vent || '')) { out.reason = 'no air vent (copper grate) at the habitat origin'; return out }
  for (let dy = 2; dy <= 4; dy++) if (solid(at(origin.x, origin.y + dy, origin.z))) { out.roofAt = origin.y + dy; break }
  if (out.roofAt == null) { out.reason = 'no roof above the vent'; return out }
  for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) if (solid(at(origin.x + dx, out.roofAt, origin.z + dz))) out.roofCells++
  for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) if ((dx || dz) && solid(at(origin.x + dx, origin.y + 1, origin.z + dz))) out.supports++
  out.ok = out.roofCells === 9 && out.supports >= 4
  if (!out.ok) out.reason = out.roofCells < 9 ? `the roof covers ${out.roofCells} of 9 cells` : `only ${out.supports} supports around the vent`
  return out
}

export class Colonies {
  constructor ({ now = () => Date.now() } = {}) { this.list = []; this.seq = 0; this.now = now }

  found ({ body, name, site = null, by }) {
    const b = atlas().bodies.find(x => x.id === body)
    if (!b) throw new Error(`unknown body ${body}`)
    if (b.status !== 'accessible') throw new Error(`${b.name} has no playable region yet: it can only be planned in the atlas`)
    const c = { id: `col_${++this.seq}`, body, name: String(name || `${b.name} Colony`).slice(0, 40), site, by, stage: 'planned', evidence: [], landed: {}, habitat: null, t: this.now() }
    this.list.push(c); return c
  }

  get (id) { const c = this.list.find(x => x.id === id); if (!c) throw new Error('unknown colony'); return c }

  // landing: { player, score } read from the server scoreboard.
  recordLanding (id, { player, score, source }) {
    const c = this.get(id)
    if (!(Number(score) >= 1)) throw new Error(`no landing recorded by the server for ${player}`)
    c.landed[player] = Number(score)
    c.evidence.push({ t: this.now(), kind: 'landing', player, score: Number(score), source })
    return this._advance(c)
  }

  recordHabitat (id, check) {
    const c = this.get(id)
    c.evidence.push({ t: this.now(), kind: 'habitat', ...check })
    if (!check.ok) return { colony: c, advanced: false, reason: check.reason }
    c.habitat = { at: check.origin || c.site, checkedBy: check.checkedBy, t: check.t }
    return this._advance(c)
  }

  _advance (c) {
    const before = c.stage
    const landed = Object.keys(c.landed).length
    let st = 'planned'
    if (landed >= 1) st = 'landed'
    if (st === 'landed' && c.habitat) st = 'habitat'
    if (st === 'habitat' && landed >= 3) st = 'settlement'
    if (rank(st) > rank(c.stage)) c.stage = st
    return { colony: c, advanced: c.stage !== before, from: before, to: c.stage, next: COLONY_STAGES[rank(c.stage) + 1] || null }
  }

  // Map view: every body with its colony stage; nothing is shown beyond its evidence.
  map () {
    return atlas().bodies.map(b => {
      const cols = this.list.filter(c => c.body === b.id)
      const best = cols.reduce((m, c) => Math.max(m, rank(c.stage)), -1)
      return { id: b.id, name: b.name, type: b.type, parent: b.parent, status: b.status, colonyStage: best >= 0 ? COLONY_STAGES[best].id : null, colonies: cols.map(c => ({ id: c.id, name: c.name, stage: c.stage })) }
    })
  }

  toJSON () { return { list: this.list, seq: this.seq } }
  load (s) { if (s) { this.list = s.list || []; this.seq = s.seq || 0 } }
}
