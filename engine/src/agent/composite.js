// ZMF composite skills, built only from MindCraft skills.js primitives and legitimate mineflayer
// actions (walking, digging, placing, crafting, attacking). No commands, no packet tricks.
import { createRequire } from 'node:module'
import { skills, world } from '../mindcraftBridge.js'
const require = createRequire(import.meta.url)
const pf = require('mineflayer-pathfinder')
const { Vec3 } = require('vec3')

const WOODS = ['oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry', 'pale_oak']
const BUILD_BLOCKS = ['cobblestone', 'cobbled_deepslate', 'dirt', 'stone', 'deepslate', 'andesite', 'diorite', 'granite', 'sandstone', 'netherrack', ...WOODS.map(w => w + '_planks')]
const RAW_FOOD = { beef: 'cooked_beef', porkchop: 'cooked_porkchop', chicken: 'cooked_chicken', mutton: 'cooked_mutton', rabbit: 'cooked_rabbit', cod: 'cooked_cod', salmon: 'cooked_salmon', potato: 'baked_potato' }
const FOOD_ANIMALS = ['cow', 'pig', 'sheep', 'chicken', 'rabbit', 'mooshroom', 'goat']

const counts = bot => world.getInventoryCounts(bot)
const has = (bot, name, n = 1) => (counts(bot)[name] || 0) >= n
const aborted = s => s?.aborted

function logInInventory (bot) {
  const inv = counts(bot)
  return WOODS.find(w => (inv[w + '_log'] || 0) > 0) || null
}

export async function gatherWood (c, num) {
  const bot = c.bot
  const logs = WOODS.map(w => w + '_log').filter(n => bot.registry.blocksByName[n])
  const ids = logs.map(n => bot.registry.blocksByName[n].id)
  const found = bot.findBlock({ matching: ids, maxDistance: 64 })
  if (!found) { skills.log(bot, 'No trees within 64 blocks.'); return false }
  return skills.collectBlock(bot, found.name, num)
}

export async function craftWoodenTools (c) {
  const bot = c.bot
  let wood = logInInventory(bot)
  const planks = () => WOODS.reduce((n, w) => n + (counts(bot)[w + '_planks'] || 0), 0)
  if (!wood && planks() < 12) {
    if (!await gatherWood(c, 4)) return false
    wood = logInInventory(bot)
  }
  if (wood && planks() < 12) {
    const logs = counts(bot)[wood + '_log'] || 0
    await skills.craftRecipe(bot, wood + '_planks', Math.min(logs, 4))
  }
  const plankName = WOODS.map(w => w + '_planks').find(n => has(bot, n)) || 'oak_planks'
  if (!has(bot, 'crafting_table') && !world.getNearestBlock(bot, 'crafting_table', 16)) await skills.craftRecipe(bot, 'crafting_table', 1)
  if (!has(bot, 'stick', 4)) await skills.craftRecipe(bot, 'stick', 2)
  let ok = true
  if (!has(bot, 'wooden_pickaxe') && !has(bot, 'stone_pickaxe') && !has(bot, 'iron_pickaxe')) ok = await skills.craftRecipe(bot, 'wooden_pickaxe', 1) && ok
  if (!has(bot, 'wooden_axe') && !has(bot, 'stone_axe')) ok = await skills.craftRecipe(bot, 'wooden_axe', 1) && ok
  skills.log(bot, `Wooden tools ready (${plankName}).`)
  return ok
}

export async function upgradeToStoneTools (c) {
  const bot = c.bot
  if (!['wooden_pickaxe', 'stone_pickaxe', 'iron_pickaxe', 'diamond_pickaxe'].some(t => has(bot, t))) {
    if (!await craftWoodenTools(c)) return false
  }
  if (!has(bot, 'cobblestone', 8)) await skills.collectBlock(bot, 'stone', 8)
  if (!has(bot, 'stick', 6)) {
    const wood = logInInventory(bot)
    if (wood) await skills.craftRecipe(bot, wood + '_planks', 1)
    await skills.craftRecipe(bot, 'stick', 2)
  }
  let ok = true
  for (const tool of ['stone_pickaxe', 'stone_axe', 'stone_sword']) if (!has(bot, tool)) ok = await skills.craftRecipe(bot, tool, 1) && ok
  return ok
}

