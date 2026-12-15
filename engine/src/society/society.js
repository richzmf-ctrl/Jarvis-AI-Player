// Cooperation and civilization: the job board, professions, government, elections and laws of a
// One Block Earth season.
//
// Jobs are completed only with server evidence (an inventory count, a block seen in the world, a
// farm whose output was observed). Votes are cast by players (AI players choose through their
// structured actions; humans type in chat) and are recorded with who cast them; tallies are never
// invented. Laws are gameplay rules; a filter refuses laws modelled on historical atrocities.

export const PROFESSIONS = {
  architect: { name: 'Architect / builder', skills: ['building', 'planning'], jobs: ['build'] },
  inventor: { name: 'Inventor / redstone engineer', skills: ['redstone', 'crafting'], jobs: ['craft', 'build'] },
  farmer: { name: 'Farmer / environmentalist', skills: ['farming', 'animals'], jobs: ['farm', 'gather'] },
  miner: { name: 'Miner / explorer', skills: ['mining', 'exploration'], jobs: ['gather', 'mine'] },
  economist: { name: 'Economist / historian / tailor', skills: ['trade', 'tailoring', 'records'], jobs: ['craft', 'deliver', 'trade'] },
  laborer: { name: 'Laborer', skills: [], jobs: ['gather', 'deliver'] }
}

// Government forms available by technology level of the current age (content/ages *.tech).
export const GOVERNMENTS = [
  { id: 'band', name: 'Band council of elders', minTech: 0, election: 'consensus', term: null },
  { id: 'chiefdom', name: 'Chiefdom', minTech: 2, election: 'acclamation', term: null },
  { id: 'city_state', name: 'City-state assembly', minTech: 4, election: 'plurality', term: 7 },
  { id: 'kingdom', name: 'Kingdom with a royal council', minTech: 5, election: 'council', term: null },
  { id: 'republic', name: 'Republic (elected magistrates)', minTech: 5, election: 'plurality', term: 5 },
  { id: 'parliament', name: 'Parliamentary government', minTech: 8, election: 'plurality', term: 7 },
  { id: 'democracy', name: 'Representative democracy', minTech: 9, election: 'ranked', term: 7 }
]

// Laws that model historical atrocities are refused, whatever age is being played.
const FORBIDDEN_LAW = /\b(slaver|slave|enslav|genocide|ethnic cleansing|extermina|pogrom|persecut|forced labou?r|apartheid|segregat|deport(ation)? of|concentration camp|inquisition|witch hunt|burn(ing)? (of )?(heretic|witch)|lynch|torture)/i

export function lawAllowed (text) {
  if (FORBIDDEN_LAW.test(String(text))) return { ok: false, reason: 'ZMF does not let players re-enact historical atrocities. Propose a different law.' }
  return { ok: true }
}

export class JobBoard {
  constructor ({ now = () => Date.now() } = {}) { this.jobs = []; this.seq = 0; this.now = now }

  post ({ title, kind, item = null, count = 1, location = null, profession = null, priority = 0, rewardMinor = 0, currency = null, postedBy, verify }) {
    if (!title || !kind) throw new Error('job needs title and kind')
    if (!verify?.type) throw new Error('job needs a verification rule (inventory, block or farm)')
    if (rewardMinor && (!Number.isInteger(rewardMinor) || rewardMinor < 0)) throw new Error('reward must be integer minor units')
    const job = { id: `job_${++this.seq}`, title: String(title).slice(0, 80), kind, item, count, location, profession: profession || defaultProfession(kind), priority, rewardMinor, currency, postedBy, verify, status: 'open', postedAt: this.now(), history: [] }
    this.jobs.push(job)
    return job
  }

  claim (id, player) {
    const j = this.get(id)
    if (j.status !== 'open') throw new Error(`job is ${j.status}`)
    j.status = 'claimed'; j.claimedBy = player; j.history.push({ t: this.now(), event: 'claimed', by: player })
    return j
  }

  abandon (id, player, reason = '') {
    const j = this.get(id)
    if (j.claimedBy !== player) throw new Error('not your job')
    j.status = 'open'; j.claimedBy = null; j.history.push({ t: this.now(), event: 'abandoned', by: player, reason })
    return j
  }

  // evidence: { inventoryCount } | { blockAt: name } | { farmOperational: true } from server data.
  complete (id, player, evidence) {
    const j = this.get(id)
    if (j.claimedBy !== player) throw new Error('not your job')
    const v = j.verify
    let ok = false
    if (v.type === 'inventory') ok = (evidence?.inventoryCount ?? -1) >= (v.count ?? j.count)
    else if (v.type === 'block') ok = evidence?.blockAt === v.block
    else if (v.type === 'farm') ok = evidence?.farmOperational === true
    j.history.push({ t: this.now(), event: ok ? 'verified' : 'verification-failed', by: player, evidence })
    if (!ok) return { ok: false, job: j, reason: 'the server state does not show the job done yet' }
    j.status = 'done'; j.doneAt = this.now()
    return { ok: true, job: j }
  }

  get (id) { const j = this.jobs.find(x => x.id === id); if (!j) throw new Error('unknown job'); return j }
  list (status) { return this.jobs.filter(j => !status || j.status === status) }
  toJSON () { return { jobs: this.jobs.slice(-500), seq: this.seq } }
  load (s) { if (s) { this.jobs = s.jobs || []; this.seq = s.seq || 0 } }
}

function defaultProfession (kind) {
  for (const [id, p] of Object.entries(PROFESSIONS)) if (p.jobs.includes(kind)) return id
  return 'laborer'
}

