// LifeDNA: households, family trees, life stages and Civilization Citizens.
//
// Kinds of people, always counted separately:
//  - founders: the AI players, each a real, separately authorised Minecraft account;
//  - humans: real people playing on the server;
//  - citizens: Civilization Citizens. They have NO account and never log in. Tier A citizens are
//    shown in the world as vanilla mannequin entities (invulnerable, default skins); Tier B are
//    persistent records only; Tier C is an aggregate head count kept when older Tier B records are
//    compressed. Nothing here claims more rendered people than the server has confirmed.
//
// Families are nonsexual and age-appropriate: adults form a household (a living arrangement, any
// adults), and a household that has a home with a free bed and a food reserve can welcome a child
// citizen from the settlement registry. "LifeDNA" traits are inherited gameplay traits (fiction,
// not genetics). Children and teens are never given dangerous work.

export const STAGES = [
  { id: 'infant', name: 'Infant', fromDay: 0, scale: 0.45 },
  { id: 'child', name: 'Child', fromDay: 1, scale: 0.6 },
  { id: 'teen', name: 'Teen', fromDay: 6, scale: 0.85 },
  { id: 'adult', name: 'Adult', fromDay: 10, scale: 1 },
  { id: 'elder', name: 'Elder', fromDay: 40, scale: 0.95 }
]
export const DANGEROUS_WORK = ['mine', 'combat', 'launch', 'lava', 'build_high', 'explore_far', 'nether']
const WORK_BY_STAGE = {
  infant: [],
  child: ['learn', 'play', 'tidy'],
  teen: ['learn', 'play', 'tidy', 'farm', 'craft', 'deliver', 'gather', 'trade'],
  adult: null, // any work
  elder: ['learn', 'tidy', 'farm', 'craft', 'deliver', 'trade', 'teach', 'records', 'build']
}
export const TRAITS = ['intelligence', 'pvpSkill', 'buildingSkill', 'survivalSkill', 'exploration', 'sociability', 'loyalty', 'riskTolerance', 'leadership', 'negotiation']
const NAMES = ['Ada', 'Bea', 'Cyrus', 'Dara', 'Eli', 'Fern', 'Gus', 'Hana', 'Ivo', 'June', 'Kit', 'Lena', 'Milo', 'Nia', 'Otto', 'Pia', 'Quin', 'Rhea', 'Sol', 'Tess', 'Uma', 'Vito', 'Wren', 'Xan', 'Yara', 'Zed']
const SKINS = ['wide/steve', 'slim/alex', 'wide/ari', 'slim/efe', 'wide/kai', 'slim/makena', 'wide/noor', 'slim/sunny', 'wide/zuri']
const PROFESSION_COLORS = { farmer: 0x6B8E23, architect: 0x8B5A2B, inventor: 0xB87333, miner: 0x555555, economist: 0x1E3A8A, laborer: 0x9C7A54, teacher: 0x7B3F99, student: 0xE0C040 }

