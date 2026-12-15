#!/usr/bin/env node
// Packages the server-side release artifacts (V0.2.0 One Block Earth names and V0.3.0 Universe names) into server/dist/release/.
// Each zip is produced only if the step that builds its contents succeeded; any failure stops
// the script with a non-zero exit code so CI does not upload partial artifacts.
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import { loadAges, loadGarments, loadCurrencies, loadPhases } from '../../engine/src/content/index.js'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../..')
const dist = path.join(root, 'server/dist')
const rel = path.join(dist, 'release')
const stage = path.join(dist, 'stage')
const VERSION = JSON.parse(fs.readFileSync(path.join(root, 'engine/package.json'), 'utf8')).version
const run = (cmd, args, opts = {}) => execFileSync(cmd, args, { stdio: 'inherit', ...opts })
const node = (script, args = []) => run(process.execPath, [path.join(here, script), ...args])

node('build-datapack.mjs', process.env.ZMF_MC_REPORTS ? ['--reports', process.env.ZMF_MC_REPORTS] : [])
node('build-resourcepack.mjs')
fs.rmSync(rel, { recursive: true, force: true }); fs.rmSync(stage, { recursive: true, force: true })
fs.mkdirSync(rel, { recursive: true })

const DP = path.join(dist, 'datapack/zmf_one_block_earth')
const RP = path.join(dist, 'resourcepack/zmf_one_block_earth_resources')
const copy = (src, dst) => fs.cpSync(src, dst, { recursive: true })
const write = (p, s) => { fs.mkdirSync(path.dirname(p), { recursive: true }); fs.writeFileSync(p, s) }
function zipDir (dir, out) { // zip the CONTENTS of dir (so pack.mcmeta etc. sit at the zip root)
  const target = path.join(rel, out)
  run('zip', ['-qr', '-X', target, '.'], { cwd: dir })
  return target
}
const readme = name => fs.readFileSync(path.join(root, 'server/docs', name), 'utf8').replaceAll('{{VERSION}}', VERSION)

// Resource pack (zipped with pack.mcmeta at the root, as Minecraft expects).
const rpZip = zipDir(RP, 'ZMF-OneBlockEarth-ResourcePack.zip')

// Server pack.
const s = path.join(stage, 'server')
copy(DP, path.join(s, 'datapack/zmf_one_block_earth'))
fs.mkdirSync(path.join(s, 'resourcepack'), { recursive: true }); fs.copyFileSync(rpZip, path.join(s, 'resourcepack/ZMF-OneBlockEarth-ResourcePack.zip'))
copy(path.join(root, 'server/config/server.properties.example'), path.join(s, 'server.properties.example'))
write(path.join(s, 'README.md'), readme('SERVER.md'))
fs.copyFileSync(path.join(dist, 'datapack-manifest.json'), path.join(s, 'datapack-manifest.json'))
zipDir(s, 'ZMF-OneBlockEarth-26.4-Server.zip')

// Client pack (vanilla 26.4 client + optional resource pack; no client mod is required or included).
const c = path.join(stage, 'client')
fs.mkdirSync(c, { recursive: true }); fs.copyFileSync(rpZip, path.join(c, 'ZMF-OneBlockEarth-ResourcePack.zip'))
write(path.join(c, 'README.md'), readme('CLIENT.md'))
zipDir(c, 'ZMF-OneBlockEarth-26.4-Client.zip')

// Installers.
for (const os of ['windows', 'linux']) {
  const d = path.join(stage, `installer-${os}`)
  copy(DP, path.join(d, 'datapack/zmf_one_block_earth'))
  fs.mkdirSync(path.join(d, 'resourcepack'), { recursive: true }); fs.copyFileSync(rpZip, path.join(d, 'resourcepack/ZMF-OneBlockEarth-ResourcePack.zip'))
  const files = os === 'windows' ? ['install-windows.ps1', 'install-windows.cmd'] : ['install-linux.sh']
  for (const f of files) fs.copyFileSync(path.join(root, 'server/installer', f), path.join(d, f))
  if (os === 'linux') fs.chmodSync(path.join(d, 'install-linux.sh'), 0o755)
  write(path.join(d, 'README.md'), readme('INSTALLER.md'))
  zipDir(d, `ZMF-OneBlockEarth-${os === 'windows' ? 'Windows' : 'Linux'}-Installer.zip`)
}

// Blueprints (farm and geographic construction blueprints; instructions, not pre-built terrain).
const b = path.join(stage, 'blueprints')
for (const sub of ['farms', 'geo']) {
  const src = path.join(root, 'content', sub)
  const n = fs.existsSync(src) ? fs.readdirSync(src).filter(f => f.endsWith('.json')).length : 0
  if (!n) throw new Error(`no ${sub} blueprints in content/${sub}`)
  copy(src, path.join(b, sub))
}
write(path.join(b, 'README.md'), readme('BLUEPRINTS.md'))
zipDir(b, 'ZMF-OneBlockEarth-Blueprints.zip')