export class Civilization {
  constructor ({ now = () => Date.now() } = {}) {
    this.now = now
    this.government = GOVERNMENTS[0].id
    this.offices = {} // office → player
    this.elections = []
    this.laws = []
    this.professions = {} // player → { profession: xp }
    this.citizens = []
  }

  addCitizen (name, { human = false, profession = 'laborer' } = {}) {
    if (!this.citizens.find(c => c.name === name)) this.citizens.push({ name, human, joinedAt: this.now() })
    this.professions[name] ||= {}
    this.professions[name][profession] ||= 1
  }

  creditJob (player, profession) {
    this.professions[player] ||= {}
    this.professions[player][profession] = (this.professions[player][profession] || 0) + 1
  }

  governmentsAvailable (tech) { return GOVERNMENTS.filter(g => g.minTech <= tech) }

  callElection ({ office = 'leader', candidates, method, calledBy, durationMs = 20 * 60000 }) {
    if (!candidates?.length) throw new Error('an election needs candidates')
    const g = GOVERNMENTS.find(x => x.id === this.government)
    const e = { id: `el_${this.elections.length + 1}`, office, candidates: [...new Set(candidates)], method: method || g.election, calledBy, opens: this.now(), closes: this.now() + durationMs, ballots: {}, status: 'open' }
    this.elections.push(e)
    return e
  }

  // One ballot per citizen; a later ballot replaces the earlier one. `choice` is a name, or a ranked
  // list for ranked elections.
  vote (electionId, voter, choice, reason = '') {
    const e = this.elections.find(x => x.id === electionId)
    if (!e || e.status !== 'open') throw new Error('no open election')
    if (!this.citizens.find(c => c.name === voter)) throw new Error(`${voter} is not a citizen`)
    const ranking = Array.isArray(choice) ? choice : [choice]
    if (!ranking.length || ranking.some(c => !e.candidates.includes(c))) throw new Error('vote for a listed candidate')
    e.ballots[voter] = { ranking, reason: String(reason).slice(0, 140), t: this.now() }
    return e
  }

  close (electionId) {
    const e = this.elections.find(x => x.id === electionId)
    if (!e || e.status !== 'open') throw new Error('no open election')
    e.status = 'closed'
    e.result = tally(e)
    if (e.result.winner) this.offices[e.office] = e.result.winner
    return e
  }

  proposeLaw ({ text, proposedBy }) {
    const check = lawAllowed(text)
    if (!check.ok) return { ok: false, reason: check.reason }
    const law = { id: `law_${this.laws.length + 1}`, text: String(text).slice(0, 200), proposedBy, status: 'proposed', votes: {}, t: this.now() }
    this.laws.push(law)
    return { ok: true, law }
  }

  voteLaw (lawId, voter, yes) {
    const law = this.laws.find(l => l.id === lawId)
    if (!law || law.status !== 'proposed') throw new Error('no such proposed law')
    if (!this.citizens.find(c => c.name === voter)) throw new Error(`${voter} is not a citizen`)
    law.votes[voter] = !!yes
    const yesN = Object.values(law.votes).filter(Boolean).length
    if (yesN * 2 > this.citizens.length) law.status = 'adopted'
    else if ((Object.keys(law.votes).length - yesN) * 2 >= this.citizens.length) law.status = 'rejected'
    return law
  }

  setGovernment (id, tech) {
    const g = GOVERNMENTS.find(x => x.id === id)
    if (!g) throw new Error('unknown government')
    if (g.minTech > tech) throw new Error(`${g.name} needs a later age`)
    this.government = id
    return g
  }

  view () {
    return { government: GOVERNMENTS.find(g => g.id === this.government), offices: this.offices, citizens: this.citizens, professions: this.professions, elections: this.elections.slice(-10), laws: this.laws.slice(-30) }
  }

  toJSON () { return { government: this.government, offices: this.offices, elections: this.elections, laws: this.laws, professions: this.professions, citizens: this.citizens } }
  load (s) { if (s) Object.assign(this, s) }
}

export function tally (e) {
  const ballots = Object.values(e.ballots)
  const counts = Object.fromEntries(e.candidates.map(c => [c, 0]))
  if (e.method !== 'ranked') {
    for (const b of ballots) counts[b.ranking[0]]++
    const sorted = Object.entries(counts).sort((a, b) => b[1] - a[1])
    const tie = sorted.length > 1 && sorted[0][1] === sorted[1][1]
    return { method: e.method, ballots: ballots.length, counts, winner: ballots.length && !tie ? sorted[0][0] : null, tie }
  }
  // Instant run-off.
  let remaining = [...e.candidates]
  const rounds = []
  while (remaining.length) {
    const c = Object.fromEntries(remaining.map(x => [x, 0]))
    for (const b of ballots) { const top = b.ranking.find(x => remaining.includes(x)); if (top) c[top]++ }
    rounds.push(c)
    const total = Object.values(c).reduce((a, b) => a + b, 0)
    const sorted = Object.entries(c).sort((a, b) => b[1] - a[1])
    if (!total) return { method: 'ranked', ballots: 0, rounds, winner: null }
    if (sorted[0][1] * 2 > total || remaining.length === 1) return { method: 'ranked', ballots: ballots.length, rounds, winner: sorted[0][0] }
    const low = sorted.at(-1)[1]
    const out = sorted.filter(s => s[1] === low).map(s => s[0])
    if (out.length === remaining.length) return { method: 'ranked', ballots: ballots.length, rounds, winner: null, tie: true }
    remaining = remaining.filter(x => !out.includes(x))
  }
  return { method: 'ranked', ballots: ballots.length, rounds, winner: null }
}
