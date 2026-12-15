// Integration tests against the official Minecraft Java 26.4 dedicated server.
//
//   ZMF_MC_SERVER_JAR=/path/server-26.4.jar ZMF_JAVA=/path/java25 ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node --test server/test/oneblock.real.test.mjs
//
// What is real here: the server, its world, the ZMF datapack, the network protocol (26.4 / 778),
// and every block, item, recipe and inventory change (the server decides all of them).
// Test fixtures, labelled where used: bots join an offline-mode server on 127.0.0.1 (no Microsoft
// accounts exist in CI), and a few steps use console commands (`give`, `scoreboard players set`,
// `function zmf:era/advance_to`) to set up a precondition quickly instead of playing for hours.
import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { createRequire } from 'node:module'
import { TestServer, freePort, ROOT } from './harness.mjs'
import { loadGarments, loadCurrencies, loadPhases } from '../../engine/src/content/index.js'
import { zmfData, walletFromInventory, craftCustom } from '../../engine/src/oneblock/items.js'
import { makePlan } from '../../engine/src/build/planner.js'
import { PlanExecutor, verifyProduction } from '../../engine/src/build/executor.js'
import { readJSON } from '../../engine/src/content/index.js'
import { installRecipeVariants } from '../../engine/src/harvest/recipeVariants.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')
const { pathfinder } = require('mineflayer-pathfinder')
const { Vec3 } = require('vec3')

const JAR = process.env.ZMF_MC_SERVER_JAR
const DATAPACK = path.join(ROOT, 'server/dist/datapack/zmf_one_block_earth')
const REPORT = process.env.ZMF_REPORT || path.join(ROOT, 'reports/real-server-tests.json')
const skip = !JAR ? 'ZMF_MC_SERVER_JAR not set' : (!fs.existsSync(DATAPACK) ? 'datapack not built (node server/tools/build-datapack.mjs)' : false)
const NAMES = ['Asher', 'Kai', 'Rowan', 'Theo', 'Jasper']
const phases = skip ? null : loadPhases()
const S = phases?.source
const results = []
const record = (id, status, detail) => { results.push({ id, status, detail }); }

let server
const bots = {}
const sleep = ms => new Promise(r => setTimeout(r, ms))
async function until (fn, ms = 15000, what = 'condition') { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

function join (name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: name, version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    const t = setTimeout(() => reject(new Error(name + ' did not spawn')), 60000)
    bot.loadPlugin(pathfinder)
    installRecipeVariants(bot) // the engine's fix for missing minecraft-data recipe variants
    bot.once('spawn', () => { clearTimeout(t); resolve(bot) })
    bot.once('kicked', r => { clearTimeout(t); reject(new Error(name + ' kicked: ' + JSON.stringify(r))) })
    bot.on('error', e => { if (!bot.entity) { clearTimeout(t); reject(e) } })
  })
}
const sourcePos = () => new Vec3(S.x, S.y, S.z)
// Uses the crafting table east of the source block; places one there (fixture item) if missing.
async function ensureTable (bot) {
  const at = sourcePos().offset(1, 0, 0)
  if (bot.blockAt(at)?.name === 'crafting_table') return bot.blockAt(at)
  await server.cmd(`give ${bot.username} minecraft:crafting_table 1`, /Gave/)
  await until(() => bot.inventory.count(bot.registry.itemsByName.crafting_table.id) >= 1, 5000, 'table item')
  await bot.equip(bot.registry.itemsByName.crafting_table.id, 'hand')
  await bot.placeBlock(bot.blockAt(sourcePos()), new Vec3(1, 0, 0))
  return until(() => { const b = bot.blockAt(at); return b?.name === 'crafting_table' && b }, 5000, 'table placed')
}
// Crafts a vanilla item and waits for the server to put it in the inventory (retries once).
async function craftVanilla (bot, name, table = null) {
  const id = bot.registry.itemsByName[name].id
  const inv = () => bot.inventory.items().map(i => `${i.name}x${i.count}`).join(' ')
  const r = await until(() => bot.recipesFor(id, null, 1, table)[0], 4000, `a usable recipe for ${name}`).catch(e => { throw new Error(`${e.message}; inventory: ${inv()}`) })
  const before = bot.inventory.count(id)
  for (let attempt = 1; ; attempt++) {
    await bot.craft(r, 1, table).catch(e => { if (attempt >= 2) throw e })
    if (await until(() => bot.inventory.count(id) > before, 4000, name).then(() => true, () => false)) return
    if (attempt >= 2) throw new Error(`crafting ${name} produced nothing`)
    await sleep(500)
  }
}
const countCmd = async (cmd) => Number((await server.query(cmd, /Found (\d+) matching item|No items were found|did not match/)).at(1) || 0)

