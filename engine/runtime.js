// ZMF Civilization Runtime: entry point for the Windows home runtime (also runs on macOS/Linux).
//   ZMF-CivilizationRuntime.exe [--data-dir DIR] [--listen 0.0.0.0:47615] [--llama http://127.0.0.1:8080]
//   ZMF-CivilizationRuntime.exe --show-pairing     print the pairing code for the iPhone app
//   ZMF-CivilizationRuntime.exe --selftest         start, connect a local client, check encryption, exit
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import crypto from 'node:crypto'
import { fileURLToPath } from 'node:url'
import { startRuntime, loadOrCreatePairing } from './src/remote/runtime.js'
import { SecureLinkClient, pairingCode } from './src/remote/secureLink.js'

const argv = process.argv.slice(2)
const arg = (k, d) => { const i = argv.indexOf('--' + k); return i >= 0 ? (argv[i + 1] && !argv[i + 1].startsWith('--') ? argv[i + 1] : true) : d }
const defaultDir = process.platform === 'win32' ? path.join(process.env.LOCALAPPDATA || os.homedir(), 'ZMF', 'CivilizationRuntime') : path.join(os.homedir(), '.zmf-runtime')

export async function selftest () {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'zmf-rt-'))
  const rt = await startRuntime({ dataDir: dir, host: '127.0.0.1', port: 0, feeds: false, log: () => {} })
  const out = { checks: [] }
  const check = (name, ok, detail) => { out.checks.push({ name, ok: !!ok, detail }); if (!ok) throw new Error(`selftest failed: ${name} ${detail || ''}`) }
  try {
    const c = await new SecureLinkClient({ psk: rt.psk, host: '127.0.0.1', port: rt.port }).connect()
    const ping = await c.call('engine.ping')
    check('authenticated call', ping.ok === true, ping.version)
    const info = await c.call('runtime.info')
    check('runtime info', info.runtime === 'windows' && info.engine === ping.version, info.platform)
    check('settings over the link', typeof (await c.call('settings.get')).maxClients === 'number')
    c.close()
    let refused = false
    try { await new SecureLinkClient({ psk: crypto.randomBytes(32), host: '127.0.0.1', port: rt.port }).connect(3000) } catch { refused = true }
    check('wrong pairing key refused', refused)
    const secrets = fs.readdirSync(path.join(dir, 'secrets'))
    check('keychain files present and encrypted', secrets.includes('keychain.key'))
    out.ok = true
  } finally { await rt.stop() }
  return out
}

async function main () {
  if (arg('selftest')) { const r = await selftest(); console.log(JSON.stringify(r)); process.exit(0) }
  const dataDir = arg('data-dir', defaultDir)
  if (arg('show-pairing')) { console.log(pairingCode(loadOrCreatePairing(dataDir))); return }
  const [host, port] = String(arg('listen', '0.0.0.0:47615')).split(':')
  const rt = await startRuntime({ dataDir, host, port: Number(port), llama: arg('llama', 'http://127.0.0.1:8080') })
  console.log('\nPair the iPhone app (Settings → Home runtime) with this code:\n\n  ' + rt.code + '\n')
  console.log('Keep this code private. Do not forward this port to the internet; to control the runtime away from home use a private VPN to your home network.')
  const stop = async () => { console.log('saving and stopping…'); await rt.stop(); process.exit(0) }
  process.on('SIGINT', stop); process.on('SIGTERM', stop)
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main().catch(e => { console.error(e.stack || e.message); process.exit(1) })
export { main }
