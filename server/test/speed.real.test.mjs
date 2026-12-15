// Universal Chronos speed controller (V0.3.0) against the official Minecraft Java 26.4 server.
//
//   ZMF_MC_SERVER_JAR=/path/server-26.4.jar ZMF_JAVA=/path/java25 ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node --test server/test/speed.real.test.mjs
//
// Real: the server's RCON listener and its login check, the engine's RCON client and RPCs, the
// vanilla /tick rate, /tick freeze and /tick query commands, the tick-rate packet the server sends
// to every client, and the server's own tick-time measurement.
// Fixtures (labelled): offline-mode clients; "Zachary" is a scripted stand-in for a human player;
// the RCON password is random per run and lives only in the test's memory keychain.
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
import { Rcon, parseTickQuery } from '../../engine/src/server/rcon.js'
import { ChronosSpeed } from '../../engine/src/server/speed.js'
import { PlanExecutor } from '../../engine/src/build/executor.js'
import { makePlan } from '../../engine/src/build/planner.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')

const JAR = process.env.ZMF_MC_SERVER_JAR
const REPORT = process.env.ZMF_REPORT_SPEED || path.join(ROOT, 'reports/real-server-speed.json')
const skip = !JAR ? 'ZMF_MC_SERVER_JAR not set' : false
const results = []
const record = (id, status, detail) => results.push({ id, status, detail })
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function until (fn, ms = 15000, what = 'condition') { const t = Date.now(); while (Date.now() - t < ms) { const v = await fn(); if (v) return v; await sleep(100) } throw new Error('timeout: ' + what) }

const PASSWORD = crypto.randomBytes(18).toString('base64url')
let server; let rconPort; let engine; let dataDir; let srvId; let asher
const seen = { Asher: [], Zachary: [] }

function join (name) {
  return new Promise((resolve, reject) => {
    const b = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: name, version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    b._client.on('set_ticking_state', p => seen[name].push({ t: Date.now(), rate: p.tick_rate, frozen: p.is_frozen }))
    b.once('spawn', () => resolve(b)); b.once('kicked', r => reject(new Error(JSON.stringify(r)))); b.once('error', reject)
  })
}
const query = async () => parseTickQuery(await engine.rpc()['rcon.command']({ serverId: srvId, command: 'tick query' }).then(r => r.output))

before(async () => {
  if (skip) return
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-speed-'))
  rconPort = await freePort()
  server = new TestServer({ dir, jar: JAR, port: await freePort(), extraProps: { 'enable-rcon': 'true', 'rcon.port': String(rconPort), 'rcon.password': PASSWORD } })
  server.prepare()
  // Load fixture (test only): a datapack whose tick function does ~30,000 scoreboard operations
  // while #load zmf.load is 1, so every tick costs real server time.
  const fx = path.join(dir, 'world/datapacks/zmf_load_fixture')
  fs.mkdirSync(path.join(fx, 'data/fixture/function'), { recursive: true }); fs.mkdirSync(path.join(fx, 'data/minecraft/tags/function'), { recursive: true })
  fs.writeFileSync(path.join(fx, 'pack.mcmeta'), JSON.stringify({ pack: { description: 'ZMF speed test load fixture', min_format: 129, max_format: 129 } }))
  fs.writeFileSync(path.join(fx, 'data/minecraft/tags/function/tick.json'), JSON.stringify({ values: ['fixture:tick'] }))
  fs.writeFileSync(path.join(fx, 'data/minecraft/tags/function/load.json'), JSON.stringify({ values: ['fixture:load'] }))
  fs.writeFileSync(path.join(fx, 'data/fixture/function/load.mcfunction'), 'scoreboard objectives add zmf.load dummy\n')
  fs.writeFileSync(path.join(fx, 'data/fixture/function/tick.mcfunction'), 'execute if score #load zmf.load matches 1 run function fixture:burn\n')
  fs.writeFileSync(path.join(fx, 'data/fixture/function/burn.mcfunction'), Array.from({ length: 30000 }, (_, i) => `scoreboard players add #b${i % 64} zmf.load 1`).join('\n') + '\n')
  await server.start()
  dataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-speed-engine-'))
  engine = new Engine({ dataDir, keychain: memoryKeychain() })
  srvId = engine.rpc()['servers.save']({ name: 'Speed test', address: '127.0.0.1', port: server.port, hosting: 'self' }).id
  asher = await join('Asher')
})
after(async () => {
  try { asher?.quit() } catch {}
  try { engine?._rconConn?.rcon.close() } catch {}
  await sleep(500)
  if (server) await server.stop()
  if (!skip) { fs.mkdirSync(path.dirname(REPORT), { recursive: true }); fs.writeFileSync(REPORT, JSON.stringify({ minecraft: '26.4', protocol: 778, when: new Date().toISOString(), results }, null, 2)) }
})

