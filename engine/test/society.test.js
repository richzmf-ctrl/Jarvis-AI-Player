import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { ResourceIQ } from '../src/resources/resourceIQ.js'
import { EconomyLedger, formatMinor } from '../src/economy/ledger.js'
import { JobBoard, Civilization, lawAllowed, tally } from '../src/society/society.js'
import { chooseOutfit, tailorOptions, catalogSummary } from '../src/wardrobe/wardrobe.js'
import { Chronicle } from '../src/chronicle/chronicle.js'
import { InfiniteHarvest } from '../src/harvest/infiniteHarvest.js'
import { loadCurrencies } from '../src/content/index.js'
import { tmpDir } from './helpers.js'
const require = createRequire(import.meta.url)
const nbt = require('prismarine-nbt')

const item = (name, count, zmf = null) => ({ name, count, nbt: zmf ? nbt.comp({ zmf: nbt.comp(Object.fromEntries(Object.entries(zmf).map(([k, v]) => [k, typeof v === 'number' ? nbt.int(v) : nbt.string(v)]))) }) : null })
const harvest = new InfiniteHarvest()

test('ResourceIQ: ledger from observed inventories, transactions, reservations', () => {
  let t = 1000
  const iq = new ResourceIQ({ harvest, now: () => t })
  iq.observePlayer('Asher', [item('oak_log', 10), item('cobblestone', 30)])
  iq.observePlayer('Kai', [item('oak_log', 6)])
  iq.observeContainer({ x: 1, y: 100, z: 0 }, [item('iron_ingot', 4)], { observedBy: 'Theo' })
  assert.deepEqual(iq.totals(), { oak_log: 16, cobblestone: 30, iron_ingot: 4 })
  const r = iq.reserve({ item: 'oak_log', count: 12, by: 'Asher', purpose: 'house' })
  assert.ok(r.ok)
  assert.equal(iq.available('oak_log'), 4)
  assert.equal(iq.reserve({ item: 'oak_log', count: 5, by: 'Kai' }).ok, false)
  // Consumed only when the server shows the stock fell.
  iq.markInUse(r.reservation.id)
  t += 60000
  iq.observePlayer('Asher', [item('cobblestone', 30)])
  assert.equal(iq.listReservations('held').length, 1)
  iq.observePlayer('Kai', [item('oak_log', 4)])
  assert.equal(iq.listReservations('consumed').length, 1)
  assert.ok(iq.transactions.some(x => x.item === 'oak_log' && x.delta === -10))
  const f = iq.forecast({ oak_log: 20 })
  assert.ok(f.find(x => x.item === 'oak_log').perHour < 0)
})

test('ResourceIQ: the seven-step missing-resource procedure', () => {
  const iq = new ResourceIQ({ harvest })
  iq.observePlayer('Rowan', [item('wheat', 1)])
  iq.observePlayer('Jasper', [item('wheat', 5)])
  const teammate = iq.resolveMissing({ item: 'wheat', count: 3, requester: 'Rowan' })
  assert.equal(teammate.by, 'take or ask a teammate')
  const craft = iq.resolveMissing({ item: 'bread', count: 2, requester: 'Rowan' })
  assert.equal(craft.by, 'craft')
  assert.equal(craft.craft.station, 'crafting_table')
  const gather = iq.resolveMissing({ item: 'coal', count: 8, requester: 'Rowan', currentPhase: 'stone' })
  assert.equal(gather.by, 'gather')
  assert.ok(gather.gather.some(g => g.block === 'coal_ore'))
  const blocked = iq.resolveMissing({ item: 'heart_of_the_sea', count: 1, requester: 'Rowan', currentPhase: 'stone' })
  assert.equal(blocked.resolved, false)
  assert.deepEqual(blocked.steps.map(s => s.step), [1, 2, 3, 4, 5, 6, 7])
})

test('ResourceIQ: task assignment prefers profession, then distance', () => {
  const iq = new ResourceIQ()
  const a = iq.assign([{ id: 'j1', status: 'open', profession: 'farmer', location: { x: 0, z: 0 } }, { id: 'j2', status: 'open', profession: 'miner', location: { x: 100, z: 0 } }],
    [{ name: 'Rowan', professions: { farmer: 3 }, position: { x: 50, z: 0 } }, { name: 'Theo', professions: { miner: 2 }, position: { x: 0, z: 0 } }])
  assert.deepEqual(a.map(x => [x.job, x.player]), [['j1', 'Rowan'], ['j2', 'Theo']])
})

test('Economy: balances from coin items in integer minor units; conservation is checked, not forced', () => {
  const cur = loadCurrencies()
  let t = 0
  const led = new EconomyLedger({ currencies: cur, now: () => ++t })
  const coin = (unit, value, n) => item('copper_nugget', n, { coin: unit, currency: 'denarius', unit, value })
  led.observe('Theo', [coin('as', 1, 3)])
  led.checkpoint()
  led.observe('Theo', [coin('as', 1, 3), coin('sestertius', 4, 1)])
  led.recordMint({ by: 'Theo', currency: 'denarius', minor: 4 })
  assert.deepEqual(led.checkpoint().anomalies, [])
  led.observe('Theo', [])
  led.observe('Jasper', [coin('as', 1, 3), coin('sestertius', 4, 1)])
  assert.deepEqual(led.checkpoint().anomalies, [], 'a transfer conserves supply')
  led.observe('Jasper', [coin('as', 1, 30), coin('sestertius', 4, 1)])
  const a = led.checkpoint().anomalies
  assert.equal(a.length, 1)
  assert.equal(a[0].difference, 27)
  assert.throws(() => led.recordTrade({ seller: 'a', buyer: 'b', item: 'bread', count: 1, currency: 'denarius', priceMinor: 2 }))
  assert.throws(() => led.recordTrade({ seller: 'a', buyer: 'b', item: 'bread', count: 1, currency: 'denarius', priceMinor: 1.5, verified: true }))
  const den = cur.byId.get('denarius')
  assert.match(formatMinor(den, 6), /1 .*2 /)
})

