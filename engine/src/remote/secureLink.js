// ZMF SecureLink: the encrypted control link between the iPhone app and the Windows home runtime.
//
// No unauthenticated endpoint: after a two-line plaintext greeting carrying only random nonces,
// every frame is AES-256-GCM encrypted and authenticated with keys derived from a 32-byte
// pre-shared pairing key (HKDF-SHA256). A peer without the pairing key cannot send a single
// accepted frame. Counters in the nonces must increase by exactly one (no replay, no reordering).
//
// Greeting (one JSON line each way):
//   client -> {"zmf":"remote","v":1,"pair":"<first 8 hex of SHA-256(psk)>","nonce":"<base64 16 bytes>"}
//   server -> {"zmf":"remote","v":1,"nonce":"<base64 16 bytes>"}
// Keys: HKDF-SHA256(ikm = psk, salt = clientNonce || serverNonce, info = "zmf-remote-v1 c2s" | "zmf-remote-v1 s2c", 32 bytes)
// Frame: uint32 BE length of the rest | 12-byte nonce (4 zero bytes + uint64 BE counter) | ciphertext | 16-byte tag
//        AAD = "zmf1". Plaintext = one JSON message (the bridge's req/res/evt frames).
// The client's first frame must be {"type":"auth"}; the server answers {"type":"authOk"}.
import crypto from 'node:crypto'
import net from 'node:net'
import { EventEmitter } from 'node:events'

const AAD = Buffer.from('zmf1')
const MAX_FRAME = 8 * 1024 * 1024

export const newPairingKey = () => crypto.randomBytes(32)
export const pairingCode = psk => 'ZMF1-' + Buffer.from(psk).toString('base64url')
export function parsePairingCode (code) {
  const m = /^ZMF1-([A-Za-z0-9_-]{43})$/.exec(String(code).trim())
  if (!m) throw new Error('not a ZMF pairing code')
  return Buffer.from(m[1], 'base64url')
}
export const pairId = psk => crypto.createHash('sha256').update(psk).digest('hex').slice(0, 8)

export function deriveKeys (psk, clientNonce, serverNonce) {
  const salt = Buffer.concat([clientNonce, serverNonce])
  const k = info => Buffer.from(crypto.hkdfSync('sha256', psk, salt, Buffer.from(info), 32))
  return { c2s: k('zmf-remote-v1 c2s'), s2c: k('zmf-remote-v1 s2c') }
}

function nonceFor (counter) { const n = Buffer.alloc(12); n.writeBigUInt64BE(BigInt(counter), 4); return n }

export function seal (key, counter, obj) {
  const iv = nonceFor(counter)
  const c = crypto.createCipheriv('aes-256-gcm', key, iv); c.setAAD(AAD)
  const ct = Buffer.concat([c.update(Buffer.from(JSON.stringify(obj))), c.final()])
  const body = Buffer.concat([iv, ct, c.getAuthTag()])
  const len = Buffer.alloc(4); len.writeUInt32BE(body.length)
  return Buffer.concat([len, body])
}

export function open (key, expectedCounter, body) {
  if (body.length < 28) throw new Error('short frame')
  const iv = body.subarray(0, 12)
  if (iv.readUInt32BE(0) !== 0 || iv.readBigUInt64BE(4) !== BigInt(expectedCounter)) throw new Error('frame out of order or replayed')
  const d = crypto.createDecipheriv('aes-256-gcm', key, iv); d.setAAD(AAD); d.setAuthTag(body.subarray(body.length - 16))
  const pt = Buffer.concat([d.update(body.subarray(12, body.length - 16)), d.final()])
  return JSON.parse(pt.toString('utf8'))
}

// Reads the greeting line, then length-prefixed frames.
class FrameReader {
  constructor () { this.buf = Buffer.alloc(0); this.greeted = false }
  push (d, onLine, onFrame) {
    this.buf = Buffer.concat([this.buf, d])
    if (!this.greeted) {
      const i = this.buf.indexOf(10)
      if (i < 0) { if (this.buf.length > 1024) throw new Error('greeting too long'); return }
      const line = this.buf.subarray(0, i).toString('utf8'); this.buf = this.buf.subarray(i + 1); this.greeted = true
      onLine(line)
    }
    while (this.buf.length >= 4) {
      const len = this.buf.readUInt32BE(0)
      if (len > MAX_FRAME) throw new Error('frame too large')
      if (this.buf.length < 4 + len) break
      const body = this.buf.subarray(4, 4 + len); this.buf = this.buf.subarray(4 + len)
      onFrame(body)
    }
  }
}

export class SecureLinkServer extends EventEmitter {
  // handler(msg, session) -> handles req frames; session.send(obj) to answer.
  constructor ({ psk, handler, host = '127.0.0.1', port = 47615, maxFailuresPerMinute = 5 }) {
    super()
    Object.assign(this, { psk, handler, host, port, maxFailuresPerMinute })
    this.sessions = new Set(); this.failures = new Map(); this.server = null
  }

