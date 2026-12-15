// Single-executable entry for ZMF-CivilizationRuntime.exe (Node SEA). The engine files ship next to
// the executable in app/engine and are loaded from disk (require of ES modules, Node >= 22.12).
const path = require('node:path')
const { createRequire } = require('node:module')
const base = path.join(path.dirname(process.execPath), 'app', 'engine')
const load = createRequire(path.join(base, 'runtime.js'))
let rt
try { rt = load('./runtime.js') } catch (e) { console.error('ZMF runtime files not found next to the executable (expected ' + base + '): ' + e.message); process.exit(1) }
if (process.argv.includes('--selftest')) rt.selftest().then(r => { console.log(JSON.stringify(r)); process.exit(r.ok ? 0 : 1) }, e => { console.error(e.message); process.exit(1) })
else rt.main().catch(e => { console.error(e.stack || e.message); process.exit(1) })
