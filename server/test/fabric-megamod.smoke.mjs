#!/usr/bin/env node
// Starts a real Fabric 26.4 dedicated server with Fabric API and ZMF-OneBlockUniverse-MegaMod.jar,
// then checks through the server console that the mod's data loaded: the ZMF objectives exist,
// the zmf:moon dimension exists and a ZMF function runs.
//   ZMF_MEGAMOD=server/dist/release/ZMF-OneBlockUniverse-MegaMod.jar ZMF_ACCEPT_MINECRAFT_EULA=1 \
//     node server/test/fabric-megamod.smoke.mjs [report.json]
// Downloads: the Fabric server launcher (meta.fabricmc.net), which fetches Minecraft 26.4 from
// Mojang and the Fabric libraries itself; Fabric API from Modrinth. Nothing is redistributed.
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { TestServer, freePort } from './harness.mjs'

const MC = '26.4'
const REPORT = process.argv[2] || 'reports/fabric-megamod.json'
const jar = process.env.ZMF_MEGAMOD
if (!jar || !fs.existsSync(jar)) throw new Error('set ZMF_MEGAMOD to the built jar')
const get = async (url) => { const r = await fetch(url, { headers: { 'user-agent': 'zmf-ci-smoke' } }); if (!r.ok) throw new Error(`${url}: ${r.status}`); return r }
const result = { minecraft: MC, when: new Date().toISOString(), checks: [] }
const check = (name, ok, detail) => { result.checks.push({ name, status: ok ? 'passed' : 'failed', detail }); if (!ok) throw new Error(`${name}: ${detail}`) }

let server
try {
  const loader = (await (await get(`https://meta.fabricmc.net/v2/versions/loader/${MC}`)).json()).find(v => v.loader.stable)?.loader.version
  const installer = (await (await get('https://meta.fabricmc.net/v2/versions/installer')).json()).find(v => v.stable)?.version
  if (!loader || !installer) throw new Error('no stable Fabric loader/installer for ' + MC)
  const api = (await (await get(`https://api.modrinth.com/v2/project/fabric-api/version?game_versions=${encodeURIComponent(JSON.stringify([MC]))}&loaders=${encodeURIComponent('["fabric"]')}`)).json())[0]
  if (!api) throw new Error('no Fabric API build for ' + MC)
  const apiFile = api.files.find(f => f.primary) || api.files[0]
  Object.assign(result, { fabricLoader: loader, fabricInstaller: installer, fabricApi: api.version_number })
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-fabric-'))
  server = new TestServer({ dir, jar: path.join(dir, 'fabric-server-launch.jar'), port: await freePort() })
  server.prepare()
  fs.writeFileSync(server.jar, Buffer.from(await (await get(`https://meta.fabricmc.net/v2/versions/loader/${MC}/${loader}/${installer}/server/jar`)).arrayBuffer()))
  fs.mkdirSync(path.join(dir, 'mods'), { recursive: true })
  fs.writeFileSync(path.join(dir, 'mods', apiFile.filename), Buffer.from(await (await get(apiFile.url)).arrayBuffer()))
  fs.copyFileSync(jar, path.join(dir, 'mods', path.basename(jar)))
  await server.start(600000)
  const mods = server.lines.filter(l => /Loading \d+ mods|zmf_universe/.test(l)).slice(0, 6)
  check('Fabric loaded zmf_universe', mods.some(l => /zmf_universe/.test(l)), mods.join(' | ') || 'no mod list line')
  const objectives = await server.query('scoreboard objectives list', /There (?:are|is) \d+ objective.*|There are no objectives/)
  check('ZMF objectives created by the mod data', /zmf\.o2/.test(objectives[0]), objectives[0].slice(0, 200))
  const moon = await server.query('execute in zmf:moon run forceload add 0 0', /Marked chunk|Unknown|Invalid|No dimension/)
  check('zmf:moon dimension exists', /Marked chunk/.test(moon[0]), moon[0])
  const fn = await server.query('function zmf:universe/test_recipes', /Running function|Executed \d+ command|Unknown function/)
  check('ZMF function runs', !/Unknown function/.test(fn[0]), fn[0])
  result.ok = true
} catch (e) {
  result.ok = false; result.error = e.message
  if (server) result.serverLogTail = server.lines.slice(-40)
  process.exitCode = 1
} finally {
  if (server?.proc) await server.stop().catch(() => {})
  fs.mkdirSync(path.dirname(path.resolve(REPORT)), { recursive: true })
  fs.writeFileSync(REPORT, JSON.stringify(result, null, 2))
  console.log(JSON.stringify(result, null, 2))
}
