// ONE BLOCK EARTH — SEASON 1: preset definition and the server-authoritative world state.
//
// Phase and age come from the ZMF datapack running on the server: its broadcast messages
// ("[One Block] Phase N of M: …", "[Chronos Ages] Civilization has entered: …") and the reply to
// /trigger zmf.status. The engine never advances them itself.
import { readJSON, loadPhases, loadAges } from '../content/index.js'

export const PRESET_ID = 'oneblock-earth-s1'

export const ROLES = {
  Asher: { profession: 'architect', role: 'Construction lead and architect: plans and builds shelters, landmarks and the Earth regions.' },
  Kai: { profession: 'inventor', role: 'Redstone engineer and inventor: farms, machines, transport.' },
  Rowan: { profession: 'farmer', role: 'Farmer and environmentalist: food, animals, trees, renewable farms.' },
  Theo: { profession: 'miner', role: 'Miner and explorer: stone, ores, the Nether and the End phases.' },
  Jasper: { profession: 'economist', role: 'Economist, historian and tailor: the ledger, coins, trade, clothing and the Chronicle.' }
}

export function presetDefinition () {
  const pop = readJSON('population/oneblock-earth.json')
  return {
    name: 'ONE BLOCK EARTH — SEASON 1',
    preset: PRESET_ID,
    founders: pop.founders,
    humans: [pop.human],
    roles: ROLES,
    population: pop,
    rules: {
      pvp: false,
      survival: 'strict',
      oneBlock: { datapack: 'zmf_one_block_earth', source: loadPhases().source },
      note: 'Players start on one regenerating block in a void world. Everything is gathered and built in survival on the real server; no starter kits, no creative mode.'
    }
  }
}

const PHASE_RE = /\[One Block\] Phase (\d+) of (\d+): ([^.]+)\./
const AGE_RE = /\[Chronos Ages\] Civilization has entered: (.+)$/
const STATUS_RE = /\[One Block\] blocks broken (\d+), phase (\d+) \(0-based\), age index (\d+) on track (\d+)/
const RESCUE_RE = /\[One Block\] You fell into the void and were returned/

export class OneBlockState {
  constructor ({ now = () => Date.now() } = {}) {
    this.now = now
    this.phases = loadPhases().phases
    const ages = loadAges()
    this.tracks = ages.tracks
    this.agesById = ages.ages
    this.state = { breaks: null, phaseIndex: null, phaseId: null, phaseName: null, age: null, ageName: null, trackIndex: null, trackId: null, updatedAt: null, source: null }
  }

  // Returns a chronicle-worthy event when the message changes the world state, else null.
  onServerMessage (text) {
    let m
    if ((m = PHASE_RE.exec(text))) {
      const i = Number(m[1]) - 1
      this._set({ phaseIndex: i, phaseId: this.phases[i]?.id || null, phaseName: m[3].trim() }, 'server message')
      return { type: 'phase', text: `One Block phase ${m[1]} of ${m[2]}: ${m[3].trim()}`, data: { phaseIndex: i } }
    }
    if ((m = AGE_RE.exec(text))) {
      const name = m[1].trim()
      const age = [...this.agesById.values()].find(a => a.name === name)
      this._set({ ageName: name, age: age?.id || null }, 'server message')
      return { type: 'age', text: `Civilization has entered: ${name}`, age: age?.id || null, data: { name } }
    }
    if ((m = STATUS_RE.exec(text))) {
      const ti = Number(m[4]); const ai = Number(m[3])
      const track = this.tracks[ti]
      const ageId = track?.ages?.[ai]
      this._set({ breaks: Number(m[1]), phaseIndex: Number(m[2]), phaseId: this.phases[Number(m[2])]?.id || null, phaseName: this.phases[Number(m[2])]?.name || null, trackIndex: ti, trackId: track?.id || null, age: ageId || null, ageName: this.agesById.get(ageId)?.name || null }, 'status reply')
      return null
    }
    if (RESCUE_RE.test(text)) return { type: 'voidRescue', text: 'A player fell into the void and was rescued by the server.' }
    return null
  }

  _set (patch, source) { Object.assign(this.state, patch, { updatedAt: this.now(), source }) }

  // Context line for the AI players' planner.
  context (playerName) {
    const s = this.state
    const ph = s.phaseIndex != null ? this.phases[s.phaseIndex] : null
    const next = s.phaseIndex != null ? this.phases[s.phaseIndex + 1] : null
    const role = ROLES[playerName]
    return [
      'Season: ONE BLOCK EARTH. You and your team stand on a single regenerating block in a void world. Mine it carefully from the side, never dig the block you stand on without a plan, and never jump into the void. Everything must be gathered and built in survival.',
      role && `Your role: ${role.role}`,
      ph ? `Current One Block phase: ${ph.name} (blocks broken: ${s.breaks ?? 'unknown'}).` : 'Current One Block phase: unknown until the server reports it.',
      next && `Next phase: ${next.name} at ${next.at} breaks${next.requires?.length ? `; it also needs: ${next.requires.map(r => r.why.replace(/\.$/, '')).join('; ')}` : ''}.`,
      s.ageName && `Civilization age: ${s.ageName}.`
    ].filter(Boolean).join(' ')
  }

  toJSON () { return this.state }
  load (s) { if (s) Object.assign(this.state, s) }
}
