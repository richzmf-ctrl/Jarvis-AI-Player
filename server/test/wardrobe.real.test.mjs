// TailorCraft and outfit sync against the official Minecraft Java 26.4 dedicated server.
//
//   ZMF_MC_SERVER_JAR=/path/server-26.4.jar ZMF_JAVA=/path/java25 ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node --test server/test/wardrobe.real.test.mjs
//
// Real: the server, the ZMF datapack (recipes and their age unlocks), every craft, dye colour,
// equip, item pickup and coin transfer. The engine's wardrobe RPCs run against real bots.
// Fixtures (labelled): offline-mode clients on 127.0.0.1; console `give` for raw materials, a glass
// platform and a crafting table instead of hours of gathering; `function zmf:era/advance_to` to
// change age; a scripted client named Zachary stands in for the human (a real human would use
// the vanilla Minecraft client).
import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { createRequire } from 'node:module'
import { TestServer, freePort, ROOT } from './harness.mjs'
import { loadPhases, loadCurrencies } from '../../engine/src/content/index.js'
import { craftCustom, zmfData, dyedColor, walletFromInventory } from '../../engine/src/oneblock/items.js'
import { installRecipeVariants } from '../../engine/src/harvest/recipeVariants.js'
import { readPromptRules, makeDesign, tailoring, hex } from '../../engine/src/wardrobe/tailor.js'
import { sewDesign, garmentKey, nearTable } from '../../engine/src/wardrobe/skills.js'
import { WardrobeBook } from '../../engine/src/wardrobe/book.js'
import { wardrobeRpc } from '../../engine/src/wardrobe/service.js'
import { EconomyLedger } from '../../engine/src/economy/ledger.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')
const { pathfinder } = require('mineflayer-pathfinder')

const JAR = process.env.ZMF_MC_SERVER_JAR
const DATAPACK = path.join(ROOT, 'server/dist/datapack/zmf_one_block_earth')
const REPORT = process.env.ZMF_REPORT_WARDROBE || path.join(ROOT, 'reports/real-server-wardrobe.json')
const skip = !JAR ? 'ZMF_MC_SERVER_JAR not set' : (!fs.existsSync(path.join(DATAPACK, 'data/zmf/recipe/tailor')) ? 'datapack not built (node server/tools/build-datapack.mjs)' : false)
const results = []
const record = (id, status, detail) => results.push({ id, status, detail })
const sleep = ms => new Promise(r => setTimeout(r, ms))
async function until (fn, ms = 15000, what = 'condition') { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

let server
const bots = {}
const book = new WardrobeBook()
const economy = new EconomyLedger({ currencies: loadCurrencies() })
const state = { age: 'paleolithic', trackId: 'history' }
const AI = ['Jasper', 'Kai']
// The engine surface the wardrobe RPCs use, backed by the real bots.
const engine = {
  wardrobe: book, economy, settings: { humans: ['Zachary'] }, oneblock: { state }, model: { ready: false },
  store: { writeSoon () {} }, season: () => null, chronicle: () => null, emit () {}, agents: new Map(),
  clients: { online: () => AI.filter(n => bots[n]).map(n => ({ playerId: n, bot: bots[n] })), get: id => (bots[id] ? { playerId: id, bot: bots[id] } : null) },
  player: id => ({ characterName: id })
}
const rpc = () => wardrobeRpc(engine)

function join (name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: name, version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    const t = setTimeout(() => reject(new Error(name + ' did not spawn')), 60000)
    bot.loadPlugin(pathfinder)
    installRecipeVariants(bot)
    bot.once('spawn', () => { clearTimeout(t); resolve(bot) })
    bot.once('kicked', r => { clearTimeout(t); reject(new Error(name + ' kicked: ' + JSON.stringify(r))) })
  })
}
const give = (who, item, n) => server.cmd(`give ${who} ${item} ${n}`, /Gave/)
const equipmentOf = async (who, slot) => (await server.query(`data get entity ${who} equipment.${slot}`, /has the following entity data: (.*)|Found no elements/))?.[1] || ''
const advance = (index, name) => server.cmd(`function zmf:era/advance_to {track:"history",index:${index},name:${JSON.stringify(name)}}`, /Running function/)

before(async () => {
  if (skip) return
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-wr-'))
  server = new TestServer({ dir, jar: JAR, port: await freePort(), datapack: DATAPACK })
  server.prepare()
  await server.start()
  const S = loadPhases().source
  await server.cmd(`fill ${S.x - 6} ${S.y} ${S.z - 6} ${S.x + 6} ${S.y} ${S.z + 6} minecraft:glass replace minecraft:air`, /Successfully filled/) // fixture: platform
  await server.cmd(`setblock ${S.x + 5} ${S.y + 1} ${S.z} minecraft:crafting_table`, /Changed the block/) // fixture: table
  for (const n of [...AI, 'Zachary']) { bots[n] = await join(n); await sleep(300) }
  await server.cmd(`tp Jasper ${S.x + 4} ${S.y + 1} ${S.z + 2}`)
  await server.cmd(`tp Kai ${S.x + 2} ${S.y + 1} ${S.z + 4}`)
  await server.cmd(`tp Zachary ${S.x - 3} ${S.y + 1} ${S.z - 3}`)
  await sleep(1500)
})
after(async () => {
  for (const b of Object.values(bots)) try { b.quit() } catch {}
  await sleep(500)
  if (server) await server.stop()
  if (!skip) { fs.mkdirSync(path.dirname(REPORT), { recursive: true }); fs.writeFileSync(REPORT, JSON.stringify({ minecraft: '26.4', protocol: 778, when: new Date().toISOString(), results }, null, 2)) }
})