  listen () {
    return new Promise((resolve, reject) => {
      this.server = net.createServer(sock => this._accept(sock))
      this.server.once('error', reject)
      this.server.listen(this.port, this.host, () => { this.port = this.server.address().port; resolve(this.port) })
    })
  }

  close () { for (const s of this.sessions) s.sock.destroy(); return new Promise(resolve => this.server ? this.server.close(() => resolve()) : resolve()) }

  broadcast (obj) { for (const s of this.sessions) if (s.authed) s.send(obj) }

  _fail (sock, why) {
    const ip = sock.remoteAddress || '?'
    const now = Date.now(); const list = (this.failures.get(ip) || []).filter(t => now - t < 60000); list.push(now); this.failures.set(ip, list)
    this.emit('rejected', { ip, why })
    sock.destroy()
  }

  _accept (sock) {
    const ip = sock.remoteAddress || '?'
    if ((this.failures.get(ip) || []).filter(t => Date.now() - t < 60000).length >= this.maxFailuresPerMinute) { sock.destroy(); return }
    sock.setNoDelay(true)
    const reader = new FrameReader()
    const sn = crypto.randomBytes(16)
    const s = { sock, ip, authed: false, keys: null, rx: 0, tx: 0, send: obj => { if (!sock.destroyed && s.keys) sock.write(seal(s.keys.s2c, s.tx++, obj)) } }
    const timer = setTimeout(() => { if (!s.authed) this._fail(sock, 'handshake timeout') }, 10000)
    sock.on('data', d => {
      try {
        reader.push(d, line => {
          const g = JSON.parse(line)
          if (g.zmf !== 'remote' || g.v !== 1 || typeof g.nonce !== 'string') throw new Error('bad greeting')
          if (g.pair !== pairId(this.psk)) throw new Error('unknown pairing')
          const cn = Buffer.from(g.nonce, 'base64'); if (cn.length !== 16) throw new Error('bad nonce')
          s.keys = deriveKeys(this.psk, cn, sn)
          sock.write(JSON.stringify({ zmf: 'remote', v: 1, nonce: sn.toString('base64') }) + '\n')
        }, body => {
          if (!s.keys) throw new Error('frame before greeting')
          const msg = open(s.keys.c2s, s.rx++, body)
          if (!s.authed) {
            if (msg.type !== 'auth') throw new Error('first frame must be auth')
            s.authed = true; clearTimeout(timer); this.sessions.add(s)
            s.send({ type: 'authOk' }); this.emit('session', { ip }); return
          }
          Promise.resolve(this.handler(msg, s)).catch(() => {})
        })
      } catch (e) { clearTimeout(timer); this.sessions.delete(s); this._fail(sock, e.message) }
    })
    sock.on('close', () => { clearTimeout(timer); this.sessions.delete(s) })
    sock.on('error', () => {})
  }
}

// Client (used by tests and the desktop tools; the iOS app implements the same protocol with CryptoKit).
export class SecureLinkClient extends EventEmitter {
  constructor ({ psk, host, port }) { super(); Object.assign(this, { psk, host, port }); this.nextId = 1; this.pending = new Map() }

  connect (timeoutMs = 8000) {
    return new Promise((resolve, reject) => {
      const sock = net.connect({ host: this.host, port: this.port })
      this.sock = sock
      const cn = crypto.randomBytes(16)
      const reader = new FrameReader()
      let rx = 0; this.tx = 0
      const t = setTimeout(() => { sock.destroy(); reject(new Error('handshake timed out')) }, timeoutMs)
      sock.on('connect', () => sock.write(JSON.stringify({ zmf: 'remote', v: 1, pair: pairId(this.psk), nonce: cn.toString('base64') }) + '\n'))
      sock.on('data', d => {
        try {
          reader.push(d, line => {
            const g = JSON.parse(line)
            this.keys = deriveKeys(this.psk, cn, Buffer.from(g.nonce, 'base64'))
            this.send({ type: 'auth' })
          }, body => {
            const msg = open(this.keys.s2c, rx++, body)
            if (msg.type === 'authOk') { clearTimeout(t); resolve(this); return }
            if (msg.type === 'res') { const p = this.pending.get(msg.id); if (p) { this.pending.delete(msg.id); msg.ok ? p.resolve(msg.result) : p.reject(new Error(msg.error?.message || 'remote error')) } return }
            if (msg.type === 'evt') this.emit('event', msg)
          })
        } catch (e) { sock.destroy(); reject(e) }
      })
      sock.on('close', () => { clearTimeout(t); reject(new Error('connection closed')); for (const p of this.pending.values()) p.reject(new Error('connection closed')); this.pending.clear(); this.emit('close') })
      sock.on('error', () => {})
    })
  }

  send (obj) { this.sock.write(seal(this.keys.c2s, this.tx++, obj)) }

  call (method, params = {}, timeoutMs = 30000) {
    const id = this.nextId++
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error('remote call timed out: ' + method)) }, timeoutMs)
      this.pending.set(id, { resolve: v => { clearTimeout(timer); resolve(v) }, reject: e => { clearTimeout(timer); reject(e) } })
      this.send({ type: 'req', id, method, params })
    })
  }

  close () { this.sock?.destroy() }
}