test('Job board: completion needs server evidence', () => {
  const jb = new JobBoard()
  assert.throws(() => jb.post({ title: 'x', kind: 'gather' }))
  const j = jb.post({ title: 'Gather 16 logs', kind: 'gather', item: 'oak_log', count: 16, postedBy: 'Asher', verify: { type: 'inventory', count: 16 } })
  assert.equal(j.profession, 'farmer')
  jb.claim(j.id, 'Rowan')
  assert.throws(() => jb.claim(j.id, 'Theo'))
  assert.equal(jb.complete(j.id, 'Rowan', { inventoryCount: 10 }).ok, false)
  assert.equal(jb.complete(j.id, 'Rowan', { inventoryCount: 16 }).ok, true)
})

test('Civilization: elections tally real ballots; atrocity laws are refused', () => {
  const civ = new Civilization()
  for (const n of ['Asher', 'Kai', 'Rowan', 'Theo', 'Jasper', 'Zachary']) civ.addCitizen(n, { human: n === 'Zachary' })
  assert.throws(() => civ.setGovernment('democracy', 3))
  civ.setGovernment('city_state', 4)
  const e = civ.callElection({ candidates: ['Asher', 'Jasper'], calledBy: 'Kai' })
  for (const [v, c] of [['Asher', 'Asher'], ['Kai', 'Jasper'], ['Rowan', 'Jasper'], ['Theo', 'Asher'], ['Jasper', 'Jasper']]) civ.vote(e.id, v, c, 'test')
  assert.throws(() => civ.vote(e.id, 'Stranger', 'Asher'))
  const closed = civ.close(e.id)
  assert.equal(closed.result.winner, 'Jasper')
  assert.equal(civ.offices.leader, 'Jasper')
  assert.equal(lawAllowed('Build a public library').ok, true)
  assert.equal(civ.proposeLaw({ text: 'Enslave the losing village', proposedBy: 'Kai' }).ok, false)
  const ranked = tally({ method: 'ranked', candidates: ['a', 'b', 'c'], ballots: { 1: { ranking: ['a', 'b'] }, 2: { ranking: ['b', 'a'] }, 3: { ranking: ['c', 'b'] }, 4: { ranking: ['b'] }, 5: { ranking: ['a', 'c'] } } })
  assert.equal(ranked.winner, 'b')
})

test('Wardrobe: outfit choice from owned garments; tailoring needs unlocked eras', () => {
  const owned = { 'regency.tailcoat.blue': { id: 'regency.tailcoat.blue', slot: 'coat' }, 'prehistoric.hide_cloak': { id: 'prehistoric.hide_cloak', slot: 'coat' } }
  const formal = chooseOutfit(owned, { occasion: 'formal', era: 'regency', temperature: 'mild' })
  assert.equal(formal.outfit.chest.id, 'regency.tailcoat.blue')
  const cold = chooseOutfit(owned, { occasion: 'outdoor', era: 'paleolithic', temperature: 'cold' })
  assert.equal(cold.outfit.chest.id, 'prehistoric.hide_cloak')
  const opts = tailorOptions({ unlockedEras: ['paleolithic'], stock: { leather: 64, rabbit_hide: 4 } })
  assert.ok(opts.length && opts.every(o => !o.id.startsWith('regency')))
  assert.ok(opts.some(o => o.craftable))
  const s = catalogSummary()
  assert.equal(s.garmentDefinitions, 356) // 338 historical + 18 future (space suits, future civilian)
  assert.ok(s.garmentDefinitions < s.target)
})

test('Chronicle: sourced entries and incremental snapshots', () => {
  const dir = tmpDir('zmf-chron-')
  const c = new Chronicle(dir)
  assert.throws(() => c.add({ type: 'x', text: 'y', source: 'made up' }))
  c.add({ type: 'age', text: 'Civilization has entered: Neolithic', source: 'server message' })
  c.snapshot({ age: 'paleolithic', population: 5, stock: { oak_log: 10 } }, 'start')
  assert.equal(c.snapshot({ age: 'paleolithic', population: 5, stock: { oak_log: 10 } }), null)
  c.snapshot({ age: 'neolithic', population: 5, stock: { oak_log: 12, wheat: 3 } }, 'farming')
  const again = new Chronicle(dir)
  assert.equal(again.entries.length, 1)
  assert.deepEqual(again.stateAt(1), { age: 'neolithic', population: 5, stock: { oak_log: 12, wheat: 3 } })
  assert.ok(again.snaps[1].delta && !again.snaps[1].full)
})
