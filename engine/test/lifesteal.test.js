import { test } from 'node:test'
import assert from 'node:assert/strict'
import { LifestealTracker, parseDeathMessage } from '../src/season/lifesteal.js'

function tracker () {
  const events = []
  const t = new LifestealTracker({ journal: { add: e => { events.push(e); return e } }, rosterNames: () => ['Asher', 'Kai', 'Zachary'], aiNames: () => ['Asher', 'Kai'] })
  return { t, events }
}

test('parses vanilla death components', () => {
  const d = parseDeathMessage({ translate: 'death.attack.player', with: [{ text: 'Kai', insertion: 'Kai' }, { text: 'Asher', insertion: 'Asher' }] })
  assert.deepEqual([d.victim, d.killer, d.byPlayer], ['Kai', 'Asher', true])
  const fall = parseDeathMessage({ translate: 'death.fell.accident.generic', with: ['Kai'] })
  assert.equal(fall.byPlayer, false)
  assert.equal(parseDeathMessage({ text: '<Kai> death.attack.player' }), null)
})

test('kills and deaths only from server messages, de-duplicated across AI clients', () => {
  const { t, events } = tracker()
  const json = { translate: 'death.attack.player.item', with: ['Kai', 'Asher', { text: '[Diamond Sword]' }] }
  t.onServerMessage({ text: 'Kai was slain by Asher using [Diamond Sword]', json, heardBy: 'Asher' })
  t.onServerMessage({ text: 'Kai was slain by Asher using [Diamond Sword]', json, heardBy: 'Kai' })
  assert.equal(t.p('Asher').kills, 1)
  assert.equal(t.p('Kai').deaths, 1)
  assert.equal(events.filter(e => e.type === 'kill').length, 1)
  assert.equal(t.lastDeathMessageFor('Kai').killer, 'Asher')
})

test('hearts come from the max_health attribute; transfers are logged, never simulated', () => {
  const { t, events } = tracker()
  t.onMaxHealth('Asher', 20)
  t.onMaxHealth('Asher', 22)
  assert.equal(t.p('Asher').hearts, 11)
  assert.equal(events.at(-1).type, 'heartGained')
  assert.equal(t.p('Kai').hearts, null, 'no data, no hearts')
})

test('eliminations and revivals from server text and kick reasons', () => {
  const { t } = tracker()
  t.onServerMessage({ text: 'Kai has been eliminated! They ran out of hearts.', json: { text: 'Kai has been eliminated! They ran out of hearts.' } })
  assert.equal(t.isEliminated('Kai'), true)
  t.onServerMessage({ text: 'Kai has been revived by Asher', json: { text: 'Kai has been revived by Asher' } })
  assert.equal(t.isEliminated('Kai'), false)
  t.onKick({ name: 'Asher', text: 'You lost all your hearts', kind: 'eliminated' })
  assert.equal(t.isEliminated('Asher'), true)
})
