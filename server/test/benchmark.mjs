#!/usr/bin/env node
// Host benchmark of the engine's per-player cost with 1, 3 and 5 AI clients on the official
// Minecraft 26.4 server (Test O). This measures the Node engine on the machine it runs on - it is
// NOT an iPhone measurement and says nothing about device heat or the on-device model.
//
//   ZMF_MC_SERVER_JAR=… ZMF_ACCEPT_MINECRAFT_EULA=1 node --expose-gc server/test/benchmark.mjs [out.json]
//
// Fixtures: offline-mode server on 127.0.0.1 (no Microsoft accounts in CI); normal terrain world
// (so the POV meshes are representative), view distance 4 per client.
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { createRequire } from 'node:module'
import { monitorEventLoopDelay, performance } from 'node:perf_hooks'
import { TestServer, freePort, ROOT } from './harness.mjs'
import { PovFeed } from '../../engine/src/render/povFeed.js'
import { POV_PROFILES } from '../../engine/src/render/povProfiles.js'

const require = createRequire(path.join(ROOT, 'engine/package.json'))
const mineflayer = require('mineflayer')
const JAR = process.env.ZMF_MC_SERVER_JAR
if (!JAR) { console.error('ZMF_MC_SERVER_JAR not set'); process.exit(2) }
const OUT = process.argv[2] || path.join(ROOT, 'reports/benchmark-host.json')
const sleep = ms => new Promise(r => setTimeout(r, ms))
const NAMES = ['Asher', 'Kai', 'Rowan', 'Theo', 'Jasper']
const mb = n => Math.round(n / 1048576 * 10) / 10
const pct = (a, p) => { const s = [...a].sort((x, y) => x - y); return s.length ? Math.round(s[Math.min(s.length - 1, Math.floor(p * s.length))] * 10) / 10 : null }

const server = new TestServer({ dir: fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-bench-')), jar: JAR, port: await freePort(),
  extraProps: { 'level-type': 'minecraft\\:normal', 'generator-settings': '{}', 'level-seed': '2604', 'view-distance': '4' } })
server.prepare(); await server.start(300000)

function join (name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: '127.0.0.1', port: server.port, username: name, version: '26.4', auth: 'offline', viewDistance: 'tiny' })
    const t = setTimeout(() => reject(new Error(name + ' did not spawn')), 90000)
    bot.once('spawn', () => { clearTimeout(t); resolve(bot) })
    bot.on('error', e => { if (!bot.entity) { clearTimeout(t); reject(e) } })
  })
}

const results = []
const pov = new PovFeed()
let bots = []
global.gc?.(); await sleep(500)
const baseline = process.memoryUsage().rss
for (const n of [1, 3, 5]) {
  while (bots.length < n) {
    const t0 = performance.now()
    const b = await join(NAMES[bots.length])
    const spawnMs = performance.now() - t0
    // Chunk load: wait until the client holds the 9 columns around it.
    const t1 = performance.now()
    await b.waitForChunksToLoad?.().catch(() => {})
    bots.push(Object.assign(b, { spawnMs, chunksMs: performance.now() - t1 }))
    await sleep(1500)
  }
  // Steady state: 20 s with all clients connected, idle AI (no inference here), keep-alives and chunk traffic.
  global.gc?.(); await sleep(1000)
  const h = monitorEventLoopDelay({ resolution: 10 }); h.enable()
  const rtt = []
  for (let i = 0; i < 10; i++) {
    const [a, b] = [bots[0], bots[bots.length - 1]]
    const msg = `bench ${n} ${i}`
    const t0 = performance.now()
    const heard = new Promise(resolve => { const f = (u, m) => { if (m === msg) { b.off('chat', f); resolve() } }; b.on('chat', f) })
    a.chat(msg); await Promise.race([heard, sleep(3000)]); rtt.push(performance.now() - t0)
    await sleep(1800)
  }
  h.disable()
  const mem = process.memoryUsage()
  // POV mesh build time per profile for the first client (what the app asks for in Live POV).
  const mesh = {}
  for (const [k, p] of Object.entries(POV_PROFILES)) {
    const times = []; let blocks = 0
    for (let i = 0; i < 5; i++) { const t0 = performance.now(); const m = pov.meshData(bots[0], { radius: p.meshRadius, up: p.meshUp, down: p.meshDown }); times.push(performance.now() - t0); blocks = m.count }
    mesh[k] = { radius: p.meshRadius, visibleBlocks: blocks, medianMs: pct(times, 0.5) }
  }
  results.push({
    clients: n,
    rssMB: mb(mem.rss), rssAboveBaselineMB: mb(mem.rss - baseline), heapUsedMB: mb(mem.heapUsed),
    eventLoopDelayMs: { p50: Math.round(h.percentile(50) / 1e4) / 100, p99: Math.round(h.percentile(99) / 1e4) / 100, max: Math.round(h.max / 1e4) / 100 },
    chatRoundTripMs: { p50: pct(rtt, 0.5), max: Math.round(Math.max(...rtt)) },
    spawnMs: bots.map(b => Math.round(b.spawnMs)),
    povMesh: mesh
  })
  console.log(JSON.stringify(results.at(-1)))
}
for (const b of bots) b.quit()
await sleep(1000); await server.stop()
const report = {
  what: 'Engine-side cost of AI clients on the official Minecraft 26.4 server, measured on a Linux host. Not an iPhone measurement.',
  host: { cpu: os.cpus()[0]?.model, cores: os.cpus().length, memGB: Math.round(os.totalmem() / 1073741824), node: process.version, jitless: process.execArgv.includes('--jitless') },
  when: new Date().toISOString(), baselineRssMB: mb(baseline), results
}
fs.mkdirSync(path.dirname(OUT), { recursive: true }); fs.writeFileSync(OUT, JSON.stringify(report, null, 2))
console.log('wrote', OUT)
process.exit(0)
