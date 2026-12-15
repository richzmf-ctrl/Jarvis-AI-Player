// One Block Universe (V0.3.0) against the official Minecraft Java 26.4 dedicated server:
// the Moon dimension, lunar gravity and life support, and a StarTravel round trip.
//
//   ZMF_MC_SERVER_JAR=/path/server-26.4.jar ZMF_JAVA=/path/java25 ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node --test server/test/universe.real.test.mjs
//
// Real: the server, the datapack, terrain generation in the zmf:moon dimension, every block placed
// by the AI from its inventory, every craft (suits, propellant), the launch checks and fuel
// consumption, the dimension change, gravity attributes and oxygen scores.
// Fixtures (labelled): offline-mode clients; console `give` for raw materials (iron blocks,
// wool, gunpowder, coal blocks, copper grates) instead of hours of gathering; a glass platform at
// the One Block; Moon test access switched on with the datapack function made for that.
import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { createRequire } from 'node:module'
import { TestServer, freePort, ROOT } from './harness.mjs'
import { loadPhases, loadGarments, readJSON } from '../../engine/src/content/index.js'
import { craftCustom, zmfData } from '../../engine/src/oneblock/items.js'
import { installRecipeVariants } from '../../engine/src/harvest/recipeVariants.js'
import { makePlan } from '../../engine/src/build/planner.js'
import { PlanExecutor } from '../../engine/src/build/executor.js'
import { nearTable } from '../../engine/src/wardrobe/skills.js'
import { moonBlockFor } from '../tools/universe.mjs'
import { Colonies, verifyHabitat } from '../../engine/src/cosmos/colonies.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')
const { pathfinder } = require('mineflayer-pathfinder')
const { Vec3 } = require('vec3')

