import { test } from 'node:test'
import assert from 'node:assert/strict'
import { assess, PRIMARY_TARGET, versionInfoForProtocol } from '../src/compat.js'
import { classifyKick } from '../src/client/virtualClient.js'

test('26.4 (protocol 778) is the primary target with recorded evidence', () => {
  const r = assess({ protocol: 778, versionName: 'Paper 26.4' })
  assert.equal(r.level, 'primary')
  assert.equal(r.clientVersion, '26.4')
  assert.ok(r.evidence.length >= 5)
  assert.equal(PRIMARY_TARGET.protocol, 778)
})

test('26.2 and 26.3 are refused because no protocol definition exists', () => {
  for (const p of [776, 777]) assert.equal(assess({ protocol: p }).level, 'unsupported')
})

test('the protocol number wins over the server label', () => {
  const r = assess({ protocol: 775, versionName: 'Paper 26.4' })
  assert.equal(r.level, 'upstream')
  assert.match(r.details.join(' '), /protocol number is authoritative/)
})

test('unknown and offline protocols', () => {
  assert.equal(assess({ protocol: 99999 }).level, 'unsupported')
  assert.equal(assess({ protocol: -1, versionName: '⚠ Offline' }).level, 'offline')
  assert.equal(versionInfoForProtocol(778).minecraftVersion, '26.4')
})

test('kick reasons: final ones never auto-reconnect', () => {
  assert.deepEqual(classifyKick('You are banned from this server'), { kind: 'banned', final: true })
  assert.deepEqual(classifyKick('You are not white-listed on this server!'), { kind: 'not-allowlisted', final: true })
  assert.deepEqual(classifyKick('You lost your last heart and have been eliminated'), { kind: 'eliminated', final: true })
  assert.deepEqual(classifyKick('The server is full!'), { kind: 'server-full', final: false })
  assert.deepEqual(classifyKick('Connection throttled! Please wait before reconnecting.'), { kind: 'throttled', final: false })
  assert.equal(classifyKick('something odd').final, true)
})