before(async () => {
  if (skip) return
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-mc-'))
  server = new TestServer({ dir, jar: JAR, port: await freePort(), datapack: DATAPACK })
  server.prepare()
  await server.start()
})
after(async () => {
  for (const b of Object.values(bots)) try { b.quit() } catch {}
  await sleep(500)
  if (server) await server.stop()
  if (!skip) {
    fs.mkdirSync(path.dirname(REPORT), { recursive: true })
    fs.writeFileSync(REPORT, JSON.stringify({ minecraft: '26.4', protocol: 778, when: new Date().toISOString(), results }, null, 2))
  }
})

test('datapack loads on the real 26.4 server without errors and builds only the source block', { skip }, async () => {
  const dp = await server.query('datapack list enabled', /enabled: (.*)/)
  assert.match(dp[1], /zmf_one_block_earth/)
  assert.deepEqual(server.errors(), [], 'server logged errors/warnings')
  const init = await server.query('scoreboard players get #init zmf.state', /has (\d+)/)
  assert.equal(init[1], '1')
  const rule = await server.query('gamerule limited_crafting', /currently set to:? (\w+)/)
  assert.equal(rule[1], 'true')
  // Void world: nothing but the source block around spawn.
  const solid = await server.query(`execute store result score #n zmf.tmp run fill ${S.x - 8} ${S.y - 8} ${S.z - 8} ${S.x + 8} ${S.y + 8} ${S.z + 8} minecraft:air replace #minecraft:logs`, /Successfully filled (\d+)|No blocks were filled|could not/)
  assert.ok(!solid[1] || solid[1] === '0', 'unexpected logs found near spawn')
  record('B.void-world', 'passed', 'Void world with only the source block; datapack loaded with no errors.')
})

test('five players join the real 26.4 server and keep independent state', { skip, timeout: 120000 }, async () => {
  for (const n of NAMES) { bots[n] = await join(n); await sleep(400) }
  for (const n of NAMES) {
    const b = bots[n]
    assert.equal(b.game.gameMode, 'survival')
    assert.ok(Math.abs(b.entity.position.y - (S.y + 1)) < 2, `${n} spawned at y=${b.entity.position.y}`)
  }
  const list = await server.query('list', /There are (\d+) of a max/)
  assert.equal(list[1], '5')
  // Chat is relayed between real clients by the server.
  const heard = new Promise(resolve => bots.Kai.on('chat', (u, m) => { if (u === 'Asher' && /plan/.test(m)) resolve(m) }))
  bots.Asher.chat('Kai, the plan is a tree farm first.')
  assert.match(await heard, /tree farm/)
  record('C.five-clients', 'passed', 'Five clients joined (offline-mode test server), spawned at the source block, chat relayed.')
})

test('the source block regenerates server-side; drops and phase counter are real', { skip, timeout: 240000 }, async () => {
  const bot = bots.Asher
  const seen = []
  for (let i = 0; i < 12; i++) {
    const blk = bot.blockAt(sourcePos())
    assert.ok(blk && blk.name !== 'air', 'source block missing')
    seen.push(blk.name)
    await bot.dig(blk, true)
    await until(() => { const b = bot.blockAt(sourcePos()); return b && b.name !== 'air' }, 5000, 'block regenerated')
  }
  const expected = phases.opening.slice(0, 12).map(b => b.startsWith('chest:') ? 'chest' : b.replace('minecraft:', ''))
  assert.deepEqual(seen, expected, 'opening sequence (server-placed blocks, in order)')
  const breaks = await server.query('scoreboard players get #breaks zmf.state', /has (\d+)/)
  assert.equal(Number(breaks[1]), 12)
  await sleep(1500)
  const logs = bot.inventory.items().filter(i => /_log$/.test(i.name)).reduce((n, i) => n + i.count, 0)
  assert.ok(logs >= 3, `picked up ${logs} logs`)
  record('B.regenerating-block', 'passed', `12 breaks, block regenerated each time, ${logs} logs collected; server counter = ${breaks[1]}.`)
})

