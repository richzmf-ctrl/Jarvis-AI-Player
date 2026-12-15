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
  let engine
  // After a backup restore the engine is rebuilt from the restored files on the same bridge.
  const onRestart = async () => {
    engine = new Engine({ dataDir, bridge, onRestart })
    if (bridge) bridge.handleAll(engine.rpc())
    engine.startFeeds()
    log.info('engine reloaded from a restored backup')
  }
  engine = new Engine({ dataDir, bridge, onRestart })
  if (bridge) {
    bridge.handleAll(engine.rpc())
    // The socket can drop when iOS suspends the app and reclaims sockets. Inside nodejs-mobile
    // process.exit() would terminate the whole app, so: save, stop playing, and reconnect.
    bridge.on('detached', async (reason) => {
      log.warn(`host bridge detached (${reason}); saving and disconnecting players`)
      try { engine.saveAll() } catch {}
      await engine.clients.disconnectAll('ZMF app paused').catch(() => {})
      for (let attempt = 1; !bridge.connected; attempt++) {
        await new Promise(resolve => setTimeout(resolve, Math.min(500 * attempt, 5000)))
        try {
          await bridge.connectTcp({ port: Number(args['bridge-port']), token: String(args['bridge-token'] || ''), engineVersion: ENGINE_VERSION })
          bridge.emitEvent('engine.ready', { version: ENGINE_VERSION, node: process.version, pid: process.pid, reconnected: true })
        } catch (e) { log.debug('bridge reconnect failed: ' + e.message) }
      }
    })
    bridge.emitEvent('engine.ready', { version: ENGINE_VERSION, node: process.version, pid: process.pid })
  }
  engine.startFeeds()
  log.info(`MindCraft Mobile ${ENGINE_VERSION} ready (node ${process.version}, data ${dataDir}, bridge ${bridge ? 'on' : 'off'})`)
  if (!bridge) log.info('standalone mode: no host bridge; use the test suite or attach a host')
}

main().catch(e => { log.error('fatal: ' + (e?.stack || e)); process.exit(1) })
