import { test } from 'node:test'
import assert from 'node:assert/strict'
import { LifeDNA, allowedWork, MANNEQUIN_COMMAND } from '../src/society/lifedna.js'

function world () {
  const l = new LifeDNA({ now: () => 1 })
  for (const n of ['Asher', 'Kai', 'Rowan']) l.addFounder(n, { intelligence: n === 'Kai' ? 9 : 5, buildingSkill: 8 })
  l.addHuman('Zachary')
  return l
}

test('households form only when every adult member has agreed', () => {
  const l = world()
  const pr = l.propose({ name: 'Hilltop', members: ['Asher', 'Kai'], by: 'Zachary', day: 0 })
  assert.equal(pr.status, 'open')
  assert.deepEqual(l.openProposalsFor('Kai').map(p => p.id), [pr.id])
  l.answer(pr.id, 'Asher', true, 0)
  assert.equal(pr.status, 'open')
  l.answer(pr.id, 'Kai', true, 0)
  assert.equal(pr.status, 'formed')
  assert.equal(l.person('Kai').householdId, pr.householdId)
  assert.throws(() => l.answer(pr.id, 'Rowan', true, 0), /no open household/)
  const p2 = l.propose({ members: ['Rowan'], by: 'Zachary', day: 0 })
  l.answer(p2.id, 'Rowan', false, 0)
  assert.equal(p2.status, 'declined'); assert.equal(l.person('Rowan').householdId, null)
})

test('a child needs a home, a free bed and a food reserve; traits are inherited', () => {
  const l = world()
  const h = l.formHousehold({ members: ['Asher', 'Kai'], agreedBy: ['Asher', 'Kai'], day: 0 })
  assert.throws(() => l.welcomeChild({ householdId: h.id, day: 0, checks: { beds: 3, reservation: { id: 'r' } } }), /no home/)
  h.home = { x: 0, y: 64, z: 0 }
  assert.throws(() => l.welcomeChild({ householdId: h.id, day: 0, checks: { beds: 2, reservation: { id: 'r' } } }), /free bed/)
  assert.throws(() => l.welcomeChild({ householdId: h.id, day: 0, checks: { beds: 3 } }), /food reserve/)
  const c = l.welcomeChild({ householdId: h.id, name: 'Wren', day: 0, checks: { beds: 3, reservation: { id: 'r1' } } })
  assert.equal(c.kind, 'citizen'); assert.deepEqual(c.guardians, ['Asher', 'Kai'])
  assert.ok(c.dna.buildingSkill >= 6 && c.dna.buildingSkill <= 10)
  assert.throws(() => l.welcomeChild({ householdId: h.id, name: 'Wren', day: 0, checks: { beds: 4, reservation: { id: 'r2' } } }), /already a name/)
  // Same seed and history give the same traits.
  const l2 = world(); const h2 = l2.formHousehold({ members: ['Asher', 'Kai'], agreedBy: ['Asher', 'Kai'], day: 0 }); h2.home = h.home
  assert.deepEqual(l2.welcomeChild({ householdId: h2.id, name: 'Wren', day: 0, checks: { beds: 3, reservation: { id: 'r1' } } }).dna, c.dna)
})

test('life stages advance with game days; children never get dangerous work', () => {
  const l = world()
  const h = l.formHousehold({ members: ['Rowan'], agreedBy: ['Rowan'], day: 0 }); h.home = { x: 0, y: 64, z: 0 }
  l.welcomeChild({ householdId: h.id, name: 'Milo', day: 0, checks: { beds: 2, reservation: { id: 'r' } } })
  l.advance(0); assert.equal(l.person('Milo').stage, 'infant')
  l.advance(2); assert.equal(l.person('Milo').stage, 'child')
  assert.equal(l.canDo('Milo', 'mine', 2), false); assert.equal(l.canDo('Milo', 'learn', 2), true)
  assert.throws(() => l.setProfession('Milo', 'miner', 2), /students, not workers/)
  l.advance(7); assert.equal(l.canDo('Milo', 'farm', 7), true); assert.equal(l.canDo('Milo', 'launch', 7), false)
  const ch = l.advance(11); assert.equal(l.person('Milo').stage, 'adult'); assert.equal(l.person('Milo').profession, 'laborer')
  assert.ok(ch.some(c => c.to === 'adult'))
  assert.equal(allowedWork('adult', 'mine'), true); assert.equal(allowedWork('elder', 'mine'), false)
  // Immortal founders stay adults.
  l.advance(500); assert.equal(l.person('Rowan').stage, 'adult')
})

test('natural lifespan (opt-in): the household keeps the estate and an heir', () => {
  const l = world(); l.options.immortalFounders = true; l.options.naturalLifespanDays = 60
  const h = l.formHousehold({ members: ['Asher'], agreedBy: ['Asher'], day: 0 }); h.home = { x: 0, y: 64, z: 0 }
  l.welcomeChild({ householdId: h.id, name: 'Ada', day: 0, checks: { beds: 2, reservation: { id: 'r' } } })
  l.advance(20)
  l.welcomeChild({ householdId: h.id, name: 'Bea', day: 20, checks: { beds: 4, reservation: { id: 'r2' } } })
  const ch = l.advance(61)
  assert.ok(ch.some(c => c.departed && c.name === 'Ada'))
  assert.equal(l.person('Ada').status, 'remembered')
  assert.equal(l.person('Asher').status, 'active', 'founders are immortal')
})

