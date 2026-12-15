// ZMF host bridge: newline-delimited JSON over a loopback TCP socket.
//
// The iOS host (Swift, Network.framework NWListener bound to 127.0.0.1 on a random port) starts the
// embedded Node runtime with --bridge-port and --bridge-token. The engine connects and authenticates
// with the token, so no other process on the device can drive the engine.
//
// Frames:
//   {"type":"hello","token":"...","engine":"0.1.0"}             engine -> host, first frame
//   {"type":"req","id":7,"method":"clients.connect","params":{}}  either direction
//   {"type":"res","id":7,"ok":true,"result":{...}}               reply
//   {"type":"res","id":7,"ok":false,"error":{"message":"..."}}   failure
//   {"type":"evt","name":"client.state","data":{...}}            fire-and-forget notification
import net from 'node:net'
import { EventEmitter } from 'node:events'
import { logger } from './util/log.js'

const log = logger('bridge')

export class Bridge extends EventEmitter {
  constructor () {
    super()
    this.handlers = new Map()
    this.pending = new Map()
    this.nextId = 1
    this.transport = null
  }

  handle (method, fn) { this.handlers.set(method, fn) }

  handleAll (table) { for (const [k, v] of Object.entries(table)) this.handle(k, v) }

  get connected () { return !!this.transport }

  // Attach any duplex-like transport exposing send(obj) and calling this._receive(obj).
  attach (transport) { this.transport = transport }

  emitEvent (name, data) {
    if (!this.transport) return
    this.transport.send({ type: 'evt', name, data })
  }

  request (method, params, { timeoutMs = 120000 } = {}) {
    if (!this.transport) return Promise.reject(new Error(`host bridge not connected (${method})`))
    const id = this.nextId++
    return new Promise((resolve, reject) => {
      const timer = timeoutMs > 0
        ? setTimeout(() => { this.pending.delete(id); reject(new Error(`host request timed out: ${method}`)) }, timeoutMs)
        : null
      this.pending.set(id, { resolve, reject, timer })
      this.transport.send({ type: 'req', id, method, params })
    })
  }

  async _receive (msg) {
    if (!msg || typeof msg !== 'object') return
    if (msg.type === 'res') {
      const p = this.pending.get(msg.id)
      if (!p) return
      this.pending.delete(msg.id)
      if (p.timer) clearTimeout(p.timer)
      if (msg.ok) p.resolve(msg.result)
      else p.reject(Object.assign(new Error(msg.error?.message || 'host error'), { code: msg.error?.code }))
      return
    }
    if (msg.type === 'evt') { this.emit('host:' + msg.name, msg.data); return }
    if (msg.type === 'req') {
      const fn = this.handlers.get(msg.method)
      if (!fn) { this.transport?.send({ type: 'res', id: msg.id, ok: false, error: { message: `unknown method ${msg.method}`, code: 'ENOMETHOD' } }); return }
      try {
        const result = await fn(msg.params || {})
        this.transport?.send({ type: 'res', id: msg.id, ok: true, result: result === undefined ? null : result })
      } catch (e) {
        log.warn(`${msg.method} failed: ${e.message}`)
        this.transport?.send({ type: 'res', id: msg.id, ok: false, error: { message: e.message, code: e.code } })
      }
    }
  }

  _detach (reason) {
    this.transport = null
    for (const [, p] of this.pending) { if (p.timer) clearTimeout(p.timer); p.reject(new Error('host bridge closed: ' + reason)) }
    this.pending.clear()
    this.emit('detached', reason)
  }

  // Connect to the iOS host's loopback listener.
  connectTcp ({ port, token, host = '127.0.0.1', engineVersion }) {
    return new Promise((resolve, reject) => {
      let attached = false
      const socket = net.createConnection({ host, port }, () => {
        attached = true
        socket.setNoDelay(true)
        const transport = {
          send: obj => { if (!socket.destroyed) socket.write(JSON.stringify(obj) + '\n') }
        }
        transport.send({ type: 'hello', token, engine: engineVersion })
        this.attach(transport)
        log.info(`connected to host on ${host}:${port}`)
        resolve()
      })
      let buf = ''
      socket.setEncoding('utf8')
      socket.on('data', chunk => {
        buf += chunk
        let i
        while ((i = buf.indexOf('\n')) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 1)
          if (!line.trim()) continue
          let msg
          try { msg = JSON.parse(line) } catch { log.warn('dropping malformed frame'); continue }
          this._receive(msg)
        }
      })
      socket.on('error', e => { if (attached) log.error('socket error: ' + e.message); reject(e) })
      // Only a socket that actually became the transport detaches the bridge; failed reconnect attempts do not.
      socket.on('close', () => { if (attached) this._detach('socket closed') })
    })
  }
}

// In-process pair used by tests: returns [engineBridge, hostBridge] wired to each other.
export function createBridgePair () {
  const a = new Bridge(); const b = new Bridge()
  a.attach({ send: obj => setImmediate(() => b._receive(JSON.parse(JSON.stringify(obj)))) })
  b.attach({ send: obj => setImmediate(() => a._receive(JSON.parse(JSON.stringify(obj)))) })
  return [a, b]
}