const table = bot => bot.findBlock({ matching: bot.registry.blocksByName.crafting_table.id, maxDistance: 32 })

test('sewing tools are gated by age on the server', { skip, timeout: 120000 }, async () => {
  const j = bots.Jasper
  const t = tailoring().tools
  await give('Jasper', 'minecraft:flint', 1); await give('Jasper', 'minecraft:bone', 1)
  await give('Jasper', 'minecraft:iron_ingot', 5); await give('Jasper', 'minecraft:loom', 1); await give('Jasper', 'minecraft:stick', 2)
  await sleep(600)
  const tb = j.blockAt(table(j).position)
  const machineRefused = await craftCustom(j, t.sewing_machine.recipe, tb).then(() => false, e => /server to produce/.test(e.message))
  assert.ok(machineRefused, 'the sewing machine must be locked in the Palaeolithic')
  const needle = await craftCustom(j, t.bone_needle.recipe, tb)
  assert.equal(needle.zmf?.tool, 'bone_needle')
  record('W1.tool-gating', 'passed', 'Palaeolithic: bone needle crafted (server-made, custom_data tool=bone_needle); sewing machine refused by the server (recipe locked by age).')
})

test('an AI tailor sews a garment designed from a prompt; the server colour matches the design', { skip, timeout: 180000 }, async () => {
  const j = bots.Jasper
  const res = await rpc()['wardrobe.design']({ prompt: 'a deep red hide tunic for the hunt' })
  assert.equal(res.slot, 'chest'); assert.equal(res.tier, 'hand')
  for (const [it, n] of Object.entries(res.materials)) await give('Jasper', 'minecraft:' + it, n)
  await sleep(800)
  const order = rpc()['wardrobe.sew']({ designId: res.id, playerId: 'Jasper' })
  const done = await until(() => ['done', 'failed'].includes(book.order(order.id).status) && book.order(order.id), 90000, 'sewing finished')
  assert.equal(done.status, 'done', JSON.stringify(done.history))
  const it = j.inventory.items().find(i => zmfData(i)?.garment === 'custom')
  assert.equal(dyedColor(it), res.rgb)
  // The server's own view of the item: clothing (no armour value) with the design's colour.
  await j.equip(it, 'torso'); await sleep(600)
  const eq = await equipmentOf('Jasper', 'chest')
  assert.match(eq, new RegExp(`dyed_color": ${res.rgb}`)); assert.match(eq, /attribute_modifiers": \[\]/); assert.match(eq, /garment: "custom"/)
  record('W2.prompt-sewing', 'passed', `Prompt → design "${res.name}" (${res.reader} reader, ${res.tierName}, dyes ${JSON.stringify(res.dyeCrafts)}); Jasper crafted the leather tunic, dyed and sewed it; server shows dyed_color ${hex(res.rgb)} (= design), no armour modifiers, ZMF custom garment. Steps: ${done.history.map(h => h.note).join(' / ')}`)
})

test('a saved outfit syncs to another AI player (handover + equip) and to a human (courier)', { skip, timeout: 180000 }, async () => {
  const design = book.designs[0]
  const outfit = rpc()['wardrobe.saveOutfit']({ name: 'Hunting kit', slots: { chest: { type: 'custom', designId: design.id } } })
  // Jasper takes the tunic off so it can be handed over, and sews a second one for the human.
  await bots.Jasper.unequip('torso'); await sleep(400)
  for (const [it, n] of Object.entries(design.materials)) await give('Jasper', 'minecraft:' + it, n)
  await sleep(600)
  const o2 = rpc()['wardrobe.sew']({ designId: design.id, playerId: 'Jasper' })
  await until(() => ['done', 'failed'].includes(book.order(o2.id).status), 90000, 'second tunic')
  assert.equal(book.order(o2.id).status, 'done')
  const key = book.keyFor({ type: 'custom', designId: design.id })
  assert.equal(bots.Jasper.inventory.items().filter(i => garmentKey(i) === key).reduce((n, i) => n + i.count, 0), 2)

  const r = await rpc()['wardrobe.sync']({ outfitId: outfit.id, players: ['Kai'] })
  assert.deepEqual(r.Kai.worn, ['chest'], JSON.stringify(r))
  assert.match(await equipmentOf('Kai', 'chest'), new RegExp(`dyed_color": ${design.rgb}`))

  // The human stand-in walks to items dropped near it, as a person would.
  const z = bots.Zachary
  const { goals } = require('mineflayer-pathfinder')
  const walker = setInterval(() => {
    const drop = Object.values(z.entities).find(en => en.name === 'item' && en.position.distanceTo(z.entity.position) < 8 && en.position.distanceTo(z.entity.position) > 0.8)
    if (drop && !z.pathfinder.isMoving()) z.pathfinder.goto(new goals.GoalNear(drop.position.x, drop.position.y, drop.position.z, 0.4)).catch(() => {})
  }, 500)
  const h = await rpc()['wardrobe.sync']({ outfitId: outfit.id, players: ['Zachary'] }).finally(() => clearInterval(walker))
  assert.deepEqual(h.Zachary.delivered, ['chest'], JSON.stringify(h))
  const got = await until(() => bots.Zachary.inventory.items().find(i => garmentKey(i) === key), 5000, 'the human stand-in received the garment')
  // The human puts it on; the AI players then see it through the server's equipment packets.
  await bots.Zachary.equip(got, 'torso'); await sleep(1000)
  const worn = rpc()['wardrobe.worn']()
  assert.equal(worn.players.Zachary.wearing.chest?.key, key, JSON.stringify(worn.players.Zachary))
  record('I.outfit-sync', 'passed', `Outfit "${outfit.name}" stored; Kai received the tunic from Jasper (server-reported pickup) and equipped it (server equipment shows the colour); the human stand-in Zachary received one by courier, put it on, and the AI players observed it via entity equipment.`)
})

test('purchase: an AI buys a garment with real coins; both transfers are server-observed', { skip, timeout: 180000 }, async () => {
  await advance(20, 'Victorian Era'); state.age = 'victorian'; await sleep(500)
  const lsd = loadCurrencies().byId.get('lsd')
  const penny = lsd.units.find(u => u.id === 'penny')
  await give('Kai', penny.item, 12); await give('Kai', lsd.stamp, 3) // fixture: copper and stamps
  await sleep(600)
  const kai = bots.Kai
  const tb = kai.blockAt(table(kai).position)
  for (let i = 0; i < 3; i++) await craftCustom(kai, { shape: loadCurrencies().mintShapes.byCount['4'], key: { S: lsd.stamp, N: penny.item } }, tb)
  assert.equal(walletFromInventory(kai.inventory.items()).lsd.minor, 12)
  // Jasper sews a tunic to sell (he gave the first two away above).
  const design = book.designs[0]
  for (const [it, n] of Object.entries(design.materials)) await give('Jasper', 'minecraft:' + it, n)
  await sleep(600)
  const o3 = rpc()['wardrobe.sew']({ designId: design.id, playerId: 'Jasper' })
  await until(() => ['done', 'failed'].includes(book.order(o3.id).status), 90000, 'tunic for sale')
  assert.equal(book.order(o3.id).status, 'done', JSON.stringify(book.order(o3.id).history))
  const key = book.keyFor({ type: 'custom', designId: design.id })
  const before = walletFromInventory(bots.Jasper.inventory.items()).lsd?.minor || 0
  const order = await rpc()['wardrobe.buy']({ key, seller: 'Jasper', buyer: 'Kai', priceMinor: 12 })
  assert.equal(order.status, 'done', JSON.stringify(order.history))
  assert.equal((walletFromInventory(bots.Jasper.inventory.items()).lsd?.minor || 0) - before, 12)
  assert.equal(walletFromInventory(kai.inventory.items()).lsd?.minor || 0, 0)
  assert.ok(kai.inventory.items().some(i => garmentKey(i) === key))
  assert.equal(economy.trades.length, 1)
  record('J.purchase', 'passed', 'Victorian Era: Kai minted 3 pennies (12 farthings) from copper; bought a tailored garment from Jasper for 12 farthings: coins and garment handed over in game, both pickups reported by the server, ledger trade recorded after both.')
})

test('Victorian sewing machine: machine-tier design with two dye baths', { skip, timeout: 180000 }, async () => {
  const j = bots.Jasper
  const t = tailoring().tools
  await give('Jasper', 'minecraft:iron_ingot', 5); await give('Jasper', 'minecraft:loom', 1); await give('Jasper', 'minecraft:stick', 2)
  await sleep(600)
  const machine = await craftCustom(j, t.sewing_machine.recipe, await nearTable(j))
  assert.equal(machine.zmf?.tool, 'sewing_machine')
  const read = readPromptRules('a teal silk waistcoat for the ball')
  const d = book.addDesign(makeDesign({ prompt: 'a teal silk waistcoat for the ball', read, age: { id: 'victorian', name: 'Victorian Era', tech: 13, year: 1901 }, tier: 'machine' }))
  for (const [it, n] of Object.entries(d.materials)) await give('Jasper', 'minecraft:' + it, n)
  await sleep(800)
  const r = await sewDesign(j, d, { paceMs: 300 })
  assert.equal(r.rgb, d.rgb)
  record('W3.machine-sewing', 'passed', `Sewing machine crafted in the Victorian Era (server-made); "${d.name}" ${d.color} sewn with ${d.dyeCrafts.length} dye bath(s) ${JSON.stringify(d.dyeCrafts)}; every bath's server colour matched the prediction.`)
})
