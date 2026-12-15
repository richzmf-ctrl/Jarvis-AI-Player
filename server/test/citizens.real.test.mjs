// LifeDNA households and Civilization Citizens (V0.3.0) against the official Minecraft Java 26.4
// server.
//
//   ZMF_MC_SERVER_JAR=/path/server-26.4.jar ZMF_JAVA=/path/java25 ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node --test server/test/citizens.real.test.mjs
//
// Real: the engine's LifeDNA records and RPCs, the household answers through the same skill the
// AI action runs, the bed count read from the world, the food reserve taken from an observed
// inventory, the mannequin entities the server creates for Tier A citizens (confirmed by the
// server), and life stages driven by the server's own day counter.
// Fixtures (labelled): offline-mode client "Rowan" stands in for an engine-connected AI player
// (the engine's client list is pointed at it); Asher and Kai answer the proposal by running the
// answerHousehold skill directly instead of a model choosing it; beds and bread come from console
// commands; days are advanced with /time add.
import { test, before, after } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import { createRequire } from 'node:module'
import { TestServer, freePort, ROOT } from './harness.mjs'
import { Engine } from '../../engine/src/engine.js'
import { memoryKeychain } from '../../engine/src/accounts.js'
import { answerHousehold } from '../../engine/src/oneblock/skills.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')