test('census separates accounts, humans and citizen tiers; tree has guardian edges', () => {
  const l = world(); l.options.tierALimit = 1; l.options.tierBLimit = 1
  const h = l.formHousehold({ members: ['Asher', 'Kai'], agreedBy: ['Asher', 'Kai'], day: 0 }); h.home = { x: 0, y: 64, z: 0 }
  for (const [i, n] of ['Ada', 'Bea', 'Cyrus'].entries()) l.welcomeChild({ householdId: h.id, name: n, day: 0, checks: { beds: 3 + i, reservation: { id: 'r' + i } } })
  assert.deepEqual(l.wantRendered().map(p => p.name), ['Ada'])
  l.markRendered('Ada', true)
  assert.equal(l.compress(), 1)
  const c = l.census({ humansOnline: ['Zachary'], foundersOnline: ['Asher'] })
  assert.equal(c.founders.total, 3); assert.equal(c.humans.online, 1)
  assert.deepEqual([c.citizens.tierA, c.citizens.tierB, c.citizens.tierC], [1, 1, 1])
  const t = l.tree()
  assert.ok(t.edges.some(e => e.type === 'guardian' && e.from === 'Kai' && e.to === 'Ada'))
  assert.ok(t.edges.some(e => e.type === 'household'))
})

test('mannequin commands are fixed templates that pass the allow-list', () => {
  const l = world()
  const h = l.formHousehold({ members: ['Asher'], agreedBy: ['Asher'], day: 0 }); h.home = { x: 0, y: 64, z: 0 }
  const c = l.welcomeChild({ householdId: h.id, name: "O'Neil", day: 0, checks: { beds: 2, reservation: { id: 'r' } } })
  const cmds = l.mannequinCommands(c, { x: 3, y: 64, z: -2 }, 3)
  for (const cmd of cmds) assert.ok(MANNEQUIN_COMMAND.test(cmd), cmd)
  assert.match(cmds[1], /scale",base:0.6d/)
  assert.ok(!MANNEQUIN_COMMAND.test('op Asher'))
  assert.ok(!MANNEQUIN_COMMAND.test(cmds[1] + '\nop Asher'))
})

test('three generations: a grown citizen moves out, forms a household and welcomes a child; the tree keeps every link', () => {
  const l = world()
  const h = l.formHousehold({ name: 'Riverside', members: ['Asher', 'Kai'], agreedBy: ['Asher', 'Kai'], day: 0 }); h.home = { x: 0, y: 64, z: 0 }
  const wren = l.welcomeChild({ householdId: h.id, name: 'Wren', day: 0, checks: { beds: 3, reservation: { id: 'r1' } } })
  assert.equal(wren.generation, 1)
  assert.throws(() => l.propose({ name: 'Too soon', members: ['Wren'], by: 'Zachary', day: 3 }), /not an adult/)
  l.advance(10)
  // Citizens have no account: their answer comes from their traits and is labelled as simulated.
  wren.dna.sociability = 6; wren.dna.loyalty = 5
  const pr = l.propose({ name: 'Wren house', members: ['Wren'], by: 'Zachary', day: 10 })
  assert.equal(pr.status, 'formed'); assert.equal(pr.simulated[0].accept, true); assert.match(pr.simulated[0].basis, /sociability 6/)
  assert.deepEqual(h.children, []); assert.deepEqual(h.grownUp, ['Wren'])
  const h2 = l.households.get(pr.householdId); h2.home = { x: 20, y: 64, z: 0 }
  const ivy = l.welcomeChild({ householdId: h2.id, name: 'Ivy', day: 10, checks: { beds: 2, reservation: { id: 'r2' } } })
  assert.equal(ivy.generation, 2); assert.deepEqual(ivy.guardians, ['Wren'])
  // Persisted and reloaded: identities, generations and links intact.
  const back = new LifeDNA(); back.load(JSON.parse(JSON.stringify(l.toJSON())))
  const tree = back.tree()
  assert.deepEqual(tree.nodes.filter(n => n.kind === 'citizen').map(n => [n.id, n.generation]), [['Wren', 1], ['Ivy', 2]])
  assert.ok(tree.edges.some(e => e.type === 'guardian' && e.from === 'Asher' && e.to === 'Wren'))
  assert.ok(tree.edges.some(e => e.type === 'guardian' && e.from === 'Wren' && e.to === 'Ivy'))
  assert.deepEqual(back.person('Ivy').dna, ivy.dna)
  // A shy citizen declines; nothing is formed.
  const shy = l.welcomeChild({ householdId: h.id, name: 'Otto', day: 10, checks: { beds: 3, reservation: { id: 'r3' } } })
  l.advance(21); shy.dna.sociability = 2; shy.dna.loyalty = 3
  assert.equal(l.propose({ members: ['Otto'], by: 'Zachary', day: 21 }).status, 'declined')
})
