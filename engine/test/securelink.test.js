import { test } from 'node:test'
import assert from 'node:assert/strict'
import net from 'node:net'
import crypto from 'node:crypto'
import { SecureLinkServer, SecureLinkClient, newPairingKey, pairingCode, parsePairingCode, deriveKeys, seal, open, pairId } from '../src/remote/secureLink.js'

async function server (psk) {
  const s = new SecureLinkServer({ psk, port: 0, handler: (m, sess) => { if (m.type === 'req') sess.send({ type: 'res', id: m.id, ok: true, result: { echo: m.params } }) } })
  await s.listen(); return s
}

test('pairing code round trip', () => {
  const k = newPairingKey()
  assert.deepEqual(parsePairingCode(pairingCode(k)), k)
  assert.throws(() => parsePairingCode('ZMF1-short'), /not a ZMF pairing code/)
})

test('authenticated calls and broadcast events', async () => {
  const psk = newPairingKey(); const s = await server(psk)
  const c = await new SecureLinkClient({ psk, host: '127.0.0.1', port: s.port }).connect()
  assert.deepEqual(await c.call('x', { a: 1 }), { echo: { a: 1 } })
  const ev = new Promise(resolve => c.once('event', resolve))
  s.broadcast({ type: 'evt', name: 'hello', data: 2 })
  assert.equal((await ev).name, 'hello')
  c.close(); await s.close()
})

test('wrong key, tampered frames and replays are refused', async () => {
  const psk = newPairingKey(); const s = await server(psk)
  const rejected = []; s.on('rejected', r => rejected.push(r.why))
  await assert.rejects(new SecureLinkClient({ psk: newPairingKey(), host: '127.0.0.1', port: s.port }).connect(2000))
  // Right pairing id but the wrong key: the auth frame fails its tag.
  const raw = async (mutate) => {
    const sock = net.connect({ host: '127.0.0.1', port: s.port }); await new Promise(resolve => sock.once('connect', resolve))
    const cn = crypto.randomBytes(16)
    sock.write(JSON.stringify({ zmf: 'remote', v: 1, pair: pairId(psk), nonce: cn.toString('base64') }) + '\n')
    const line = await new Promise(resolve => { let b = ''; sock.on('data', d => { b += d.toString('latin1'); if (b.includes('\n')) resolve(b.slice(0, b.indexOf('\n'))) }) })
    const keys = deriveKeys(psk, cn, Buffer.from(JSON.parse(line).nonce, 'base64'))
    const closed = new Promise(resolve => sock.once('close', () => resolve(true)))
    mutate(sock, keys)
    return Promise.race([closed, new Promise(resolve => setTimeout(() => resolve(false), 1500))])
  }
  assert.equal(await raw((sock, k) => { const f = seal(k.c2s, 0, { type: 'auth' }); f[20] ^= 1; sock.write(f) }), true, 'tampered frame closes the link')
  assert.equal(await raw((sock, k) => { sock.write(seal(k.c2s, 0, { type: 'auth' })); sock.write(seal(k.c2s, 0, { type: 'req', id: 1, method: 'x' })) }), true, 'replayed counter closes the link')
  assert.equal(await raw((sock, k) => { sock.write(seal(k.c2s, 0, { type: 'req', id: 1, method: 'x' })) }), true, 'a request before auth closes the link')
  assert.ok(rejected.length >= 4)
  await s.close()
})

test('frame crypto: keys differ by direction and open() checks order', () => {
  const k = deriveKeys(newPairingKey(), crypto.randomBytes(16), crypto.randomBytes(16))
  assert.notDeepEqual(k.c2s, k.s2c)
  const f = seal(k.c2s, 7, { a: 1 })
  assert.deepEqual(open(k.c2s, 7, f.subarray(4)), { a: 1 })
  assert.throws(() => open(k.c2s, 8, f.subarray(4)), /out of order/)
  assert.throws(() => open(k.s2c, 7, f.subarray(4)))
})