const JAR = process.env.ZMF_MC_SERVER_JAR
const REPORT = process.env.ZMF_REPORT_CITIZENS || path.join(ROOT, 'reports/real-server-citizens.json')
const skip = !JAR ? 'ZMF_MC_SERVER_JAR not set' : false
const results = []
const record = (id, status, detail) => results.push({ id, status, detail })
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function until (fn, ms = 15000, what = 'condition') { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

const PASSWORD = crypto.randomBytes(18).toString('base64url')
let server; let engine; let rpc; let rowan; let srvId
const HOME = { x: 4, y: -63, z: 4 }
const rc = command => rpc['rcon.command']({ serverId: srvId, command }).then(r => r.output)

before(async () => {
  if (skip) return
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-cit-'))
  const rconPort = await freePort()
  server = new TestServer({ dir, jar: JAR, port: await freePort(), extraProps: { 'enable-rcon': 'true', 'rcon.port': String(rconPort), 'rcon.password': PASSWORD } })
  server.prepare()
  await server.start()
  await server.cmd('forceload add 0 0', /force loaded/)
  await server.cmd('fill -8 -64 -8 16 -64 16 minecraft:stone', /Successfully filled/)
  engine = new Engine({ dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-cit-engine-')), keychain: memoryKeychain() })
  rpc = engine.rpc()
  srvId = rpc['servers.save']({ name: 'Citizens test', address: '127.0.0.1', port: server.port, hosting: 'self' }).id
  await rpc['rcon.configure']({ serverId: srvId, enabled: true, port: rconPort, administrator: true, password: PASSWORD })
  rowan = await new Promise((resolve, reject) => {
    const b = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: 'Rowan', version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    b.once('spawn', () => resolve(b)); b.once('kicked', r => reject(new Error(JSON.stringify(r))))
  })
  await server.cmd('tp Rowan 0.5 -63 0.5')
  await sleep(1500)
})
after(async () => {
  try { rowan?.quit() } catch {}
  try { engine?._rconConn?.rcon.close() } catch {}
  await sleep(500)
  if (server) await server.stop()
  if (!skip) { fs.mkdirSync(path.dirname(REPORT), { recursive: true }); fs.writeFileSync(REPORT, JSON.stringify({ minecraft: '26.4', protocol: 778, when: new Date().toISOString(), results }, null, 2)) }
})

test('C1 founders, a household by consent, a child welcomed with a bed and food reserve', { skip }, async () => {
  const season = rpc['season.createOneBlockUniverseS1']({ serverId: srvId })
  const rowanId = engine.players.find(p => p.characterName === 'Rowan').id
  // Fixture: the engine's client list points at the offline bot Rowan.
  const client = { playerId: rowanId, bot: rowan, isOnline: true }
  engine.clients.online = () => [client]
  engine.clients.get = id => (id === rowanId ? client : null)
  assert.equal(engine.gameDay(), rowan.time.day)
  let census = rpc['life.census']()
  assert.equal(census.founders.total, 5); assert.equal(census.citizens.tierA, 0)

  engine.seasons.find(s => s.id === season.id).status = 'running'
  engine.settings.activeSeasonId = season.id
  const pr = rpc['life.propose']({ name: 'Riverside', members: ['Asher', 'Kai'], by: 'Zachary' })
  assert.match(engine._seasonContext(engine.players.find(p => p.characterName === 'Kai').id) || '', new RegExp(pr.id), 'Kai sees the proposal in context')
  for (const n of ['Asher', 'Kai']) {
    const id = engine.players.find(p => p.characterName === n).id
    const c = { name: n, bot: { output: '' }, services: engine._agentCtx().services(id) }
    assert.equal(await answerHousehold(c, pr.id, true), true, c.bot.output)
  }
  const hh = engine.life.tree().households[0]
  assert.equal(hh.name, 'Riverside')
  rpc['life.setHome']({ householdId: hh.id, ...HOME })

  // Two beds for two adults: refused.
  await rc(`setblock ${HOME.x} ${HOME.y} ${HOME.z} minecraft:red_bed[facing=north,part=head]`)
  await rc(`setblock ${HOME.x} ${HOME.y} ${HOME.z + 1} minecraft:red_bed[facing=north,part=foot]`)
  await rc(`setblock ${HOME.x + 2} ${HOME.y} ${HOME.z} minecraft:blue_bed[facing=north,part=head]`)
  await rc(`setblock ${HOME.x + 2} ${HOME.y} ${HOME.z + 1} minecraft:blue_bed[facing=north,part=foot]`)
  await until(() => rowan.blockAt(rowan.entity.position.offset(4, 0, 4))?.name === 'blue_bed' || rowan.findBlocks({ matching: b => /_bed$/.test(b.name), maxDistance: 16, count: 8 }).length >= 4, 5000, 'beds visible')
  assert.throws(() => rpc['life.welcome']({ householdId: hh.id, name: 'Wren' }), /free bed \(2 beds observed for 2 residents\)/)
  await rc(`setblock ${HOME.x + 4} ${HOME.y} ${HOME.z} minecraft:white_bed[facing=north,part=head]`)
  await rc(`setblock ${HOME.x + 4} ${HOME.y} ${HOME.z + 1} minecraft:white_bed[facing=north,part=foot]`)
  await until(() => rowan.findBlocks({ matching: b => /_bed$/.test(b.name), maxDistance: 16, count: 8 }).length >= 6, 5000, 'third bed visible')
  // No food observed: refused, and nothing is reserved.
  assert.throws(() => rpc['life.welcome']({ householdId: hh.id, name: 'Wren' }), /food reserve/)
  await rc('give Rowan minecraft:bread 16')
  await until(() => rowan.inventory.count(rowan.registry.itemsByName.bread.id) === 16, 5000, 'bread arrived')
  engine._observeInventories()
  const w = rpc['life.welcome']({ householdId: hh.id, name: 'Wren' })
  assert.equal(w.beds, 3); assert.equal(w.reservation.item, 'bread'); assert.equal(w.reservation.count, 16)
  assert.deepEqual(w.citizen.guardians, ['Asher', 'Kai'])
  assert.equal(engine.resources.available('bread'), 0, 'the reserve is held, not spendable twice')
  census = rpc['life.census']()
  assert.equal(census.citizens.tierB, 1); assert.equal(census.citizens.tierA, 0)
  record('C1', 'passed', { household: hh.name, members: hh.adults, bedsObserved: w.beds, reserve: `${w.reservation.count} ${w.reservation.item}`, citizen: w.citizen.name, dna: w.citizen.dna })
})

test('C2 Tier A citizen rendered as a mannequin the server confirms; stages follow server days', { skip }, async () => {
  const r = await rpc['life.render']()
  assert.equal(r.citizens[0].rendered, true)
  assert.equal(r.census.citizens.tierA, 1); assert.equal(r.census.citizens.tierB, 0)
  const tag = engine.life.person('Wren').entityTag
  const data = await rc(`data get entity @e[type=minecraft:mannequin,tag=${tag},limit=1]`)
  assert.match(data, /CustomName: "Wren"/); assert.match(data, /Invulnerable: 1b/); assert.match(data, /texture: "minecraft:entity\/player\//)
  assert.match(await rc(`attribute @e[tag=${tag},limit=1] minecraft:scale get`), /is 0\.45/)
  await until(() => Object.values(rowan.entities).some(en => en.name === 'mannequin'), 8000, 'Rowan sees the mannequin')
  assert.match(await rc(`damage @e[tag=${tag},limit=1] 5`), /invulnerable/)

  const day0 = engine.gameDay()
  await rc('time add 48000')
  await until(() => rowan.time.day >= day0 + 2, 10000, 'two server days')
  const ch = rpc['life.advance']()
  assert.ok(ch.some(c => c.name === 'Wren' && c.to === 'child'))
  assert.equal(engine.life.canDo('Wren', 'mine', engine.gameDay()), false)
  await rpc['life.render']()
  assert.match(await rc(`attribute @e[tag=${tag},limit=1] minecraft:scale get`), /is 0\.6/)
  assert.match(await rc(`execute if entity @e[type=minecraft:mannequin,tag=${tag}]`), /Count: 1\b/, 'replaced, not duplicated')
  const tree = rpc['life.tree']()
  assert.ok(tree.edges.some(e => e.type === 'guardian' && e.to === 'Wren'))
  record('C2', 'passed', { mannequin: tag, invulnerable: true, scaleInfant: 0.45, scaleChild: 0.6, days: [day0, engine.gameDay()], dangerousWorkAllowed: false, census: rpc['life.census']() })
})

// Tests 08, 09, 11: a descendant grows up on server days, moves out into a household of their own
// and welcomes a child of the next generation; identities and links survive an engine reload.
test('C3 three generations on server days, preserved across an engine reload', { skip, timeout: 180000 }, async () => {
  const day0 = engine.life.person('Wren').bornDay
  await rc('time add 192000') // eight more server days (fixture: time skipped by console)
  await until(() => rowan.time.day >= day0 + 10, 15000, 'ten server days since Wren arrived')
  const ch = rpc['life.advance']()
  assert.ok(ch.some(c => c.name === 'Wren' && c.to === 'adult'), JSON.stringify(ch))
  assert.equal(engine.life.person('Wren').profession, 'laborer')
  assert.equal(engine.life.canDo('Wren', 'mine', engine.gameDay()), true)
  await rpc['life.render']()
  const tag = engine.life.person('Wren').entityTag
  assert.match(await rc(`attribute @e[tag=${tag},limit=1] minecraft:scale get`), /is 1\.0|is 1\b/)

  // Wren has no account: the answer is derived from Wren's traits and labelled as simulated.
  const pr = rpc['life.propose']({ name: 'Wren house', members: ['Wren'], by: 'Zachary' })
  assert.equal(pr.status, 'formed', JSON.stringify(pr.simulated))
  const HOME2 = { x: 4, y: -63, z: 14 }
  rpc['life.setHome']({ householdId: pr.householdId, ...HOME2 })
  for (const [dx, color] of [[0, 'green'], [2, 'yellow']]) {
    await rc(`setblock ${HOME2.x + dx} ${HOME2.y} ${HOME2.z} minecraft:${color}_bed[facing=north,part=head]`)
    await rc(`setblock ${HOME2.x + dx} ${HOME2.y} ${HOME2.z + 1} minecraft:${color}_bed[facing=north,part=foot]`)
  }
  await until(() => rowan.findBlocks({ matching: b => /_bed$/.test(b.name), maxDistance: 24, count: 16 }).length >= 10, 5000, 'new beds visible')
  await rc('give Rowan minecraft:bread 16')
  await until(() => rowan.inventory.count(rowan.registry.itemsByName.bread.id) === 32, 5000, 'bread arrived')
  engine._observeInventories()
  const w = rpc['life.welcome']({ householdId: pr.householdId, name: 'Ivy' })
  assert.equal(w.beds, 2); assert.deepEqual(w.citizen.guardians, ['Wren']); assert.equal(w.citizen.generation, 2)
  const r = await rpc['life.render']()
  assert.equal(r.citizens.filter(c => c.rendered).length, 2, JSON.stringify(r.citizens))
  assert.match(await rc('execute if entity @e[type=minecraft:mannequin,tag=zmf.cit]'), /Count: 2\b/)

  // Reload: a fresh engine on the same save sees the same people, generations and links.
  engine.saveAll()
  const again = new Engine({ dataDir: engine.dataDir, keychain: memoryKeychain() })
  const tree = again.life.tree()
  const gen = Object.fromEntries(tree.nodes.map(n => [n.id, n.generation]))
  assert.equal(gen.Asher, 0); assert.equal(gen.Wren, 1); assert.equal(gen.Ivy, 2)
  assert.ok(tree.edges.some(e => e.type === 'guardian' && e.from === 'Kai' && e.to === 'Wren'))
  assert.ok(tree.edges.some(e => e.type === 'guardian' && e.from === 'Wren' && e.to === 'Ivy'))
  assert.deepEqual(again.life.person('Wren').dna, engine.life.person('Wren').dna)
  assert.equal(again.life.person('Ivy').entityTag, engine.life.person('Ivy').entityTag)
  record('C3', 'passed', { days: [day0, engine.gameDay()], wren: { stage: 'adult', profession: 'laborer', scale: 1 }, household: pr.name, simulatedAnswer: pr.simulated, grandchild: { name: 'Ivy', generation: 2, guardians: ['Wren'], beds: w.beds, reserve: `${w.reservation.count} ${w.reservation.item}` }, renderedOnServer: 2, reload: 'generations, guardian links, traits and entity tags identical', fixtures: 'time add by console; beds by setblock; bread by give' })
})
