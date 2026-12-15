import { test } from 'node:test'
import assert from 'node:assert/strict'
import { JsonStore } from '../src/util/store.js'
import { PlayerDNA } from '../src/memory/playerDNA.js'
import { tmpDir } from './helpers.js'

test('agents keep separate private memories', () => {
  const store = new JsonStore(tmpDir())
  const asher = new PlayerDNA(store, 'a', 'Asher')
  const kai = new PlayerDNA(store, 'k', 'Kai')
  asher.rememberPlace('base', { x: 100, y: 64, z: -20 }, { source: 'self-built' })
  assert.ok(asher.findPlace('base'))
  assert.equal(kai.findPlace('base'), null, 'Kai must not know Asher\'s base')
  asher.flush(); kai.flush()
  const kai2 = new PlayerDNA(store, 'k', 'Kai')
  assert.equal(kai2.findPlace('base'), null)
})

test('places need a legitimate source', () => {
  const m = new PlayerDNA(new JsonStore(tmpDir()), 'a', 'Asher')
  assert.throws(() => m.rememberPlace('x', { x: 0, y: 0, z: 0 }, { source: 'admin-map' }))
})

test('being told coordinates creates attributed knowledge', () => {
  const kai = new PlayerDNA(new JsonStore(tmpDir()), 'k', 'Kai')
  kai.heard({ from: 'Asher', text: 'my base is at 100 64 -20, come visit' })
  const p = kai.data.places[0]
  assert.equal(p.source, 'told:Asher')
  assert.equal(p.owner, 'Asher')
  assert.deepEqual([p.x, p.y, p.z], [100, 64, -20])
})

test('relationships, alliances and betrayals develop from interactions', () => {
  const m = new PlayerDNA(new JsonStore(tmpDir()), 'k', 'Kai')
  m.heard({ from: 'Jasper', text: 'thanks friend, great deal' })
  assert.ok(m.rel('Jasper').affinity > 0)
  m.startAlliance('Jasper', 'share iron')
  assert.equal(m.rel('Jasper').status, 'ally')
  m.endAlliance('Jasper', { by: 'Jasper', reason: 'I found a better team' })
  assert.equal(m.data.betrayals.length, 1)
  assert.ok(m.rel('Jasper').trust < 0.3)
  m.recordDeath({ cause: 'slain', killer: 'Asher' })
  assert.ok(m.rel('Asher').affinity < 0)
})

test('retrieval ranks relevant memories and compression keeps recent chat', () => {
  const m = new PlayerDNA(new JsonStore(tmpDir()), 'k', 'Kai')
  for (let i = 0; i < 120; i++) m.heard({ from: i % 2 ? 'Theo' : 'Rowan', text: `message ${i} about farming wheat` })
  m.heard({ from: 'Theo', text: 'I found diamonds near the ravine' })
  assert.match(m.retrieve('where are the diamonds')[0], /diamonds/)
  const s = m.compress(40)
  assert.ok(s && /messages/.test(s.text))
  assert.equal(m.data.conversations.length, 40)
})
