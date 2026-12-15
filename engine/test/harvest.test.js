import { test } from 'node:test'
import assert from 'node:assert/strict'
import { InfiniteHarvest } from '../src/harvest/infiniteHarvest.js'

const h = new InfiniteHarvest()

test('every registry item is classified and the counts add up', () => {
  const c = h.classify()
  assert.equal(c.counts.total, h.mc.itemsArray.length)
  assert.equal(c.counts.obtainable + c.counts.creativeOnly + c.counts.unreachable, c.counts.total)
  assert.ok(c.counts.obtainable > 1300, `only ${c.counts.obtainable} obtainable`)
})

test('progression items are obtainable in survival from the One Block', () => {
  const have = h.reach()
  for (const it of ['crafting_table', 'wooden_pickaxe', 'stone_pickaxe', 'iron_pickaxe', 'diamond_pickaxe', 'netherite_ingot', 'furnace', 'bucket', 'water_bucket', 'lava_bucket', 'obsidian', 'flint_and_steel', 'ender_eye', 'bread', 'cooked_beef', 'glass', 'paper', 'book', 'white_wool', 'leather', 'redstone', 'rail', 'minecart', 'iron_nugget', 'copper_nugget', 'gold_nugget', 'feather', 'brick']) {
    assert.ok(have.has(it), `${it} is not obtainable`)
  }
})

test('no phase waits for an item that earlier phases cannot provide (no deadlocks)', () => {
  assert.deepEqual(h.checkProgression(), [])
})

test('phase requirements become obtainable before the phase that needs them', () => {
  const phases = h.byPhase()
  const firstPhase = new Map()
  for (const p of phases) for (const i of p.added) firstPhase.set(i, p.phase)
  const order = phases.map(p => p.phase)
  assert.ok(order.indexOf(firstPhase.get('wooden_hoe')) < order.indexOf('agriculture'))
  assert.ok(order.indexOf(firstPhase.get('iron_pickaxe')) < order.indexOf('nether'))
  // Each phase strictly adds to what exists.
  for (let i = 1; i < phases.length; i++) assert.ok(phases[i].total >= phases[i - 1].total)
})

test('explain() traces an item back to One Block sources', () => {
  const tree = h.explain('iron_pickaxe')
  const leaves = []
  const walk = n => { if (!n.needs) leaves.push(n); else n.needs.forEach(walk) }
  walk(tree)
  assert.ok(tree.obtainable)
  for (const l of leaves) assert.ok(['oneblock-block', 'oneblock-chest', 'mob', 'mine', 'growth', 'animal', 'process', 'recipe'].includes(l.via.kind), JSON.stringify(l))
})

test('closed cycles are detected; in the preset only structure-loot templates form them', () => {
  const closed = h.cycles().filter(c => c.closed)
  for (const c of closed) for (const i of c.items) assert.match(i, /_smithing_template$/)
  // Synthetic deadlock: two items made only from each other, with no source.
  const synthetic = new InfiniteHarvest({
    data: { recipes: [{ id: 'a', station: 'crafting', grid: 2, out: 'stick', count: 1, in: [{ any: ['bamboo'], n: 1 }] }, { id: 'b', station: 'crafting', grid: 2, out: 'bamboo', count: 1, in: [{ any: ['stick'], n: 1 }] }], blockDrops: {}, entityDrops: {}, gameplay: {} },
    processes: { processes: [] },
    phases: { opening: [], phases: [{ id: 'p', blocks: {}, mobs: {}, chest: [] }] }
  })
  const cyc = synthetic.cycles()
  assert.equal(cyc.length, 1)
  assert.deepEqual(cyc[0].items, ['bamboo', 'stick'])
  assert.equal(cyc[0].closed, true)
})

test('a requirement nobody can craft is reported as a deadlock', () => {
  const phases = JSON.parse(JSON.stringify(h.phases))
  phases.phases[1].requires = [{ stat: 'minecraft.crafted:minecraft.netherite_pickaxe', min: 1 }]
  const bad = new InfiniteHarvest({ phases })
  assert.ok(bad.checkProgression().some(p => p.requires === 'netherite_pickaxe'))
})

test('tool conditions: stone needs a pickaxe; silk-touch-only drops need enchanting', () => {
  const first = h.reach(0)
  assert.ok(!first.has('cobblestone') || first.get('cobblestone').via.tools)
  const e = h.entry('grass_block')
  assert.ok(e.sources.some(s => s.kind === 'block' && s.cond === 'silk_touch'))
})

test('encyclopedia entries carry sources, uses and how-to', () => {
  const e = h.entry('minecraft:bread')
  assert.equal(e.status, 'obtainable')
  assert.ok(e.sources.some(s => s.kind === 'recipe'))
  assert.ok(e.howTo.obtainable)
  assert.equal(h.entry('not_an_item'), null)
  assert.ok(h.search('pickaxe').length >= 6)
})
