import { test } from 'node:test'
import assert from 'node:assert/strict'
import net from 'node:net'
import { once } from 'node:events'
import { Bridge, createBridgePair } from '../src/bridge.js'

test('request/response both ways and events', async () => {
  const [engine, host] = createBridgePair()
  engine.handle('math.add', ({ a, b }) => a + b)
  host.handle('keychain.get', ({ key }) => ({ value: key === 'k' ? 'secret' : null }))
  assert.equal(await host.request('math.add', { a: 2, b: 3 }), 5)
  assert.deepEqual(await engine.request('keychain.get', { key: 'k' }), { value: 'secret' })
  await assert.rejects(host.request('nope', {}), /unknown method/)
  const got = once(host, 'host:hello'); engine.emitEvent('hello', { x: 1 })
  assert.deepEqual((await got)[0], { x: 1 })
})

test('TCP transport sends the auth token first', async () => {
  const srv = net.createServer(); srv.listen(0, '127.0.0.1'); await once(srv, 'listening')
  const conn = once(srv, 'connection')
  const b = new Bridge()
  await b.connectTcp({ port: srv.address().port, token: 'tok123', engineVersion: '0.1.0' })
  const [sock] = await conn
  const [data] = await once(sock, 'data')
  assert.deepEqual(JSON.parse(String(data).split('\n')[0]), { type: 'hello', token: 'tok123', engine: '0.1.0' })
  sock.destroy(); srv.close()
})
