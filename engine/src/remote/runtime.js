// ZMF Civilization Runtime (Mode B): the engine running headless on the user's Windows PC, with
// local llama.cpp inference (llama-server on 127.0.0.1) and the iPhone app as a remote control over
// SecureLink. Nothing listens without the pairing key, and inference never leaves the PC.
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'
import os from 'node:os'
import { Engine, ENGINE_VERSION } from '../engine.js'
import { SecureLinkServer, newPairingKey, pairingCode, pairId } from './secureLink.js'

// Secrets (Microsoft tokens, RCON passwords) encrypted at rest with AES-256-GCM under a random
// local key file in the runtime's data folder. Protection = the Windows user account's file
// permissions on that folder (not DPAPI); documented as such.
export function fileKeychain (dir) {
  fs.mkdirSync(dir, { recursive: true })
  const keyFile = path.join(dir, 'keychain.key'); const dataFile = path.join(dir, 'keychain.bin')
  if (!fs.existsSync(keyFile)) fs.writeFileSync(keyFile, crypto.randomBytes(32), { mode: 0o600 })
  const key = fs.readFileSync(keyFile)
  const load = () => {
    if (!fs.existsSync(dataFile)) return {}
    const b = fs.readFileSync(dataFile)
    const d = crypto.createDecipheriv('aes-256-gcm', key, b.subarray(0, 12)); d.setAuthTag(b.subarray(b.length - 16))
    return JSON.parse(Buffer.concat([d.update(b.subarray(12, b.length - 16)), d.final()]).toString('utf8'))
  }
  const save = m => {
    const iv = crypto.randomBytes(12); const c = crypto.createCipheriv('aes-256-gcm', key, iv)
    const ct = Buffer.concat([c.update(JSON.stringify(m)), c.final()])
    fs.writeFileSync(dataFile, Buffer.concat([iv, ct, c.getAuthTag()]), { mode: 0o600 })
  }
  return {
    get: async k => load()[k] ?? null,
    set: async (k, v) => { const m = load(); m[k] = v; save(m) },
    delete: async k => { const m = load(); delete m[k]; save(m) }
  }
}

// llama.cpp's llama-server (local, OpenAI-style chat endpoint with GBNF grammar support).
export function llamaServerBackend (baseUrl) {
  const url = new URL('/v1/chat/completions', baseUrl)
  if (!['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname)) throw new Error('the model server must be local (127.0.0.1)')
  return async (req) => {
    const t = Date.now()
    const r = await fetch(url, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ messages: req.messages, grammar: req.grammar || undefined, max_tokens: req.maxTokens || 160, temperature: req.temperature ?? 0.7, stream: false }) })
    if (!r.ok) throw new Error(`llama-server answered ${r.status}`)
    const j = await r.json()
    const text = j.choices?.[0]?.message?.content
    if (typeof text !== 'string') throw new Error('llama-server returned no text')
    return { text, tokens: j.usage?.completion_tokens ?? null, ms: Date.now() - t }
  }
}

export function loadOrCreatePairing (dataDir) {
  const f = path.join(dataDir, 'remote-pairing.key')
  if (!fs.existsSync(f)) { fs.mkdirSync(dataDir, { recursive: true }); fs.writeFileSync(f, newPairingKey(), { mode: 0o600 }) }
  return fs.readFileSync(f)
}

export async function startRuntime ({ dataDir, host = '0.0.0.0', port = 47615, llama = 'http://127.0.0.1:8080', log = console.log, feeds = true } = {}) {
  const psk = loadOrCreatePairing(dataDir)
  let link = null
  const hub = {
    emitEvent: (name, data) => link?.broadcast({ type: 'evt', name, data }),
    request: async (method) => { throw new Error(`not available in the Windows runtime: ${method}`) }
  }
  const keychain = fileKeychain(path.join(dataDir, 'secrets'))
  let engine; let rpc
  const build = () => {
    engine = new Engine({ dataDir, bridge: hub, keychain, inferenceBackend: llamaServerBackend(llama), onRestart: async () => { build(); if (feeds) engine.startFeeds(); await probeModel() } })
    rpc = engine.rpc()
    rpc['runtime.info'] = async () => ({ runtime: 'windows', engine: ENGINE_VERSION, node: process.version, platform: process.platform, host: os.hostname(), dataDir, model: await probeModel(), limits: 'Runs while this PC is awake and the runtime window is open.' })
  }
  const probeModel = async () => {
    try { const r = await fetch(new URL('/health', llama)); engine.model = { ready: r.ok, name: 'llama-server', backend: llama } } catch { engine.model = { ready: false, name: null, backend: llama } }
    return engine.model
  }
  build()
  link = new SecureLinkServer({
    psk,
    host,
    port,
    handler: async (msg, session) => {
      if (msg.type !== 'req') return
      const fn = rpc[msg.method]
      if (!fn) { session.send({ type: 'res', id: msg.id, ok: false, error: { message: `unknown method ${msg.method}` } }); return }
      try { const result = await fn(msg.params || {}); session.send({ type: 'res', id: msg.id, ok: true, result: result === undefined ? null : result }) } catch (e) { session.send({ type: 'res', id: msg.id, ok: false, error: { message: e.message } }) }
    }
  })
  link.on('session', s => log(`iPhone connected from ${s.ip}`))
  link.on('rejected', r => log(`refused a connection from ${r.ip}: ${r.why}`))
  const boundPort = await link.listen()
  await probeModel()
  if (feeds) engine.startFeeds()
  log(`ZMF Civilization Runtime ${ENGINE_VERSION} listening on ${host}:${boundPort} (pairing ${pairId(psk)}); model ${engine.model.ready ? 'ready' : 'not reachable at ' + llama}`)
  return { get engine () { return engine }, link, psk, port: boundPort, code: pairingCode(psk), stop: async () => { engine.stopFeeds(); engine.saveAll(); await engine.disconnectAll().catch(() => {}); await link.close() } }
}