test('survival crafting works under limited_crafting (vanilla recipes unlock normally)', { skip, timeout: 120000 }, async () => {
  const bot = bots.Asher
  const id = n => bot.registry.itemsByName[n].id
  const craftItem = async (name, table = null) => {
    const r = await until(() => bot.recipesFor(id(name), null, 1, table)[0], 4000, `a usable recipe for ${name}`)
    const before = bot.inventory.count(id(name))
    for (let attempt = 1; ; attempt++) {
      // mineflayer's craft() predicts the result locally; the inventory count is the server's answer.
      await bot.craft(r, 1, table).catch(e => { if (attempt >= 2) throw e })
      const ok = await until(() => bot.inventory.count(id(name)) > before, 4000, name).then(() => true, () => false)
      if (ok) break
      if (attempt >= 2) throw new Error(`crafting ${name} produced nothing; inventory: ${bot.inventory.items().map(i => i.name + 'x' + i.count).join(' ')}`)
      await sleep(500)
    }
  }
  const plankName = bot.inventory.items().find(i => /_log$/.test(i.name)).name.replace('_log', '_planks')
  await craftItem(plankName); await craftItem(plankName); await craftItem(plankName) // 12 planks: table 4, sticks 2, pickaxe 3
  await craftItem('crafting_table')
  await craftItem('stick')
  // Place the table on the side of the source block, then make a wooden pickaxe at it.
  await bot.equip(id('crafting_table'), 'hand')
  await bot.placeBlock(bot.blockAt(sourcePos()), new Vec3(1, 0, 0))
  const tableBlock = await until(() => { const b = bot.blockAt(sourcePos().offset(1, 0, 0)); return b?.name === 'crafting_table' && b }, 5000, 'table placed')
  await craftItem('wooden_pickaxe', tableBlock)
  // Tool durability is consumed by the server when mining (leaves, then a log, from the regenerating block).
  await bot.equip(id('wooden_pickaxe'), 'hand')
  const mined = []
  for (let i = 0; i < 2; i++) {
    const blk = bot.blockAt(sourcePos()); mined.push(blk.name)
    await bot.dig(blk, true)
    await until(() => { const b = bot.blockAt(sourcePos()); return b && b.name !== 'air' }, 5000, 'block regenerated')
  }
  await sleep(500)
  // The server's own view of the held item: damage component of at least 1.
  const dmg = await server.query('execute if items entity Asher weapon.mainhand minecraft:wooden_pickaxe[minecraft:damage~{damage:{min:1}}]', /Test passed|Test failed|Unknown|Incorrect/)
  const used = bot.heldItem?.durabilityUsed ?? 0
  assert.match(dmg[0], /Test passed/, `server reports an undamaged pickaxe after mining ${mined.join(', ')} (client sees ${used})`)
  record('D.craft-tools', 'passed', `Crafted planks, a crafting table, sticks and a wooden pickaxe under limited_crafting; mining ${mined.join(' and ')} with it damaged the pickaxe on the server (client view: ${used} used).`)
})

test('void rescue returns a falling player to the source block', { skip, timeout: 60000 }, async () => {
  const bot = bots.Rowan
  bot.setControlState('forward', true)
  bot.setControlState('sprint', true)
  await until(() => bot.entity.position.y < S.y - 5, 10000, 'fell off')
  bot.clearControlStates()
  await until(() => bot.entity.position.y > S.y, 20000, 'rescued')
  const r = await server.query('scoreboard players get Rowan zmf.rescues', /has (\d+)/)
  assert.ok(Number(r[1]) >= 1)
  record('B.void-rescue', 'passed', 'A falling player was returned to the source block by the server.')
})

test('phase progression is server-side and requirement-gated', { skip, timeout: 120000 }, async () => {
  const bot = bots.Asher
  // Fixture: jump the counter to just before phase 2 instead of breaking 60 blocks by hand.
  await server.cmd(`scoreboard players set #breaks zmf.state ${phases.phases[1].at - 1}`, /Set \[zmf\.state\] for/)
  await bot.dig(bot.blockAt(sourcePos()), true)
  await until(async () => (await server.query('scoreboard players get #phase zmf.state', /has (\d+)/))[1] === '1', 5000, 'phase 1')
  // Phase 3 requires a crafted wooden hoe: with the counter high enough but no hoe, it must not advance.
  await server.cmd(`scoreboard players set #breaks zmf.state ${phases.phases[2].at + 5}`, /Set \[zmf\.state\] for/)
  await bot.dig(bot.blockAt(sourcePos()), true)
  await sleep(500)
  assert.equal((await server.query('scoreboard players get #phase zmf.state', /has (\d+)/))[1], '1', 'advanced without a hoe')
  record('B.phases', 'passed', 'Phase 1→2 by block count; phase 3 held back until its crafting requirement (wooden hoe) is met.')
})