const JAR = process.env.ZMF_MC_SERVER_JAR
const DATAPACK = path.join(ROOT, 'server/dist/datapack/zmf_one_block_earth')
const REPORT = process.env.ZMF_REPORT_UNIVERSE || path.join(ROOT, 'reports/real-server-universe.json')
const skip = !JAR ? 'ZMF_MC_SERVER_JAR not set' : (!fs.existsSync(path.join(DATAPACK, 'data/zmf/dimension/moon.json')) ? 'datapack not built' : false)
const results = []
const record = (id, status, detail) => results.push({ id, status, detail })
const sleep = ms => new Promise(r => setTimeout(r, ms))
async function until (fn, ms = 15000, what = 'condition') { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

let server; let bot
const S = skip ? null : loadPhases().source
const moon = skip ? null : readJSON('cosmos/moon.json')
const give = (item, n) => server.cmd(`give Asher ${item} ${n}`, /Gave/)
const num = async (cmd, re) => Number((await server.query(cmd, re))[1])
const gravity = () => num('attribute Asher minecraft:gravity get', /is ([\d.]+)/)
const o2 = () => num('scoreboard players get Asher zmf.o2', /has (-?\d+)/)

before(async () => {
  if (skip) return
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-uni-'))
  server = new TestServer({ dir, jar: JAR, port: await freePort(), datapack: DATAPACK })
  server.prepare()
  await server.start()
  await server.cmd(`fill ${S.x - 6} ${S.y} ${S.z - 6} ${S.x + 6} ${S.y} ${S.z + 6} minecraft:glass replace minecraft:air`, /Successfully filled/)
  await server.cmd(`setblock ${S.x - 4} ${S.y + 1} ${S.z} minecraft:crafting_table`, /Changed the block/)
  bot = await new Promise((resolve, reject) => {
    const b = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: 'Asher', version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    b.loadPlugin(pathfinder); installRecipeVariants(b)
    b.once('spawn', () => resolve(b)); b.once('kicked', r => reject(new Error(JSON.stringify(r))))
  })
  await server.cmd(`tp Asher ${S.x + 3.5} ${S.y + 1} ${S.z + 3.5}`)
  await sleep(1500)
})
after(async () => {
  try { bot?.quit() } catch {}
  await sleep(500)
  if (server) await server.stop()
  if (!skip) { fs.mkdirSync(path.dirname(REPORT), { recursive: true }); fs.writeFileSync(REPORT, JSON.stringify({ minecraft: '26.4', protocol: 778, when: new Date().toISOString(), results }, null, 2)) }
})

// Pad: lodestone with eight iron blocks around it, built by the AI from its inventory.
const padLayout = { blocks: [[0, 0, 0, 'minecraft:lodestone'], ...[[1, 0], [-1, 0], [0, 1], [0, -1], [1, 1], [1, -1], [-1, 1], [-1, -1]].map(([x, z]) => [x, 0, z, 'minecraft:iron_block'])] }
// A level site on uneven ground: the lowest y above every column of the footprint, and
// support blocks (stone bricks from inventory) under each footprint cell down to the ground.
function levelSite (cx, cz, cells, fill = 'minecraft:stone_bricks') {
  const solid = (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.boundingBox === 'block'
  const top = (x, z) => { for (let y = 200; y > 0; y--) if (solid(x, y, z)) return y; return 0 }
  const y0 = Math.max(...cells.map(([x, z]) => top(cx + x, cz + z))) + 1
  const support = []
  for (const [x, z] of cells) for (let y = y0 - 1; y > top(cx + x, cz + z); y--) support.push([x, y - y0, z, fill])
  return { origin: { x: cx, y: y0, z: cz }, support }
}
async function buildAt (layout, origin) {
  const plan = makePlan(layout, origin, { isSolidAt: (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.boundingBox === 'block', existing: (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name })
  assert.equal(plan.unsupported.length, 0, 'every block has support')
  const r = await new PlanExecutor(bot).run(plan)
  assert.ok(r.done, JSON.stringify((r.failed || []).slice(0, 3)) + ' ' + (r.stopReason || ''))
  return r
}

test('the datapack with the Moon dimension loads on 26.4 without errors', { skip, timeout: 60000 }, async () => {
  assert.deepEqual(server.errors(), [])
  const dims = await server.query('execute in zmf:moon run time query gametime', /The game time is (\d+)|Unknown|Invalid/)
  assert.ok(dims[1] != null, 'zmf:moon dimension exists')
  record('U0.datapack', 'passed', 'Datapack (dimension type, biome, noise settings, dimension zmf:moon, StarTravel functions) loaded with no errors or warnings.')
})

test('launch is refused before spaceflight is researched; test access enables it', { skip, timeout: 60000 }, async () => {
  const refused = new Promise(resolve => bot.on('messagestr', m => { if (/not researched/.test(m)) resolve(m) }))
  bot.chat('/trigger zmf.launch set 1')
  assert.match(await Promise.race([refused, sleep(5000).then(() => 'none')]), /not researched/)
  // A refused request must not start a countdown (regression: a refusal once counted as success).
  await sleep(500)
  const flight = await server.query('scoreboard players get Asher zmf.flight', /has (\d+)|Can't get value/)
  assert.ok(!flight[1] || flight[1] === '0', `no countdown after a refusal (zmf.flight ${flight[1]})`)
  await server.cmd('function zmf:universe/enable_test_access', /Running function|Moon test access/)
  record('U1.gating', 'passed', 'Palaeolithic: the launch request was refused by the server (spaceflight unlocks in the Advanced Automation Age); Moon test access turned on with zmf:universe/enable_test_access.')
})

test('StarTravel: the AI builds a pad, crafts suits and propellant, launches and lands on the Moon', { skip, timeout: 300000 }, async () => {
  const padOrigin = { x: S.x + 3, y: S.y + 1, z: S.z - 3 }
  await give('minecraft:iron_block', 8); await give('minecraft:lodestone', 1)
  await sleep(500)
  await buildAt(padLayout, padOrigin)
  // Space suit: four garments crafted from the datapack recipes (white wool + iron ingot).
  const suit = loadGarments().garments.filter(g => g.collection === 'space_suits' && /^Space Suit/.test(g.name))
  assert.equal(suit.length, 4)
  const need = {}
  for (const g of suit) for (const ch of g.recipe.shape.join('')) if (ch !== ' ') need[g.recipe.key[ch]] = (need[g.recipe.key[ch]] || 0) + 1
  for (const [it, n] of Object.entries(need)) await give(it, n)
  await give('minecraft:gunpowder', 20); await give('minecraft:coal_block', 10)
  await sleep(800)
  const table = await nearTable(bot)
  if (process.env.ZMF_DEBUG) console.log('TABLE', table?.position, table?.name, 'BOT', bot.entity.position, bot.currentWindow?.type)
  for (const g of suit) { const m = await craftCustom(bot, g.recipe, table); assert.equal(m.zmf?.collection, 'space_suits') }
  const prop = { shape: ['GCG'], key: { G: 'minecraft:gunpowder', C: 'minecraft:coal_block' } }
  for (let i = 0; i < 10; i++) await craftCustom(bot, prop, table)
  const fuel = () => bot.inventory.items().filter(i => zmfData(i)?.fuel === 'propellant').reduce((n, i) => n + i.count, 0)
  assert.equal(fuel(), 20)
  for (const it of bot.inventory.items().filter(i => zmfData(i)?.collection === 'space_suits')) {
    const dest = { leather_helmet: 'head', leather_chestplate: 'torso', leather_leggings: 'legs', leather_boots: 'feet' }[it.name]
    await bot.equip(it, dest)
  }
  // Stand on the lodestone and request the launch.
  const { goals } = require('mineflayer-pathfinder')
  await bot.pathfinder.goto(new goals.GoalBlock(padOrigin.x, padOrigin.y + 1, padOrigin.z)).catch(e => { throw new Error('walking onto the pad: ' + e.message + ' at ' + bot.entity.position + ' ' + bot.game.dimension + ' on ' + bot.blockAt(bot.entity.position.offset(0, -1, 0))?.name) })
  const landed = new Promise(resolve => bot.on('respawn', () => { if (/moon|lunar/.test(bot.game.dimension)) resolve(true) }))
  bot.chat('/trigger zmf.launch set 1')
  assert.ok(await Promise.race([landed, sleep(40000).then(() => false)]), 'arrived in zmf:moon')
  await until(() => bot.entity.onGround, 30000, 'touchdown')
  await sleep(1500)
  assert.equal(fuel(), 4, 'the launch used 16 propellant')
  assert.equal(await num('scoreboard players get Asher zmf.landings', /has (\d+)/), 1)
  const L = moonBlockFor(moon.landingSites[0])
  const p = bot.entity.position
  assert.ok(Math.abs(p.x - L.x) < 12 && Math.abs(p.z - L.z) < 12, `landed at ${p} near ${JSON.stringify(L)}`)
  record('15.startravel-launch', 'passed', `Asher built a launch pad (lodestone + 8 iron blocks, placed from inventory, server-confirmed), crafted a 4-piece space suit and 20 propellant, launched with /trigger zmf.launch; the server took 16 propellant and moved Asher to zmf:moon at ${p.x.toFixed(1)}, ${p.y.toFixed(1)}, ${p.z.toFixed(1)}.`)
  record('14.coordinates', 'passed', `Landing at ${moon.landingSites[0].name} (${moon.landingSites[0].lat}° N, ${moon.landingSites[0].lon}° E) maps to block ${L.x}, ${L.z} with R = 1737.4 km (NASA Moon fact sheet) at 1 block = 1 m; the bot landed within 12 blocks of it. Checked against the source values in content/cosmos/moon.json, not against JPL Horizons (host not reachable here).`)
})

test('the Moon: modelled natural terrain, lunar gravity and oxygen', { skip, timeout: 120000 }, async () => {
  // Terrain: sample the loaded columns around the landing site; only natural lunar blocks.
  const natural = new Set(['air', 'light_gray_concrete_powder', 'gray_concrete_powder', 'tuff', 'basalt', 'bedrock'])
  const seen = {}
  const c = bot.entity.position.floored()
  for (let dx = -12; dx <= 12; dx += 3) for (let dz = -12; dz <= 12; dz += 3) for (let y = 0; y < 256; y += 2) { const b = bot.blockAt(c.offset(dx, y - c.y, dz)); if (b) seen[b.name] = (seen[b.name] || 0) + 1 }
  const foreign = Object.keys(seen).filter(n => !natural.has(n))
  assert.deepEqual(foreign, [], 'no human-built or foreign blocks on the fresh Moon')
  assert.ok(seen.light_gray_concrete_powder || seen.gray_concrete_powder, 'regolith surface present')
  record('13.lunar-region', 'passed', `Moon region generated on demand by the server (Class C modelled terrain): block sample ${JSON.stringify(seen)}; no structures or human-built blocks.`)
  const gv = await gravity()
  assert.ok(Math.abs(gv - 0.08 * moon.gameplay.gravityMultiplier) < 0.001, `gravity ${gv}`)
  const a = await o2(); await sleep(4000); const b = await o2()
  assert.ok(a - b >= 2 && a - b <= 6, `suit drains slowly: ${a} → ${b}`)
  await bot.unequip('head'); await sleep(3200)
  const c2 = await o2()
  assert.ok(b - c2 >= 40, `no helmet drains fast: ${b} → ${c2}`)
  record('LS.gravity-oxygen', 'passed', `Gravity attribute ${gv} (= 0.08 × ${moon.gameplay.gravityMultiplier}); oxygen ${a} → ${b} in 4 s with the suit, ${b} → ${c2} in ~3 s without the helmet (server scores).`)
})

test('a habitat built from the AI\'s own materials refills oxygen; the AI returns to Earth', { skip, timeout: 240000 }, async () => {
  const me = bot.entity.position.floored()
  // Habitat: copper-grate air vent floor at the centre, stone-brick floor, glass pillars and roof.
  const cells3 = []; for (let x = -1; x <= 1; x++) for (let z = -1; z <= 1; z++) cells3.push([x, z])
  const site = levelSite(me.x + 4, me.z, cells3)
  const origin = site.origin
  const H = { blocks: [...site.support] }
  for (const [x, z] of cells3) H.blocks.push([x, 0, z, x === 0 && z === 0 ? 'minecraft:copper_grate' : 'minecraft:stone_bricks'])
  for (const [x, z] of [[-1, -1], [-1, 1], [1, -1], [1, 1]]) for (let y = 1; y <= 2; y++) H.blocks.push([x, y, z, 'minecraft:glass'])
  for (const [x, z] of cells3) H.blocks.push([x, 3, z, 'minecraft:glass'])
  await give('minecraft:copper_grate', 1); await give('minecraft:stone_bricks', 40); await give('minecraft:glass', 20)
  await sleep(600)
  const r = await buildAt(H, origin)
  // The helmet stays off (taken off in the previous test) to show the habitat's air alone.
  const { goals } = require('mineflayer-pathfinder')
  await bot.pathfinder.goto(new goals.GoalBlock(origin.x, origin.y + 1, origin.z))
  const a = await o2(); await sleep(3200); const b = await o2()
  assert.ok(b > a || b === moon.gameplay.oxygen.max, `habitat refills: ${a} → ${b}`)
  record('16.habitat', 'passed', `Asher built a habitat (${r.stats.placed} blocks from inventory: copper-grate vent, stone-brick floor, glass pillars and roof; server-confirmed); standing on the vent without a helmet, oxygen rose ${a} → ${b}.`)

  // Colony stages from server evidence only: the landing score, then the habitat as Asher sees it.
  const colonies = new Colonies()
  const col = colonies.found({ body: 'moon', name: 'Tranquility Base', site: origin, by: 'Zachary' })
  assert.equal(col.stage, 'planned')
  assert.throws(() => colonies.recordLanding(col.id, { player: 'Kai', score: 0 }), /no landing recorded/)
  const score = await num('scoreboard players get Asher zmf.landings', /has (-?\d+)/)
  assert.equal(colonies.recordLanding(col.id, { player: 'Asher', score, source: 'server scoreboard zmf.landings' }).to, 'landed')
  const open = verifyHabitat(bot, { ...origin, y: origin.y + 5 })
  assert.equal(open.ok, false)
  const hab = verifyHabitat(bot, origin)
  assert.equal(hab.ok, true, JSON.stringify(hab))
  const adv = colonies.recordHabitat(col.id, hab)
  assert.equal(adv.to, 'habitat')
  assert.equal(adv.next.id, 'settlement', 'a settlement needs three landed founders: one is not enough')
  record('colony.stages', 'passed', `Tranquility Base: planned → landed (server score zmf.landings = ${score}) → habitat (vent ${hab.vent}, roof ${hab.roofCells}/9, ${hab.supports} supports, seen by ${hab.checkedBy} in ${hab.dimension}); settlement withheld (1 of 3 founders landed).`)

  // Return: a second pad on the Moon, carried propellant (4), suit back on.
  await give('minecraft:iron_block', 8); await give('minecraft:lodestone', 1)
  await sleep(600)
  const padSite = levelSite(origin.x - 6, origin.z, cells3)
  const pad = padSite.origin
  const padUnder = { blocks: [...padSite.support, ...padLayout.blocks] }
  await give('minecraft:stone_bricks', 40); await sleep(400)
  await buildAt(padUnder, pad)
  await bot.equip(bot.inventory.items().find(i => i.name === 'leather_helmet' && zmfData(i)?.collection === 'space_suits'), 'head')
  await bot.pathfinder.goto(new goals.GoalBlock(pad.x, pad.y + 1, pad.z))
  const home = new Promise(resolve => bot.on('respawn', () => { if (/overworld/.test(bot.game.dimension)) resolve(true) }))
  bot.chat('/trigger zmf.launch set 2')
  assert.ok(await Promise.race([home, sleep(40000).then(() => false)]), 'back in the overworld')
  await sleep(2000)
  assert.ok(Math.abs(await gravity() - 0.08) < 1e-6, 'Earth gravity restored')
  assert.equal(bot.inventory.items().filter(i => zmfData(i)?.fuel === 'propellant').length, 0, 'the return used the last 4 propellant')
  record('15.startravel-return', 'passed', 'Asher built a second pad on the Moon from carried materials and launched home with the last 4 propellant; the server moved Asher to the overworld One Block and restored normal gravity.')
})
