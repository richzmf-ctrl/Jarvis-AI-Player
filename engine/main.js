// MindCraft Mobile entry point. On iOS the host app starts this file inside nodejs-mobile:
//   node main.js --bridge-port <port> --bridge-token <token> --data-dir <Application Support path>
// For desktop development it can run standalone (no bridge): node main.js --data-dir ./.data
import { Bridge } from './src/bridge.js'
import { Engine, ENGINE_VERSION } from './src/engine.js'
import { logger } from './src/util/log.js'

const log = logger('main')
const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => {
  if (a.startsWith('--')) acc.push([a.slice(2), all[i + 1] && !all[i + 1].startsWith('--') ? all[i + 1] : true])
  return acc
}, []))

process.on('uncaughtException', (e) => log.error('uncaught: ' + (e?.stack || e)))
process.on('unhandledRejection', (e) => log.error('unhandled rejection: ' + (e?.stack || e)))

async function main () {
  const dataDir = args['data-dir'] || './.data'
  let bridge = null
  if (args['bridge-port']) {
    bridge = new Bridge()
    await bridge.connectTcp({ port: Number(args['bridge-port']), token: String(args['bridge-token'] || ''), engineVersion: ENGINE_VERSION })
  }
  const engine = new Engine({ dataDir, bridge })
  if (bridge) {
    bridge.handleAll(engine.rpc())
    bridge.on('detached', () => {
      // The host went away (app terminated). Save and leave cleanly.
      try { engine.saveAll() } catch {}
      engine.clients.disconnectAll('ZMF app closed').finally(() => process.exit(0))
    })
    bridge.emitEvent('engine.ready', { version: ENGINE_VERSION, node: process.version, pid: process.pid })
  }
  engine.startFeeds()
  log.info(`MindCraft Mobile ${ENGINE_VERSION} ready (node ${process.version}, data ${dataDir}, bridge ${bridge ? 'on' : 'off'})`)
  if (!bridge) log.info('standalone mode: no host bridge; use the test suite or attach a host')
}

main().catch(e => { log.error('fatal: ' + (e?.stack || e)); process.exit(1) })