test('historical progression: the age advances from real crafting stats and gates recipes', { skip, timeout: 120000 }, async () => {
  const { garments } = loadGarments()
  const bot = bots.Jasper
  const age = async () => Number((await server.query('scoreboard players get #age zmf.state', /has (\d+)/))[1])
  assert.equal(await age(), 0, 'not in the Paleolithic at the start')
  // Mesolithic milestones (server statistics): a crafted wooden pickaxe (Asher, test D) and a crafted campfire.
  // Fixture materials for the campfire: 3 logs, 3 sticks, 1 charcoal.
  await server.cmd('give Jasper minecraft:oak_log 3', /Gave/); await server.cmd('give Jasper minecraft:stick 3', /Gave/); await server.cmd('give Jasper minecraft:charcoal 1', /Gave/)
  await until(() => bot.inventory.count(bot.registry.itemsByName.charcoal.id) >= 1, 5000, 'campfire materials')
  const table = await ensureTable(bot)
  await sleep(300)
  assert.equal(await age(), 0, 'advanced before the campfire existed')
  await craftVanilla(bot, 'campfire', table)
  // The datapack checks milestones every 100 ticks (5 s).
  await until(async () => (await age()) === 1, 15000, 'Mesolithic age').catch(async e => {
    const q = async (who, obj) => (await server.query(`scoreboard players get ${who} ${obj}`, /has (\d+)|Can't get value|Unknown/))[0]
    throw new Error(`${e.message}; Asher m0_1_0: ${await q('Asher', 'zmf.m0_1_0')}; Jasper m0_1_1: ${await q('Jasper', 'zmf.m0_1_1')}`)
  })
  const stage = await server.query('data get storage zmf:state age.name', /"([^"]+)"/)
  assert.equal(stage[1], 'Mesolithic Age')
  // Recipes now: a Mesolithic garment is craftable, a Regency one is not.
  const cloak = garments.find(x => x.id === 'prehistoric.hide_cloak')
  const coat = garments.find(x => x.id === 'regency.tailcoat.blue')
  for (const [k, v] of Object.entries(cloak.recipe.key)) await server.cmd(`give Jasper ${v} ${cloak.recipe.shape.join('').split(k).length - 1}`, /Gave/)
  for (const [k, v] of Object.entries(coat.recipe.key)) await server.cmd(`give Jasper ${v} ${coat.recipe.shape.join('').split(k).length - 1}`, /Gave/)
  await sleep(800)
  const made = await craftCustom(bot, cloak.recipe, table)
  assert.equal(made.zmf?.garment, cloak.id)
  const lockedLater = await craftCustom(bot, coat.recipe, table).then(() => false, e => /server to produce/.test(e.message))
  assert.equal(lockedLater, true, 'a Regency garment was craftable in the Mesolithic')
  record('H.historical-progression', 'passed', 'Paleolithic → Mesolithic happened on the server only after the milestone statistics were real (wooden pickaxe crafted in test D, campfire crafted here); the Mesolithic hide cloak crafted, the Regency tailcoat was refused. Fixture: campfire and garment materials given by console.')
})

test('clothing: era-gated recipe, real crafting, wearing, and sync to other clients', { skip, timeout: 120000 }, async () => {
  const { garments } = loadGarments()
  const g = garments.find(x => x.id === 'regency.tailcoat.blue')
  const bot = bots.Kai
  // Fixture materials (stand-ins for wool from the sheep farm and a feather from chickens).
  await server.cmd(`give Kai ${g.recipe.key.A} 16`, /Gave/)
  await server.cmd(`give Kai ${g.recipe.key.M} 2`, /Gave/)
  await until(() => bot.inventory.count(bot.registry.itemsByName[g.recipe.key.A.slice(10)].id) >= 16, 5000, 'materials')
  const tableBlock = await ensureTable(bot)
  // Paleolithic: the Regency recipe is locked, so the server produces nothing.
  const locked = await craftCustom(bot, g.recipe, tableBlock).then(() => false, e => /server to produce/.test(e.message))
  assert.equal(locked, true, 'crafted a Regency garment in the Paleolithic')
  // Fixture: move civilization to the Regency age (normally earned through milestones).
  await server.cmd('function zmf:era/advance_to {track:"regency",index:2,name:"Regency Era"}', /Running function/)
  await sleep(500)
  const made = await craftCustom(bot, g.recipe, tableBlock)
  assert.equal(made.zmf?.garment, g.id)
  const coat = await until(() => bot.inventory.items().find(i => zmfData(i)?.garment === g.id), 5000, 'tailcoat in inventory')
  await bot.equip(coat, 'torso')
  await sleep(500)
  const worn = await server.query(`execute if items entity Kai armor.chest minecraft:leather_chestplate[minecraft:custom_data~{zmf:{garment:"${g.id}"}}] run say WORN-OK`, /WORN-OK|Test failed|did not|Unknown|Incorrect/)
  assert.match(worn[0], /WORN-OK/)
  // Another client sees Kai's chest equipment through the server.
  const other = await until(() => { const e = bots.Asher.players.Kai?.entity; return e?.equipment?.find(x => x?.name === 'leather_chestplate') }, 8000, 'equipment sync')
  record('I.clothing', 'passed', `"${g.name}" could not be crafted while its age was locked, was crafted after the Regency age unlocked it, was worn (server confirmed) and another client saw it as ${other.name}.`)
})

test('economy: coins are minted from real metal and transfers conserve currency', { skip, timeout: 120000 }, async () => {
  const theo = bots.Theo; const jasper = bots.Jasper
  await server.cmd('function zmf:era/advance_to {track:"ancient_rome",index:5,name:"Ancient Rome"}', /Running function/)
  const cur = loadCurrencies()
  const rome = cur.byId.get('denarius')
  await server.cmd('give Theo minecraft:copper_nugget 6', /Gave/) // fixture: copper from the stone phase
  await server.cmd(`give Theo ${rome.stamp} 3`, /Gave/) // fixture: the currency's stamp item
  await until(() => theo.inventory.count(theo.registry.itemsByName.copper_nugget.id) >= 6, 5000, 'nuggets')
  const table = await ensureTable(theo)
  const mint = u => ({ shape: cur.mintShapes.byCount[String(u.nuggets)], key: { S: rome.stamp, N: u.item } })
  const as = rome.units.find(u => u.id === 'as'); const sest = rome.units.find(u => u.id === 'sestertius')
  await craftCustom(theo, mint(as), table); await craftCustom(theo, mint(as), table); await craftCustom(theo, mint(sest), table)
  await sleep(500)
  const w = walletFromInventory(theo.inventory.items()).denarius
  assert.equal(w?.minor, 2 * as.value + sest.value, 'wallet value')
  const sel = '[minecraft:custom_data~{zmf:{currency:"denarius"}}]'
  const total0 = await countCmd(`clear Theo minecraft:copper_nugget${sel} 0`)
  assert.equal(total0, 3)
  // Minting more than the metal allows is impossible: no nuggets left, so no coin.
  const broke = await craftCustom(theo, mint(as), table).then(() => false, e => /missing ingredient/.test(e.message))
  assert.equal(broke, true)
  // Theo pays Jasper through a chest: deposit, then Jasper withdraws. Every click is validated by the server.
  await server.cmd('give Theo minecraft:chest 1', /Gave/)
  await until(() => theo.inventory.count(theo.registry.itemsByName.chest.id) >= 1, 5000, 'chest')
  await theo.equip(theo.registry.itemsByName.chest.id, 'hand')
  await theo.placeBlock(theo.blockAt(sourcePos()), new Vec3(0, 0, -1))
  const chestBlock = await until(() => { const b = theo.blockAt(sourcePos().offset(0, 0, -1)); return b?.name === 'chest' && b }, 5000, 'chest placed')
  let box = await theo.openContainer(chestBlock)
  for (const it of theo.inventory.items().filter(i => zmfData(i)?.currency === 'denarius')) await box.deposit(it.type, null, it.count, it.nbt)
  box.close()
  await sleep(500)
  box = await jasper.openContainer(jasper.blockAt(chestBlock.position))
  for (const it of box.containerItems()) await box.withdraw(it.type, null, it.count, it.nbt)
  box.close()
  await until(() => walletFromInventory(jasper.inventory.items()).denarius?.minor === w.minor, 15000, 'coins received')
  const theoAfter = await countCmd(`clear Theo minecraft:copper_nugget${sel} 0`)
  const jasperAfter = await countCmd(`clear Jasper minecraft:copper_nugget${sel} 0`)
  assert.equal(theoAfter, 0); assert.equal(jasperAfter, 3)
  record('J.economy', 'passed', `Minted ${w.minor} as of Roman coin from 6 copper nuggets and 3 stamps; a further coin was refused for lack of metal; paid to another player through a chest; server counts ${total0} → 0 and ${jasperAfter} (conserved).`)
})

test('renewable farms: built from inventory by the bot, then verified by real output', { skip, timeout: 400000 }, async () => {
  const bot = bots.Rowan
  const farms = Object.fromEntries(readJSON('farms/farms.json').farms.map(f => [f.id, f]))
  const solidAt = (x, y, z) => { const b = bot.blockAt(new Vec3(x, y, z)); return !!b && b.boundingBox === 'block' }
  const existing = (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name
  const give = async (item, n) => { await server.cmd(`give Rowan ${item} ${n}`, /Gave/) }
  const summary = []
  // Fixture materials: what the gathering stage would have collected (counts = the plan's bill).
  async function build (id, origin, extra = []) {
    const plan = makePlan(farms[id].layout, origin, { isSolidAt: solidAt, existing })
    assert.equal(plan.unsupported.length, 0, `${id}: unsupported blocks`)
    for (const [item, n] of [...Object.entries(plan.materials), ...extra]) await give(item, n)
    await sleep(800)
    const before = Object.fromEntries(Object.keys(plan.materials).map(i => [i, bot.inventory.count(bot.registry.itemsByName[i.slice(10)].id)]))
    const res = await new PlanExecutor(bot).run(plan)
    assert.ok(res.done, `${id}: ${res.stopReason || JSON.stringify(res.failed?.slice(0, 3))}`)
    await sleep(1500) // let the server's last inventory updates arrive before comparing counts
    for (const [item, n] of Object.entries(plan.materials)) {
      if (/_bucket$/.test(item)) continue // buckets are emptied, not consumed
      const now = bot.inventory.count(bot.registry.itemsByName[item.slice(10)].id)
      assert.equal(before[item] - now, n, `${id}: ${item} consumed`)
    }
    return { plan, res }
  }
  await ensureTable(bot) // the east table is the support the generator's floor is built against
  // 1. Cobblestone generator east of the source block.
  const cg = { x: S.x + 3, y: S.y + 1, z: S.z }
  await build('cobblestone_generator', cg)
  const out = farms.cobblestone_generator.output.cell
  const cell = { x: cg.x + out[0], y: cg.y + out[1], z: cg.z + out[2] }
  const v1 = await verifyProduction(bot, { cell, block: 'minecraft:cobblestone' })
  assert.ok(v1.operational, 'cobblestone generator produced nothing')
  // Mine it twice: it must reform (renewable). Picking up the drops is reported, not asserted: they
  // can land next to the lava and burn.
  await server.cmd('give Rowan minecraft:stone_pickaxe 1', /Gave/); await sleep(500)
  await bot.equip(bot.registry.itemsByName.stone_pickaxe.id, 'hand')
  const c0 = bot.inventory.count(bot.registry.itemsByName.cobblestone.id)
  for (let i = 0; i < 2; i++) {
    await bot.dig(bot.blockAt(new Vec3(cell.x, cell.y, cell.z)), true)
    assert.ok((await verifyProduction(bot, { cell, block: 'minecraft:cobblestone', timeoutMs: 5000 })).operational, 'did not reform')
  }
  await sleep(1000)
  const mined = bot.inventory.count(bot.registry.itemsByName.cobblestone.id) - c0
  summary.push(`cobblestone generator (reformed twice, ${mined} cobblestone collected)`)
  // 2. Tree farm west of the source block, grown with bone meal.
  const tf = { x: S.x - 3, y: S.y + 1, z: S.z }
  await build('tree_farm', tf, [['minecraft:bone_meal', 16]])
  await bot.equip(bot.registry.itemsByName.bone_meal.id, 'hand')
  let grew = false
  for (let i = 0; i < 16 && !grew; i++) {
    const sap = bot.blockAt(new Vec3(tf.x, tf.y, tf.z))
    if (sap?.name === 'oak_log') { grew = true; break }
    try { await bot.activateBlock(sap) } catch {}
    await sleep(400)
    grew = bot.blockAt(new Vec3(tf.x, tf.y, tf.z))?.name === 'oak_log'
  }
  assert.ok(grew, 'tree did not grow')
  summary.push('tree farm (sapling grew into an oak tree)')
  // 3. Wheat farm north of the source block: tilled, planted, grown with bone meal.
  // Fixture: Rowan is moved back onto the source block first; the grown tree's leaves (random shape)
  // can wall off the one-block-wide walk around it in the void.
  await server.cmd('tp Rowan 0.5 101 0.5', /Teleported/)
  await until(() => bot.entity.position.distanceTo(new Vec3(0.5, 101, 0.5)) < 1.5, 5000, 'Rowan at the source block')
  const wf = { x: S.x + 2, y: S.y + 1, z: S.z - 4 }
  await build('crop_farm_wheat', wf, [['minecraft:wooden_hoe', 1], ['minecraft:bone_meal', 24]])
  const plot = new Vec3(wf.x + 1, wf.y, wf.z)
  await bot.equip(bot.registry.itemsByName.bone_meal.id, 'hand')
  let ripe = false
  const seen = []
  for (let i = 0; i < 20 && !ripe; i++) {
    const crop = bot.blockAt(plot)
    try { await bot.activateBlock(crop, new Vec3(0, 1, 0)) } catch (e) { seen.push('err:' + e.message) }
    await sleep(300)
    const age = Number(bot.blockAt(plot)?.getProperties?.().age)
    seen.push(`${bot.blockAt(plot)?.name}:${age}`)
    ripe = age === 7
  }
  assert.ok(ripe, `wheat did not ripen: ${seen.join(' ')}; holding ${bot.heldItem?.name}x${bot.heldItem?.count}; distance ${bot.entity.position.offset(0, 1.62, 0).distanceTo(plot.offset(0.5, 0.5, 0.5)).toFixed(1)}`)
  const w0 = bot.inventory.count(bot.registry.itemsByName.wheat.id)
  await bot.dig(bot.blockAt(plot), true)
  await until(() => bot.inventory.count(bot.registry.itemsByName.wheat.id) > w0, 8000, 'wheat harvested')
  summary.push('wheat farm (24 plots tilled and planted, a plot ripened and was harvested)')
  record('E.renewable-farms', 'passed', `Built from the bot's inventory and verified by real output: ${summary.join('; ')}. Materials were given by console as a fixture; block-by-block consumption was checked.`)
})

test('resource intelligence and Earth construction: shortages, a job done by mining, a 1:1 regional patch built from inventory', { skip, timeout: 600000 }, async () => {
  const { ResourceIQ } = await import('../../engine/src/resources/resourceIQ.js')
  const { JobBoard } = await import('../../engine/src/society/society.js')
  const { harvest } = await import('../../engine/src/harvest/infiniteHarvest.js')
  const { loadBlueprint, tileLayout, BuildLedger } = await import('../../engine/src/earth/builder.js')
  const bot = bots.Theo
  const bp = loadBlueprint('nyc_lower_manhattan')
  // A 3 x 3 column patch of the first land tile (true heights, 2 blocks deep): small enough for CI.
  const full = tileLayout(bp, 0, 0)
  const cols = new Map(); for (const b of full.blocks) { const k = `${b[0]},${b[2]}`; if (!cols.has(k)) cols.set(k, []); cols.get(k).push(b) }
  const land = [...cols.entries()].filter(([, bs]) => !bs.some(b => b[3] === 'minecraft:sand'))
  const [x0, z0] = land[0][0].split(',').map(Number)
  const patch = { anchor: 'world', blocks: full.blocks.filter(b => b[0] >= x0 && b[0] < x0 + 3 && b[2] >= z0 && b[2] < z0 + 3), fluids: [] }
  assert.ok(patch.blocks.length >= 12, `patch has ${patch.blocks.length} blocks`)
  const ys = patch.blocks.map(b => b[1]); const minY = Math.min(...ys)
  // Fixture: a glass work platform under and around the patch (the world is a void; glass is not part
  // of the blueprint and is never counted as built), then Theo is moved to it. The site is far from
  // spawn, so its chunks are force-loaded for the commands.
  await server.cmd(`forceload add ${x0 - 3} ${z0 - 3} ${x0 + 5} ${z0 + 5}`, /Marked|already|forced/i)
  await server.cmd(`fill ${x0 - 3} ${minY - 1} ${z0 - 3} ${x0 + 5} ${minY - 1} ${z0 + 5} minecraft:glass`, /Successfully filled|No blocks/)
  for (const [k, bs] of cols) {
    const [x, z] = k.split(',').map(Number)
    if (x < x0 || x >= x0 + 3 || z < z0 || z >= z0 + 3) continue
    const low = Math.min(...bs.map(b => b[1]))
    if (low - 1 > minY - 1) await server.cmd(`fill ${x} ${minY - 1} ${z} ${x} ${low - 1} ${z} minecraft:glass`, /Successfully filled|No blocks/)
  }
  await server.cmd(`tp Theo ${x0 - 2} ${minY} ${z0 - 2}`, /Teleported/)
  await until(() => bot.entity.position.distanceTo(new Vec3(x0 - 2, minY, z0 - 2)) < 2 && bot.blockAt(new Vec3(x0, minY - 1, z0))?.name === 'glass', 15000, 'Theo at the site')
  const solidAt = (x, y, z) => { const b = bot.blockAt(new Vec3(x, y, z)); return !!b && b.boundingBox === 'block' }
  const plan = makePlan(patch, { x: 0, y: 0, z: 0 }, { isSolidAt: solidAt, existing: (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name })
  assert.equal(plan.unsupported.length, 0, 'unsupported blocks in the patch')

  // F. ResourceIQ over the five players' real (server-sent) inventories.
  const iq = new ResourceIQ({ harvest: harvest() })
  const observeAll = () => { for (const n of NAMES) iq.observePlayer(n, bots[n].inventory.items()) }
  observeAll()
  const short = iq.shortages(plan.materials)
  assert.ok(short.length > 0, 'no shortages found for the patch')
  const dirtNeed = plan.materials['minecraft:dirt'] || 0
  assert.ok(dirtNeed > 0, 'patch needs no dirt')
  // Ask for 3 more dirt than the whole team holds: the only way is to gather it.
  const teamDirt = iq.totals().dirt || 0
  const route = iq.resolveMissing({ item: 'dirt', count: teamDirt + 3, requester: 'Theo', currentPhase: 'woodland' })
  assert.equal(route.by, 'gather', `unexpected route: ${JSON.stringify(route).slice(0, 300)}`)
  assert.ok(route.gather.some(g => g.source === 'one block'), 'route does not use the One Block')
  const jobs = new JobBoard()
  const job = jobs.post({ title: 'Mine 3 dirt from the One Block', kind: 'gather', item: 'dirt', count: 3, postedBy: 'Asher', verify: { type: 'inventory', item: 'dirt', count: 3 } })
  const assignment = iq.assign([job], NAMES.filter(n => n !== 'Theo').map(n => ({ name: n, professions: {}, position: bots[n].entity.position, busy: false })))
  assert.equal(assignment.length, 1, 'job not assigned')
  const worker = bots[assignment[0].player]
  jobs.claim(job.id, worker.username)
  // The worker mines the regenerating block until the server has given it 3 dirt (real drops).
  const dirtId = worker.registry.itemsByName.dirt.id
  const start = worker.inventory.count(dirtId)
  let digs = 0
  while (worker.inventory.count(dirtId) - start < 3 && digs < 80) {
    const blk = worker.blockAt(sourcePos()); if (!blk || blk.name === 'air') { await sleep(200); continue }
    await worker.dig(blk, true); digs++
    await until(() => { const b = worker.blockAt(sourcePos()); return b && b.name !== 'air' }, 5000, 'block regenerated')
    await sleep(150)
  }
  await sleep(1000)
  const got = worker.inventory.count(dirtId) - start
  const done = jobs.complete(job.id, worker.username, { inventoryCount: got })
  assert.ok(done.ok, `job not verified: ${got} dirt after ${digs} breaks`)
  observeAll()
  assert.ok((iq.totals().dirt || 0) >= 3, 'ledger does not show the mined dirt')

  // G. Build the patch from Theo's inventory. Fixture: the blocks are given by console (counts = the
  // plan's bill); the dirt mined above stays with the worker as the evidence for its job.
  for (const [item, n] of Object.entries(plan.materials)) await server.cmd(`give Theo ${item} ${n}`, /Gave/)
  await sleep(800)
  const count = i => bot.inventory.count(bot.registry.itemsByName[i.slice(10)].id)
  const before = Object.fromEntries(Object.keys(plan.materials).map(i => [i, count(i)]))
  const res = await new PlanExecutor(bot).run(plan)
  assert.ok(res.done, `patch not finished: ${res.stopReason || JSON.stringify(res.failed?.slice(0, 3))}`)
  const ledger = new BuildLedger()
  await sleep(1500) // let the server's last inventory updates arrive before comparing counts
  const placed = ledger.recordResults(bp.id, res.results, 'Theo')
  assert.equal(placed, patch.blocks.length)
  for (const [item, n] of Object.entries(plan.materials)) assert.equal(before[item] - count(item), n, `${item}: inventory not consumed`)
  // The server's view of every placed block.
  let ok = 0
  for (const [x, y, z, block] of patch.blocks) {
    const r = await server.query(`execute if block ${x} ${y} ${z} ${block} run say BLOCK-OK ${x} ${y} ${z}`, /BLOCK-OK|Test failed|Unknown|Incorrect|did not/)
    if (/BLOCK-OK/.test(r[0])) ok++
  }
  assert.equal(ok, patch.blocks.length, 'server shows blocks missing')
  const v = ledger.verify((x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name ?? null)
  const latlon = bp.anchor && `${bp.anchor.lat}, ${bp.anchor.lon}`
  record('F.resource-intelligence', 'passed', `From the five players' server inventories ResourceIQ found ${short.length} shortages for the patch; a dirt job went to ${worker.username}, who mined the One Block ${digs} times until the server had given 3 dirt; the job was verified from that inventory.`)
  record('G.earth-construction', 'passed', `${bp.name} (anchor ${latlon}): a 3 x 3 column patch (${patch.blocks.length} blocks, true heights, 1 block = 1 m) placed by Theo from inventory; every material count dropped by exactly the plan's bill; the server confirmed all ${ok} blocks; build ledger: ${v.verified} verified. Fixtures: glass work platform, console-given blocks, teleport to the site.`)
})

test('persistence: world, counters, age, clothing and coins survive a server restart', { skip, timeout: 300000 }, async () => {
  const before = (await server.query('scoreboard players get #breaks zmf.state', /has (\d+)/))[1]
  for (const b of Object.values(bots)) b.quit()
  await sleep(1500)
  await server.stop()
  server.prepare({ fresh: false })
  await server.start()
  assert.equal((await server.query('scoreboard players get #breaks zmf.state', /has (\d+)/))[1], before)
  const age = await server.query('data get storage zmf:state age.id', /has the following contents: "?([a-z_]+)/)
  assert.equal(age[1], 'ancient_rome')
  bots.Jasper = await join('Jasper')
  bots.Kai = await join('Kai')
  await sleep(1000)
  assert.equal(walletFromInventory(bots.Jasper.inventory.items()).denarius?.minor > 0, true)
  const worn = await server.query('execute if items entity Kai armor.chest minecraft:leather_chestplate[minecraft:custom_data~{zmf:{garment:"regency.tailcoat.blue"}}] run say WORN-OK', /WORN-OK|did not|Test failed/)
  assert.match(worn[0], /WORN-OK/)
  assert.deepEqual(server.errors(), [])
  record('M.persistence', 'passed', 'After a server restart: block counter, current age, coins and worn clothing were all intact.')
})