export const allowedWork = (stage, kind) => {
  const list = WORK_BY_STAGE[stage]
  if (list === null) return true
  if (DANGEROUS_WORK.includes(kind) && stage !== 'adult') return false
  return list.includes(kind)
}
export const stageAt = (ageDays) => [...STAGES].reverse().find(s => ageDays >= s.fromDay)
const validName = n => typeof n === 'string' && /^[A-Za-z][A-Za-z '-]{0,15}$/.test(n)
const clamp = v => Math.max(1, Math.min(10, Math.round(v)))

// Small deterministic RNG so a saved world reproduces the same inheritance.
function rng (seed) { let s = seed >>> 0 || 1; return () => { s ^= s << 13; s ^= s >>> 17; s ^= s << 5; return ((s >>> 0) % 100000) / 100000 } }

export class LifeDNA {
  constructor ({ now = () => Date.now(), seed = 20261216 } = {}) {
    this.now = now
    this.people = new Map() // name -> person
    this.households = new Map()
    this.events = []
    this.tierC = { count: 0, byProfession: {} }
    this.options = { immortalFounders: true, naturalLifespanDays: 0, tierALimit: 8, tierBLimit: 400 } // lifespan 0 = no departures
    this.seq = 0; this.seed = seed
  }

  _event (type, text, data = {}) { const e = { t: this.now(), type, text, ...data }; this.events.push(e); if (this.events.length > 3000) this.events.shift(); return e }
  person (name) { const p = this.people.get(name); if (!p) throw new Error(`unknown person ${name}`); return p }

  addFounder (name, traits = {}, { day = 0 } = {}) {
    if (this.people.has(name)) return this.people.get(name)
    const p = { name, kind: 'founder', bornDay: day - STAGES[3].fromDay, dna: Object.fromEntries(TRAITS.map(t => [t, clamp(traits[t] ?? 5)])), householdId: null, guardians: [], profession: null, status: 'active', tier: null }
    this.people.set(name, p); return p
  }

  addHuman (name, { day = 0 } = {}) {
    if (this.people.has(name)) return this.people.get(name)
    const p = { name, kind: 'human', bornDay: day - STAGES[3].fromDay, dna: null, householdId: null, guardians: [], status: 'active', tier: null }
    this.people.set(name, p); return p
  }

  // A grown-up citizen still listed as a child of their guardians' household may move out.
  _inOwnHousehold (p) { const h = p.householdId && this.households.get(p.householdId); return !!h && h.adults.includes(p.name) }

  ageDays (p, day) { return Math.max(0, day - p.bornDay) }
  stageOf (p, day) {
    if (p.kind !== 'citizen' && (p.kind === 'human' || this.options.immortalFounders)) return STAGES[3]
    return stageAt(this.ageDays(p, day))
  }

  // Adults agree to live together as a household. agreedBy must list every member: AI players
  // agree through their own structured action, humans in the app.
  formHousehold ({ name, members, home = null, agreedBy = [], day }) {
    if (!Array.isArray(members) || members.length < 1 || members.length > 6) throw new Error('a household has 1 to 6 founding members')
    for (const m of members) {
      const p = this.person(m)
      if (this._inOwnHousehold(p)) throw new Error(`${m} already belongs to a household`)
      if (this.stageOf(p, day).id !== 'adult' && this.stageOf(p, day).id !== 'elder') throw new Error(`${m} is not an adult`)
      if (!agreedBy.includes(m)) throw new Error(`${m} has not agreed to join`)
    }
    const id = `hh_${++this.seq}`
    const h = { id, name: String(name || `${members[0]} household`).slice(0, 40), adults: [...members], children: [], home, beds: 0, foundedDay: day, estate: [] }
    this.households.set(id, h)
    for (const m of members) {
      const p = this.person(m)
      const from = p.householdId && this.households.get(p.householdId)
      if (from) { from.children = from.children.filter(c => c !== m); (from.grownUp ||= []).push(m) }
      p.householdId = id
    }
    this._event('household', `${members.join(', ')} formed ${h.name}`, { householdId: id, members })
    return h
  }

  // Household proposals: every member answers for themselves (AI players with their own
  // answerHousehold action, humans in the app). The household forms when all have accepted.
  propose ({ name, members, home = null, by, day }) {
    this.proposals ||= new Map()
    for (const m of members) { const p = this.person(m); if (this._inOwnHousehold(p)) throw new Error(`${m} already belongs to a household`); const st = this.stageOf(p, day).id; if (st !== 'adult' && st !== 'elder') throw new Error(`${m} is not an adult`) }
    const id = `hp_${++this.seq}`
    const pr = { id, name, members: [...members], home, by, accepted: members.includes(by) ? [by] : [], declined: [], simulated: [], status: 'open', t: this.now() }
    this.proposals.set(id, pr)
    this._event('proposal', `${by} proposed ${name || 'a household'} with ${members.join(', ')}`, { proposalId: id })
    // Citizens have no account and no agent, so nobody can answer for them in chat. Their answer is
    // derived from their own LifeDNA traits (sociability and loyalty) and labelled as simulated.
    for (const m of members) {
      const c = this.people.get(m)
      if (c?.kind !== 'citizen' || pr.status !== 'open') continue
      const yes = c.dna.sociability + c.dna.loyalty >= 8
      pr.simulated.push({ name: m, accept: yes, basis: `traits: sociability ${c.dna.sociability}, loyalty ${c.dna.loyalty}` })
      this.answer(id, m, yes, day)
    }
    return pr
  }

  answer (proposalId, name, accept, day) {
    const pr = this.proposals?.get(proposalId)
    if (!pr || pr.status !== 'open') throw new Error('no open household proposal with that id')
    if (!pr.members.includes(name)) throw new Error(`${name} is not part of this proposal`)
    if (!accept) { pr.declined.push(name); pr.status = 'declined'; this._event('proposal', `${name} declined ${pr.name || 'the household'}`, { proposalId }); return pr }
    if (!pr.accepted.includes(name)) pr.accepted.push(name)
    if (pr.members.every(m => pr.accepted.includes(m))) { pr.status = 'formed'; pr.householdId = this.formHousehold({ name: pr.name, members: pr.members, home: pr.home, agreedBy: pr.accepted, day }).id }
    return pr
  }

  openProposalsFor (name) { return [...(this.proposals?.values() || [])].filter(p => p.status === 'open' && p.members.includes(name) && !p.accepted.includes(name)) }

  // A household welcomes a child citizen. checks are supplied by the engine from server data:
  // beds = beds observed inside the home, reservation = a held food reserve (ResourceIQ).
  welcomeChild ({ householdId, name, day, checks = {} }) {
    const h = this.households.get(householdId); if (!h) throw new Error('unknown household')
    if (!h.home) throw new Error('the household has no home yet')
    const residents = h.adults.length + h.children.filter(c => this.people.get(c)?.status === 'active').length
    if (!(checks.beds > residents)) throw new Error(`the home needs a free bed (${checks.beds || 0} beds observed for ${residents} residents)`)
    if (!checks.reservation?.id) throw new Error('a food reserve must be set aside first')
    const n = name && validName(name) ? name : this._freshName()
    if (this.people.has(n)) throw new Error(`${n} is already a name in this world`)
    const guardians = h.adults.filter(a => this.people.get(a)?.dna)
    const r = rng(this.seed + this.people.size * 7919)
    const dna = Object.fromEntries(TRAITS.map(t => {
      const base = guardians.length ? guardians.reduce((s, g) => s + this.person(g).dna[t], 0) / guardians.length : 5
      return [t, clamp(base + (r() - 0.5) * 3)]
    }))
    const generation = 1 + Math.max(0, ...h.adults.map(a => this.people.get(a)?.generation || 0))
    const p = { name: n, kind: 'citizen', bornDay: day, dna, householdId, generation, guardians: [...h.adults], profession: 'student', status: 'active', stage: 'infant', tier: 'B', skin: SKINS[Math.floor(r() * SKINS.length)], entityTag: `zmf.cit.${this.seq + 1}`, reservationId: checks.reservation.id }
    this.seq++
    this.people.set(n, p); h.children.push(n)
    this._event('welcome', `${h.name} welcomed ${n}`, { householdId, name: n, guardians: p.guardians, foodReserve: checks.reservation.id })
    return p
  }

  _freshName () { for (const base of NAMES) for (let i = 0; i < 50; i++) { const n = i ? `${base} ${String.fromCharCode(65 + (i % 26))}` : base; if (!this.people.has(n)) return n } throw new Error('no free names') }

  setProfession (name, profession, day) {
    const p = this.person(name)
    const st = this.stageOf(p, day).id
    if (st === 'infant' || st === 'child') { if (!['student'].includes(profession)) throw new Error(`${name} is a ${st}: children are students, not workers`) }
    p.profession = profession
    return p
  }

  canDo (name, kind, day) { const p = this.people.get(name); if (!p) return true; return allowedWork(this.stageOf(p, day).id, kind) }

  // Advances stages to the given game day. Returns the changes (for the chronicle and the server).
  advance (day) {
    const changes = []
    for (const p of this.people.values()) {
      if (p.status !== 'active') continue
      const st = this.stageOf(p, day).id
      if (p.stage !== st) { if (p.stage) changes.push({ name: p.name, from: p.stage, to: st }); p.stage = st; if (st === 'adult' && p.profession === 'student') p.profession = 'laborer' }
      if (p.kind === 'citizen' && this.options.naturalLifespanDays > 0 && this.ageDays(p, day) >= this.options.naturalLifespanDays) changes.push(this.depart(p.name, day))
    }
    for (const c of changes) if (c.to) this._event('stage', `${c.name} is now ${c.to === 'adult' ? 'an adult' : `a${/^[aeiou]/.test(c.to) ? 'n' : ''} ${c.to}`}`, c)
    return changes
  }

  // A citizen at the end of a natural life (only if the option is on). The household keeps the
  // estate; the youngest adult heir becomes the keeper. Records are kept as remembered.
  depart (name, day) {
    const p = this.person(name)
    p.status = 'remembered'; p.departedDay = day
    const h = this.households.get(p.householdId)
    let heir = null
    if (h) {
      h.adults = h.adults.filter(a => a !== name)
      heir = h.children.map(c => this.people.get(c)).filter(c => c?.status === 'active' && this.stageOf(c, day).id === 'adult').sort((a, b) => b.bornDay - a.bornDay)[0]?.name || h.adults[0] || null
      if (heir && !h.adults.includes(heir)) h.adults.push(heir)
      h.keeper = heir
    }
    this._event('remembered', `${name} is remembered by ${h?.name || 'the settlement'}${heir ? `; ${heir} keeps the household` : ''}`, { name, heir, householdId: h?.id || null })
    return { name, departed: true, heir }
  }

  // Tier A: citizens that should have a mannequin in the world (up to tierALimit, active, by
  // household). The engine marks them rendered only after the server confirms the entity.
  wantRendered () {
    return [...this.people.values()].filter(p => p.kind === 'citizen' && p.status === 'active').sort((a, b) => a.bornDay - b.bornDay).slice(0, this.options.tierALimit)
  }

  markRendered (name, confirmed) { const p = this.person(name); p.tier = confirmed ? 'A' : 'B'; p.renderedAt = confirmed ? this.now() : null }

  // Compresses the oldest records beyond tierBLimit into the Tier C head count (never households'
  // adults, never rendered citizens).
  compress () {
    const cands = [...this.people.values()].filter(p => p.kind === 'citizen' && p.status === 'active' && p.tier === 'B' && !this.households.get(p.householdId)?.adults.includes(p.name))
    const over = cands.length - this.options.tierBLimit
    if (over <= 0) return 0
    for (const p of cands.sort((a, b) => a.bornDay - b.bornDay).slice(0, over)) {
      this.tierC.count++; this.tierC.byProfession[p.profession || 'laborer'] = (this.tierC.byProfession[p.profession || 'laborer'] || 0) + 1
      p.tier = 'C'; p.compressed = true
    }
    return over
  }

  census ({ humansOnline = [], foundersOnline = [] } = {}) {
    const cit = [...this.people.values()].filter(p => p.kind === 'citizen' && p.status === 'active')
    return {
      founders: { total: [...this.people.values()].filter(p => p.kind === 'founder').length, online: foundersOnline.length, note: 'AI players, each a separately authorised Minecraft account.' },
      humans: { known: [...this.people.values()].filter(p => p.kind === 'human').length, online: humansOnline.length },
      citizens: {
        tierA: cit.filter(p => p.tier === 'A').length,
        tierB: cit.filter(p => p.tier === 'B').length,
        tierC: this.tierC.count,
        note: 'Citizens have no accounts. Tier A are mannequins confirmed in the world; Tier B are saved records only; Tier C is a head count.'
      },
      households: this.households.size,
      remembered: [...this.people.values()].filter(p => p.status === 'remembered').length
    }
  }

  tree () {
    const nodes = [...this.people.values()].filter(p => !p.compressed).map(p => ({ id: p.name, kind: p.kind, generation: p.generation || 0, stage: p.stage || null, status: p.status, householdId: p.householdId, tier: p.tier, profession: p.profession || null }))
    const edges = []
    for (const p of this.people.values()) for (const g of p.guardians || []) edges.push({ from: g, to: p.name, type: 'guardian' })
    for (const h of this.households.values()) for (let i = 1; i < h.adults.length; i++) edges.push({ from: h.adults[0], to: h.adults[i], type: 'household' })
    return { nodes, edges, households: [...this.households.values()] }
  }

  // Server commands for one Tier A citizen (vanilla 26.4 mannequin; probed against the server).
  // Only fixed templates with validated names: never free text from chat.
  mannequinCommands (p, pos, day) {
    if (!validName(p.name) || !/^zmf\.cit\.\d+$/.test(p.entityTag)) throw new Error('invalid citizen record')
    const st = this.stageOf(p, day)
    const color = PROFESSION_COLORS[p.profession] ?? PROFESSION_COLORS.laborer
    const x = Math.floor(pos.x) + 0.5; const y = Math.floor(pos.y); const z = Math.floor(pos.z) + 0.5
    const desc = `${st.name}${p.profession ? ' · ' + p.profession : ''}`
    return [
      `kill @e[type=minecraft:mannequin,tag=${p.entityTag}]`,
      `summon minecraft:mannequin ${x} ${y} ${z} {profile:{texture:"entity/player/${p.skin}"},Tags:["zmf.cit","${p.entityTag}"],CustomName:"${p.name}",CustomNameVisible:1b,immovable:1b,Invulnerable:1b,attributes:[{id:"minecraft:scale",base:${st.scale}d}],equipment:{chest:{id:"minecraft:leather_chestplate",components:{"minecraft:dyed_color":${color}}}},description:"${desc}"}`
    ]
  }

  toJSON () { return { proposals: [...(this.proposals?.values() || [])].slice(-200), people: [...this.people.values()], households: [...this.households.values()], events: this.events.slice(-3000), tierC: this.tierC, options: this.options, seq: this.seq, seed: this.seed } }
  load (s) {
    if (!s) return
    this.people = new Map((s.people || []).map(p => [p.name, p]))
    this.proposals = new Map((s.proposals || []).map(p => [p.id, p]))
    this.households = new Map((s.households || []).map(h => [h.id, h]))
    this.events = s.events || []; this.tierC = s.tierC || this.tierC; this.options = { ...this.options, ...(s.options || {}) }; this.seq = s.seq || 0; this.seed = s.seed || this.seed
  }
}

export const MANNEQUIN_COMMAND = /^(kill @e\[type=minecraft:mannequin,tag=zmf\.cit\.\d+\]|summon minecraft:mannequin -?\d+\.5 -?\d+ -?\d+\.5 \{profile:\{texture:"entity\/player\/(wide|slim)\/[a-z]+"\},Tags:\["zmf\.cit","zmf\.cit\.\d+"\],CustomName:"[A-Za-z][A-Za-z '-]{0,15}",[^;\n]*\}|forceload (add|remove) -?\d+ -?\d+)$/
