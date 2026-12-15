import { test } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import { DYES, mixDyes, planDyes, readPromptRules, makeDesign, parseModelDesign, anachronismsFor, tiersFor, DESIGN_GRAMMAR, hex } from '../src/wardrobe/tailor.js'

// Results crafted on a real Minecraft 26.4 server (leather boots + dyes), recorded 2026-12-15.
const server = JSON.parse(fs.readFileSync(new URL('./fixtures/dye-results-26.4.json', import.meta.url)))

test('dye colours match the 26.4 server', () => {
  for (const [d, c] of Object.entries(server.single)) assert.equal(DYES[d], c, d)
})

test('dye mixing reproduces every server-crafted result exactly', () => {
  for (const m of server.mix) assert.equal(mixDyes(m.base ?? null, m.dyes), m.rgb, JSON.stringify(m))
})

test('dye planner reaches a target with period dyes only', () => {
  const p = planDyes(0x1F2A55, { palette: ['white', 'black', 'brown', 'red', 'yellow', 'blue'], maxDyesPerCraft: 3, maxDyeCrafts: 1 })
  assert.ok(p.crafts.flat().every(d => ['white', 'black', 'brown', 'red', 'yellow', 'blue'].includes(d)))
  assert.equal(p.rgb, p.crafts.reduce((c, d) => mixDyes(c, d), null))
  assert.ok(p.distance < 25, `navy reachable: ${hex(p.rgb)} dE ${p.distance}`)
})

test('prompt reader finds slot, style and colour', () => {
  const r = readPromptRules('A dark crimson Regency tailcoat with brass buttons')
  assert.equal(r.slot, 'chest'); assert.equal(r.style, 'tailcoat'); assert.ok(r.color != null)
  assert.equal(readPromptRules('navy wool trousers').slot, 'legs')
  assert.equal(readPromptRules('little leather moccasins').slot, 'feet')
})

const AGE = (id, tech, year) => ({ id, name: id, tech, year })
test('designs follow the age: palette, tier, anachronisms', () => {
  assert.deepEqual(tiersFor(0), ['hand']); assert.deepEqual(tiersFor(13), ['hand', 'machine'])
  const stone = makeDesign({ prompt: 'a purple tunic', read: readPromptRules('a purple tunic'), age: AGE('paleolithic', 0, -10000) })
  assert.equal(stone.tier, 'hand'); assert.ok(stone.dyeCrafts.length <= 1 && stone.dyeCrafts.flat().length <= 3)
  assert.ok(stone.dyeCrafts.flat().every(d => ['white', 'black', 'brown', 'red', 'yellow'].includes(d)), 'no purple dye in the Palaeolithic')
  assert.throws(() => makeDesign({ prompt: 'blue jeans', read: readPromptRules('blue jeans'), age: AGE('regency', 11, 1820) }), e => e.code === 'EANACHRONISM')
  assert.equal(anachronismsFor('blue jeans', 1901).length, 0)
  const vic = makeDesign({ prompt: 'magenta silk gown', read: readPromptRules('magenta silk gown'), age: AGE('victorian', 13, 1901), tier: 'machine' })
  assert.equal(vic.tier, 'machine'); assert.equal(vic.steps[0].what, 'minecraft:leather_chestplate'); assert.equal(vic.steps.at(-1).kind, 'sew')
  assert.ok(vic.distance < 10)
  assert.throws(() => makeDesign({ prompt: 'x', read: readPromptRules('green hat'), age: AGE('iron_age', 5, -500), tier: 'machine' }), /not available/)
})

test('model output is validated before use', () => {
  const d = parseModelDesign('{"name":"Ball Gown","slot":"chest","style":"gown","color":"#A0C4FF"}')
  assert.equal(d.color, 0xA0C4FF)
  assert.throws(() => parseModelDesign('{"name":"x","slot":"torso","style":"y","color":"#000000"}'), /slot/)
  assert.throws(() => parseModelDesign('rm -rf /'), /design/)
  assert.match(DESIGN_GRAMMAR, /^root ::=/)
})
