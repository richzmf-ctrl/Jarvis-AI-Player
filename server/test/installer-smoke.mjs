#!/usr/bin/env node
// Smoke test for an installed server directory (made by install-linux.sh or install-windows.ps1):
// starts the official server found there, waits for it to finish loading, checks that the ZMF
// One Block Earth datapack is enabled and its source block exists, then stops the server.
//   node server/test/installer-smoke.mjs <installed dir> [java]
// Requires the EULA to have been accepted by whoever ran the installer (eula.txt is checked).
import fs from 'node:fs'
import path from 'node:path'
import { spawn } from 'node:child_process'

const dir = path.resolve(process.argv[2] || '')
const java = process.argv[3] || process.env.ZMF_JAVA || 'java'
const fail = (m) => { console.error(`[smoke] FAILED: ${m}`); process.exitCode = 1 }
for (const f of ['server.jar', 'server.properties', 'eula.txt', 'world/datapacks/zmf_one_block_earth/pack.mcmeta']) {
  if (!fs.existsSync(path.join(dir, f))) { fail(`${f} missing in ${dir}`); process.exit(1) }
}
if (!/eula=true/.test(fs.readFileSync(path.join(dir, 'eula.txt'), 'utf8'))) { fail('EULA not accepted'); process.exit(1) }

const p = spawn(java, ['-Xmx2G', '-jar', 'server.jar', 'nogui'], { cwd: dir, stdio: ['pipe', 'pipe', 'pipe'] })
let out = ''
const seen = (re) => re.test(out)
const waitFor = (re, ms) => new Promise((resolve, reject) => {
  const t0 = Date.now()
  const iv = setInterval(() => {
    if (seen(re)) { clearInterval(iv); resolve() } else if (Date.now() - t0 > ms) { clearInterval(iv); reject(new Error(`timed out waiting for ${re}`)) }
  }, 200)
})
p.stdout.on('data', d => { out += d; process.stdout.write(d) })
p.stderr.on('data', d => { out += d; process.stderr.write(d) })
const send = (c) => p.stdin.write(c + '\n')

try {
  await waitFor(/Done \([\d.,]+s\)!/, 240000)
  send('datapack list enabled')
  await waitFor(/data pack\(s\) enabled/i, 20000)
  if (!/file\/zmf_one_block_earth/.test(out)) fail('ZMF datapack is not enabled')
  else console.log('[smoke] datapack enabled')
  send('execute unless block 0 100 0 minecraft:air run say ZMF_SOURCE_PRESENT')
  await waitFor(/ZMF_SOURCE_PRESENT|Test failed|Unknown/i, 20000).catch(() => {})
  if (!/ZMF_SOURCE_PRESENT/.test(out)) fail('no One Block source block at 0 100 0')
  else console.log('[smoke] One Block source block present')
} catch (e) {
  fail(e.message)
} finally {
  send('stop')
  await new Promise(resolve => { p.on('exit', resolve); setTimeout(() => { p.kill(); resolve() }, 60000) })
}
console.log(process.exitCode ? '[smoke] result: failed' : '[smoke] result: passed')
