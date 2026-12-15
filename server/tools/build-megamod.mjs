#!/usr/bin/env node
// Builds ZMF-OneBlockUniverse-MegaMod.jar: a resource-only Fabric mod for Minecraft 26.4 that
// carries the ZMF datapack (data/) and resource pack (assets/). It contains no Java code: every
// ZMF mechanic is vanilla commands, recipes and worldgen, so the same content also works as a plain
// datapack on unmodded servers. Fabric loads mod data through Fabric API's resource loader, so
// Fabric API is a declared dependency. CI starts a real Fabric 26.4 server with this jar.
//   node server/tools/build-megamod.mjs [out.jar]
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../..')
const dist = path.join(root, 'server/dist')
const VERSION = JSON.parse(fs.readFileSync(path.join(root, 'engine/package.json'), 'utf8')).version
const DP = path.join(dist, 'datapack/zmf_one_block_earth')
const RP = path.join(dist, 'resourcepack/zmf_one_block_earth_resources')
for (const d of [DP, RP]) if (!fs.existsSync(d)) throw new Error(`build the datapack and resource pack first (${d} missing)`)
const out = path.resolve(process.argv[2] || path.join(dist, 'release/ZMF-OneBlockUniverse-MegaMod.jar'))
const stage = path.join(dist, 'stage/megamod')
fs.rmSync(stage, { recursive: true, force: true }); fs.mkdirSync(stage, { recursive: true })
fs.cpSync(path.join(DP, 'data'), path.join(stage, 'data'), { recursive: true })
fs.cpSync(path.join(RP, 'assets'), path.join(stage, 'assets'), { recursive: true })
fs.mkdirSync(path.join(stage, 'META-INF'), { recursive: true })
fs.writeFileSync(path.join(stage, 'META-INF/MANIFEST.MF'), 'Manifest-Version: 1.0\r\n\r\n')
fs.writeFileSync(path.join(stage, 'fabric.mod.json'), JSON.stringify({
  schemaVersion: 1,
  id: 'zmf_universe',
  version: VERSION,
  name: 'ZMF One Block Universe',
  description: 'One Block Earth and One Block Universe content for Minecraft Java 26.4 (data and resources only; no code).',
  license: JSON.parse(fs.readFileSync(path.join(root, 'engine/package.json'), 'utf8')).license,
  environment: '*',
  depends: { fabricloader: '>=0.17.0', minecraft: '~26.4', 'fabric-resource-loader-v0': '*' }
}, null, 2))
fs.mkdirSync(path.dirname(out), { recursive: true }); fs.rmSync(out, { force: true })
execFileSync('zip', ['-qr', '-X', out, 'META-INF', 'fabric.mod.json', 'data', 'assets'], { cwd: stage, stdio: 'inherit' })
console.log(`${path.basename(out)}  ${fs.statSync(out).size} bytes`)