test('S1 administrator gate: RCON must be enabled, confirmed and authenticated', { skip }, async () => {
  const rpc = engine.rpc()
  await assert.rejects(rpc['speed.set']({ requested: { world: 2 } }), /RCON is not enabled/)
  await rpc['rcon.configure']({ serverId: srvId, enabled: true, port: rconPort, administrator: false, password: 'wrong-' + PASSWORD })
  await assert.rejects(rpc['speed.set']({ requested: { world: 2 } }), /administrator/)
  await rpc['rcon.configure']({ serverId: srvId, enabled: true, port: rconPort, administrator: true })
  await assert.rejects(rpc['speed.set']({ requested: { world: 2 } }), /authentication failed/)
  const saved = await rpc['rcon.configure']({ serverId: srvId, enabled: true, port: rconPort, administrator: true, password: PASSWORD })
  assert.equal(saved.passwordSaved, true)
  // The password is in the keychain only, never in the saved server profiles.
  const files = fs.readdirSync(path.join(dataDir, 'state')).map(f => fs.readFileSync(path.join(dataDir, 'state', f), 'utf8'))
  assert.ok(!files.some(t => t.includes(PASSWORD)), 'password written to engine state')
  const aternos = new Engine({ dataDir: fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-speed-aternos-')), keychain: memoryKeychain() })
  const at = aternos.rpc()['servers.save']({ address: 'example.aternos.me' })
  assert.equal(at.hosting, 'aternos')
  await assert.rejects(aternos.rpc()['speed.set']({ requested: { world: 2 } }), /Aternos does not provide RCON/)
  const t = await rpc['rcon.test']({ serverId: srvId })
  assert.match(t.list, /Asher/)
  record('S1', 'passed', { refusals: ['rcon disabled', 'not administrator', 'wrong password', 'aternos'], list: t.list })
})

test('S2 requested world rate reaches the server and every client', { skip }, async () => {
  const rpc = engine.rpc()
  const v = await rpc['speed.set']({ mode: 'strict', requested: { world: 5 } })
  assert.equal(v.applied.world, 3, 'strict survival caps the world at 3x')
  assert.ok(v.reasons.some(r => /capped at 3/.test(r)))
  let q = await query()
  assert.equal(q.targetRate, 60)
  await until(() => seen.Asher.at(-1)?.rate === 60, 5000, 'client told 60 tps')
  const v2 = await rpc['speed.set']({ mode: 'engineering', requested: { world: 10 } })
  assert.equal(v2.applied.world, 10)
  q = await query()
  assert.equal(q.targetRate, 200)
  await until(() => seen.Asher.at(-1)?.rate === 200, 5000, 'client told 200 tps')
  // Game time advances faster in real time: measure it.
  const gt = async () => Number(/(\d+)/.exec((await rpc['rcon.command']({ serverId: srvId, command: 'time query gametime' })).output)[1])
  const a = await gt(); const ta = Date.now(); await sleep(3000); const b = await gt(); const tb = Date.now()
  const tps = (b - a) / ((tb - ta) / 1000)
  assert.ok(tps > 60, `game time advanced at ${tps.toFixed(1)} ticks/s`)
  await rpc['speed.sample'](); await sleep(1500)
  const s = await rpc['speed.sample']()
  assert.equal(s.requested, 10)
  assert.ok(s.msPerTick != null && s.achieved > 0)
  record('S2', 'passed', { strictCap: 3, engineeringTarget: q.targetRate, measuredTicksPerSecond: Math.round(tps), serverMsPerTick: s.msPerTick, achievedMultiplier: s.achieved, clientPackets: seen.Asher.slice(-2) })
})

test('S3 a human joining holds the world at 1x; leaving restores the request', { skip }, async () => {
  // Engine-side detection needs connected AI clients; here the controller reads the player list
  // the AI player Asher sees on the server.
  const rcon = new Rcon({ host: '127.0.0.1', port: rconPort, password: PASSWORD })
  const humans = () => Object.keys(asher.players).filter(n => n !== 'Asher')
  const ctl = new ChronosSpeed({ getRcon: async () => rcon, humansOnline: humans })
  await ctl.set({ mode: 'engineering', requested: { world: 10 } })
  assert.equal(parseTickQuery(await rcon.command('tick query')).targetRate, 200)
  const zach = await join('Zachary')
  await until(() => humans().includes('Zachary'), 5000, 'Zachary listed')
  const held = await ctl.onHumans()
  assert.equal(held.applied.world, 1)
  assert.equal(parseTickQuery(await rcon.command('tick query')).targetRate, 20)
  await until(() => seen.Zachary.at(-1)?.rate === 20, 5000, 'human client at 20 tps')
  zach.quit()
  await until(() => !humans().includes('Zachary'), 8000, 'Zachary left')
  const back = await ctl.onHumans()
  assert.equal(back.applied.world, 10)
  assert.equal(parseTickQuery(await rcon.command('tick query')).targetRate, 200)
  rcon.close()
  record('S3', 'passed', { heldTo: 1, humanClientPackets: seen.Zachary.map(p => ({ ms: p.t - seen.Zachary[0].t, rate: p.rate })), restoredTo: 10, note: 'Zachary is a scripted stand-in for a human player.' })
})

test('S4 0x freezes the world; restore returns to normal speed', { skip }, async () => {
  const rpc = engine.rpc()
  const v = await rpc['speed.set']({ requested: { world: 0 } })
  assert.equal(v.applied.world, 0)
  assert.equal((await query()).frozen, true)
  await until(() => seen.Asher.at(-1)?.frozen === true, 5000, 'client told frozen')
  const r = await rpc['speed.restore']()
  assert.equal(r.applied.world, 1)
  const q = await query()
  assert.equal(q.frozen, false); assert.equal(q.targetRate, 20)
  record('S4', 'passed', { frozen: true, restored: q.targetRate })
})

test('S5 auto-throttle follows the measured rate under load at 100x', { skip }, async () => {
  const rpc = engine.rpc()
  const cmd = command => rpc['rcon.command']({ serverId: srvId, command }).then(r => r.output)
  await cmd('scoreboard players set #load zmf.load 1')
  const v = await rpc['speed.set']({ mode: 'fastforward', requested: { world: 100 } })
  assert.equal(v.applied.world, 100)
  const samples = []
  for (let i = 0; i < 8 && !rpc['speed.state']().throttledTo; i++) { await sleep(2000); samples.push(await rpc['speed.sample']()) }
  const st = rpc['speed.state']()
  const measured = samples.filter(s => s.basis.startsWith('game time')).map(s => s.achieved)
  // Whatever the server reached is reported as measured; if it fell below 85 % of the applied
  // rate three times in a row the controller must have lowered the applied rate to what it saw.
  if (st.throttledTo != null) {
    assert.ok(st.applied.world <= Math.max(...measured.slice(-3)), 'throttled to no more than measured')
    assert.equal(st.requested.world, 100, 'the request is kept; only the applied rate changes')
  } else assert.ok(measured.slice(-3).every(a => a >= 85), 'not throttled although the server fell behind')
  await rpc['speed.restore']()
  await cmd('scoreboard players set #load zmf.load 0')
  record('S5', 'passed', { requested: 100, measuredMultipliers: measured, msPerTick: samples.map(s => s.msPerTick), throttledTo: st.throttledTo, appliedAfter: st.applied.world, load: 'test datapack: 30,000 scoreboard operations per tick (fixture)' })
})

// Tests 06/07: building while accelerated. Fixtures (labelled): a glass work platform made by
// console, 64 cobblestone given by console, Asher teleported onto the platform.
test('S6 accelerated construction consumes real materials and creates nothing', { skip, timeout: 180000 }, async () => {
  const rpc = engine.rpc()
  const cmd = command => rpc['rcon.command']({ serverId: srvId, command }).then(r => r.output)
  await cmd('fill 0 64 0 6 64 6 minecraft:glass')
  await cmd('tp Asher 3 65 2')
  await cmd('clear Asher')
  await cmd('give Asher minecraft:cobblestone 64')
  const cobble = () => asher.inventory.count(asher.registry.itemsByName.cobblestone.id)
  await until(() => cobble() === 64, 10000, 'cobblestone arrived')
  await sleep(1000) // let late inventory packets settle (seen once while another server loaded the host)
  assert.equal(cobble(), 64, 'inventory changed after the give')
  await until(() => asher.entity.onGround, 10000, 'Asher standing on the platform')
  rpc['settings.set']({ buildPace: 'steady' })
  const paceAt1 = engine.buildPause()
  await rpc['speed.set']({ mode: 'engineering', requested: { world: 10, construction: 10 } })
  const tq = await query()
  assert.equal(tq.targetRate, 200, 'world not at 10x on the server')
  const paceAt10 = engine.buildPause()
  assert.equal(paceAt1, 600); assert.equal(paceAt10, 60)
  // A 3 x 2 wall at the platform edge, built from Asher's own inventory.
  const layout = { blocks: [[1, 1, 5], [2, 1, 5], [3, 1, 5], [1, 2, 5], [2, 2, 5], [3, 2, 5]].map(([x, y, z]) => [x, y, z, 'minecraft:cobblestone']) }
  const plan = makePlan(layout, { x: 0, y: 64, z: 0 }, { isSolidAt: (x, y, z) => asher.blockAt(new (asher.entity.position.constructor)(x, y, z))?.boundingBox === 'block' })
  assert.equal(plan.materials['minecraft:cobblestone'], 6)
  const t0 = Date.now()
  const res = await new PlanExecutor(asher, { pace: () => engine.buildPause() }).run(plan)
  const ms = Date.now() - t0
  assert.ok(res.done, `wall not finished: ${res.stopReason || JSON.stringify(res.failed?.slice(0, 3))}; inventory: ${JSON.stringify(asher.inventory.items().map(i => [i.name, i.count, i.slot]))}; held: ${asher.heldItem?.name}; actions: ${JSON.stringify(plan.actions.slice(0, 2))}`)
  await sleep(1500)
  let onServer = 0
  for (const [x, y, z] of layout.blocks) {
    const out = await cmd(`execute if block ${x} ${64 + y} ${z} minecraft:cobblestone`)
    if (/passed/i.test(out)) onServer++
  }
  // Conservation: blocks on the server + cobblestone left = what was given. No item appeared.
  const left = cobble()
  const dropped = await cmd('execute if entity @e[type=minecraft:item]')
  assert.equal(onServer, 6, 'server does not show all six blocks')
  assert.equal(left, 58, 'inventory not reduced by exactly the bill')
  assert.equal(onServer + left, 64, 'material count not conserved')
  assert.match(dropped, /failed/i, 'loose items appeared in the world')
  await rpc['speed.restore']()
  record('S6', 'passed', { worldTargetTicksPerSecond: tq.targetRate, constructionMultiplier: 10, pauseMsAt1x: paceAt1, pauseMsAt10x: paceAt10, buildMs: ms, given: 64, placedOnServer: onServer, leftInInventory: left, looseItems: 0, fixtures: 'glass platform, 64 cobblestone and teleport by console' })
})

// Test 21: a simulated crash. The Java process is killed (SIGKILL, no shutdown save) after the
// server's normal save; the engine must reconnect RCON by itself, notice that the restarted
// server is back at 20 ticks/s and send the applied rate again; saved blocks must be intact.
test('S7 recovery from a server crash', { skip, timeout: 300000 }, async () => {
  const rpc = engine.rpc()
  const cmd = command => rpc['rcon.command']({ serverId: srvId, command }).then(r => r.output)
  await rpc['speed.set']({ mode: 'engineering', requested: { world: 10, construction: 1 } })
  assert.equal((await query()).targetRate, 200)
  await cmd('save-all') // what the server's periodic autosave does
  await sleep(3000)
  try { asher.quit() } catch {}
  server.proc.kill('SIGKILL')
  const code = await server.exited
  server.prepare({ fresh: false })
  await server.start()
  asher = await join('Asher')
  // First sample after the crash: RCON reconnects, the server reports 20 ticks/s, ZMF re-applies.
  const s = await rpc['speed.sample']()
  assert.equal(s.drift?.action, 're-applied', `no drift detected: ${JSON.stringify(s).slice(0, 300)}`)
  assert.equal((await query()).targetRate, 200, 'applied rate not restored on the server')
  let wall = 0
  for (const [x, y, z] of [[1, 1, 5], [2, 1, 5], [3, 1, 5], [1, 2, 5], [2, 2, 5], [3, 2, 5]]) if (/passed/i.test(await cmd(`execute if block ${x} ${64 + y} ${z} minecraft:cobblestone`))) wall++
  assert.equal(wall, 6, 'saved blocks lost after the crash')
  await rpc['speed.restore']()
  assert.equal((await query()).targetRate, 20)
  record('S7', 'passed', { killedWith: 'SIGKILL', exitCode: code, rconReconnected: true, drift: s.drift, worldRateAfterRecovery: 200, savedWallBlocksIntact: wall, note: 'Blocks placed after the last save would be lost, as in any Minecraft crash; the save before the kill stands in for the periodic autosave.' })
})