export async function getFood (c, signal) {
  const bot = c.bot
  const me = bot.entity.position
  const animal = Object.values(bot.entities)
    .filter(e => FOOD_ANIMALS.includes(e.name) && e.position.distanceTo(me) < 40 && !e.metadata?.[16])
    .sort((a, b) => a.position.distanceTo(me) - b.position.distanceTo(me))[0]
  if (animal) {
    await skills.attackEntity(bot, animal, true)
    if (aborted(signal)) return false
    await skills.pickupNearbyItems(bot)
    return true
  }
  const bush = world.getNearestBlock(bot, 'sweet_berry_bush', 32)
  if (bush) return skills.activateNearestBlock(bot, 'sweet_berry_bush')
  skills.log(bot, 'No food animals nearby; exploring to find some.')
  return explore(c, 48, signal)
}

export async function cookFood (c) {
  const bot = c.bot
  const inv = counts(bot)
  const raw = Object.keys(RAW_FOOD).find(n => (inv[n] || 0) > 0)
  if (!raw) { skills.log(bot, 'No raw food to cook.'); return false }
  return skills.smeltItem(bot, raw, Math.min(inv[raw], 8))
}

export async function explore (c, distance, signal) {
  const bot = c.bot
  const pos = bot.entity.position
  const dirs = [[1, 0], [1, 1], [0, 1], [-1, 1], [-1, 0], [-1, -1], [0, -1], [1, -1]]
  const visited = c.memory.exploredChunks()
  let best = null
  for (const [dx, dz] of dirs) {
    const tx = pos.x + dx * distance; const tz = pos.z + dz * distance
    const key = `${Math.floor(tx / 16)},${Math.floor(tz / 16)}`
    const score = (visited.has(key) ? 0 : 10) + Math.random() * 3
    if (!best || score > best.score) best = { tx, tz, score }
  }
  if (aborted(signal)) return false
  const ok = await skills.goToGoal(bot, new pf.goals.GoalNearXZ(Math.round(best.tx), Math.round(best.tz), 4))
  c.memory.noteExplored(bot.entity.position)
  return ok
}

export async function mineOre (c, ore, num) {
  const bot = c.bot
  const names = [`${ore}_ore`, `deepslate_${ore}_ore`].filter(n => bot.registry.blocksByName[n])
  if (ore === 'coal' || ore === 'copper') { /* any pickaxe */ } else if (!['stone_pickaxe', 'iron_pickaxe', 'diamond_pickaxe', 'netherite_pickaxe'].some(t => has(bot, t))) {
    skills.log(bot, `Need at least a stone pickaxe for ${ore}.`); return false
  }
  for (const n of names) {
    if (world.getNearestBlock(bot, n, 48)) return skills.collectBlock(bot, n, num)
  }
  skills.log(bot, `No ${ore} ore visible within 48 blocks. Try exploring caves or digging down.`)
  return false
}

function pickBuildBlock (bot, needed) {
  const inv = counts(bot)
  const sorted = BUILD_BLOCKS.filter(n => (inv[n] || 0) > 0).sort((a, b) => (inv[b] || 0) - (inv[a] || 0))
  const total = sorted.reduce((s, n) => s + inv[n], 0)
  return { block: sorted[0] || null, total }
}

async function placeList (c, positions, signal) {
  const bot = c.bot
  let placed = 0
  for (const p of positions) {
    if (aborted(signal)) break
    const existing = bot.blockAt(p)
    if (existing && existing.boundingBox === 'block') continue
    const { block } = pickBuildBlock(bot, 1)
    if (!block) { skills.log(bot, 'Ran out of building blocks.'); break }
    if (await skills.placeBlock(bot, block, p.x, p.y, p.z, 'bottom', true)) placed++
  }
  return placed
}