// Historical catalog: the age, clothing and currency content plus a readable catalogue.
const h = path.join(stage, 'catalog')
for (const sub of ['ages', 'wardrobe', 'economy']) copy(path.join(root, 'content', sub), path.join(h, sub))
const { ages, tracks } = loadAges(); const { garments, collections } = loadGarments(); const cur = loadCurrencies()
const yr = y => (y === null || y === undefined ? 'undated' : y < 0 ? `${-y} BCE` : `${y} CE`)
let md = `# ZMF One Block Earth ${VERSION} - Historical Catalogue\n\nGenerated from the content packs. Dates are shown with their certainty; biblical-narrative ages carry their own labels.\n\n## Tracks\n\n`
for (const t of tracks) md += `- **${t.name}** (${t.layer}): ${t.ages.map(a => ages.get(a).name).join(' → ')}\n`
md += '\n## Ages\n\n| Age | Dates | Precision | Clothing | Currency | Milestones |\n|---|---|---|---|---|---|\n'
for (const a of ages.values()) md += `| ${a.name} | ${yr(a.dates.start)} – ${yr(a.dates.end)} | ${a.dates.precision} | ${a.clothing} | ${a.currency} | ${(a.milestones || []).map(m => m.label).join('; ')} |\n`
md += `\n## Clothing (${collections.length} collections, ${new Set(garments.map(g => g.collection + g.design)).size} designs, ${garments.length} garment definitions)\n\n`
for (const col of collections) md += `- **${col.name}** (${col.certainty}): ${col.garments.map(g => g.name).join(', ')}${col.note ? `\n  - ${col.note}` : ''}\n`
md += '\n## Currencies (fictional game systems)\n\n'
for (const cc of cur.currencies) md += `- **${cc.name}** — smallest unit: ${cc.minor}. ${cc.historical || cc.note || ''}\n${cc.units.map(u => `  - ${u.name}: ${u.value} ${cc.minor}${u.coin ? ` (minted from ${u.nuggets} × ${u.backing ? 'paper + gold nugget' : u.item.replace('minecraft:', '')})` : ' (weight/unit of account)'}`).join('\n')}\n`
write(path.join(h, 'CATALOG.md'), md)
zipDir(h, 'ZMF-OneBlockEarth-HistoricalCatalog.zip')

// ---------------- V0.3.0: One Block Universe ----------------
const us = path.join(stage, 'universe-server')
copy(s, us)
write(path.join(us, 'README.md'), readme('UNIVERSE_SERVER.md'))
write(path.join(us, 'README-ONE-BLOCK-EARTH.md'), readme('SERVER.md'))
zipDir(us, 'ZMF-OneBlockUniverse-26.4-Server.zip')

const uc = path.join(stage, 'universe-client')
fs.mkdirSync(uc, { recursive: true }); fs.copyFileSync(rpZip, path.join(uc, 'ZMF-UniverseResourcePack.zip'))
write(path.join(uc, 'README.md'), readme('CLIENT.md'))
zipDir(uc, 'ZMF-OneBlockUniverse-26.4-Client.zip')
fs.copyFileSync(rpZip, path.join(rel, 'ZMF-UniverseResourcePack.zip'))

node('build-megamod.mjs', [path.join(rel, 'ZMF-OneBlockUniverse-MegaMod.jar')])

const geo = path.join(stage, 'earth-geo')
copy(path.join(root, 'content/geo'), path.join(geo, 'geo'))
write(path.join(geo, 'README.md'), `# ZMF Earth geographic starter data ${VERSION}\n\nRegional blueprints (heights, surface and water per block column) for the Earth construction projects, and their milestones. These are build instructions, not pre-built terrain: every block is placed by a player from inventory. Attribution for each source is inside each blueprint file. Only the listed regions exist; the rest of the Earth is not generated.\n`)
zipDir(geo, 'ZMF-EarthGeo-StarterData.zip')

const cos = path.join(stage, 'cosmos')
copy(path.join(root, 'content/cosmos'), path.join(cos, 'cosmos'))
const atlas = JSON.parse(fs.readFileSync(path.join(root, 'content/cosmos/solar-system.json'), 'utf8'))
let cm = `# ZMF Cosmos starter catalog ${VERSION}\n\n${atlas.note}\n\n## Accuracy classes\n\n${Object.entries(atlas.classes).map(([k, v]) => `- **${k}**: ${v}`).join('\n')}\n\n## Bodies\n\n| Body | Type | Radius (km) | Gravity (m/s²) | Status | Class | Source |\n|---|---|---|---|---|---|---|\n`
for (const b of atlas.bodies) cm += `| ${b.name} | ${b.type} | ${b.radiusKm} | ${b.gravityMs2 ?? '—'} | ${b.status} | ${b.class} | ${atlas.sources[b.source]} |\n`
cm += `\n## Travel modes\n\n${atlas.travelModes.map(t => `- **${t.name}** (class ${t.class}, ${t.available ? 'available' : 'not available in this version'}): ${t.note}`).join('\n')}\n`
write(path.join(cos, 'CATALOG.md'), cm)
zipDir(cos, 'ZMF-Cosmos-StarterCatalog.zip')

const docsDir = path.join(stage, 'docs')
fs.mkdirSync(docsDir, { recursive: true })
for (const f of fs.readdirSync(path.join(root, 'docs')).filter(f => f.endsWith('.md'))) fs.copyFileSync(path.join(root, 'docs', f), path.join(docsDir, f))
for (const f of fs.readdirSync(path.join(root, 'server/docs')).filter(f => f.endsWith('.md'))) write(path.join(docsDir, 'server', f), readme(f))
if (fs.existsSync(path.join(root, 'docs/evidence'))) copy(path.join(root, 'docs/evidence'), path.join(docsDir, 'evidence'))
zipDir(docsDir, 'ZMF-Universe-Documentation.zip')

const out = fs.readdirSync(rel).map(f => ({ file: f, bytes: fs.statSync(path.join(rel, f)).size }))
fs.writeFileSync(path.join(rel, 'artifacts.json'), JSON.stringify({ version: VERSION, minecraft: '26.4', phases: loadPhases().phases.length, artifacts: out }, null, 2))
console.log(out.map(o => `${o.file}  ${o.bytes} bytes`).join('\n'))