export async function buildShelter (c, size, signal) {
  const bot = c.bot
  const base = bot.entity.position.floored()
  const r = Math.floor(size / 2) + 1
  const walls = []; const roof = []
  for (let dy = 0; dy < 2; dy++) {
    for (let dx = -r; dx <= r; dx++) {
      for (let dz = -r; dz <= r; dz++) {
        if (Math.abs(dx) === r || Math.abs(dz) === r) walls.push(base.offset(dx, dy, dz))
      }
    }
  }
  for (let dx = -r; dx <= r; dx++) for (let dz = -r; dz <= r; dz++) roof.push(base.offset(dx, 2, dz))
  const need = walls.length + roof.length
  const { total } = pickBuildBlock(bot, need)
  if (total < need) {
    skills.log(bot, `Shelter needs about ${need} blocks, I have ${total}. Collecting dirt.`)
    await skills.collectBlock(bot, 'dirt', Math.min(64, need - total))
    await skills.goToPosition(bot, base.x + 0.5, base.y, base.z + 0.5, 0)
  }
  const placed = await placeList(c, walls.concat(roof), signal)
  c.memory.rememberPlace('shelter', bot.entity.position, { source: 'self-built' })
  skills.log(bot, `Placed ${placed} shelter blocks.`)
  return placed > 0
}

const DIRS = { north: new Vec3(0, 0, -1), south: new Vec3(0, 0, 1), east: new Vec3(1, 0, 0), west: new Vec3(-1, 0, 0) }

export async function buildWall (c, direction, length, height, signal) {
  const bot = c.bot
  const d = DIRS[direction]
  const side = new Vec3(d.z, 0, -d.x)
  const start = bot.entity.position.floored().plus(d.scaled(2))
  const list = []
  for (let h = 0; h < height; h++) for (let i = 0; i < length; i++) list.push(start.plus(side.scaled(i - Math.floor(length / 2))).offset(0, h, 0))
  return (await placeList(c, list, signal)) > 0
}

export async function buildFromPlan (c, planName, signal) {
  const plan = c.plans?.find(p => p.name.toLowerCase() === String(planName).toLowerCase())
  if (!plan) { skills.log(c.bot, `No building plan named "${planName}".`); return false }
  const origin = c.bot.entity.position.floored().offset(2, 0, 2)
  const blocks = plan.blocks.slice().sort((a, b) => a.y - b.y)
  let placed = 0
  for (const b of blocks) {
    if (aborted(signal)) break
    const p = origin.offset(b.x, b.y, b.z)
    const existing = c.bot.blockAt(p)
    if (existing?.name === b.block) continue
    if (!has(c.bot, b.block)) { skills.log(c.bot, `Plan needs ${b.block}; I have none.`); break }
    if (await skills.placeBlock(c.bot, b.block, p.x, p.y, p.z, 'bottom', true)) placed++
  }
  return placed > 0
}

const KEEP = /(_pickaxe|_axe|_sword|_shovel|_hoe|shield|bow|crossbow|arrow|torch|bed|helmet|chestplate|leggings|boots)$/
export async function organizeStorage (c) {
  const bot = c.bot
  if (!world.getNearestBlock(bot, 'chest', 16)) { skills.log(bot, 'No chest nearby.'); return false }
  const inv = counts(bot)
  const food = new Set(Object.keys(bot.registry.foodsByName || {}))
  let stored = 0
  for (const [name, n] of Object.entries(inv)) {
    if (KEEP.test(name) || food.has(name) || BUILD_BLOCKS.slice(0, 3).includes(name)) continue
    if (await skills.putInChest(bot, name, n)) stored++
  }
  return stored > 0
}
