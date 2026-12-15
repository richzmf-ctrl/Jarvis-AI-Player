import { test } from 'node:test'
import assert from 'node:assert/strict'
import { evaluate, inWindow, randomSessionsFor } from '../src/chronos.js'

const at = (s) => new Date(s)
const p = (id, schedule) => ({ id, schedule })

test('windows, including ones that cross midnight', () => {
  const w = { days: [5], start: '22:00', end: '02:00' } // Friday night
  assert.ok(inWindow(w, at('2026-12-18T23:00:00')))   // Fri 23:00
  assert.ok(inWindow(w, at('2026-12-19T01:30:00')))   // Sat 01:30
  assert.ok(!inWindow(w, at('2026-12-19T03:00:00')))
})

test('manual override wins, events force players online, arrivals wait', () => {
  const profiles = [
    p('a', { mode: 'windows', windows: [{ days: [1], start: '18:00', end: '20:00' }] }),
    p('b', { mode: 'manual', override: { state: 'online', until: Date.parse('2026-12-31') } }),
    p('c', { mode: 'always' })
  ]
  const events = [
    { type: 'meeting', at: '2026-12-15T12:00:00', durationMin: 30, players: ['a'] },
    { type: 'arrival', at: '2026-12-20T00:00:00', players: ['c'] }
  ]
  const r = evaluate({ profiles, events, now: at('2026-12-15T12:10:00') })
  assert.equal(r.a.online, true); assert.match(r.a.reason, /meeting/)
  assert.equal(r.b.online, true); assert.equal(r.b.reason, 'manual override')
  assert.equal(r.c.online, false); assert.match(r.c.reason, /arrives/)
})

test('random sessions are deterministic per player and day and stay in windows', () => {
  const s = { mode: 'windows', windows: [{ days: [2], start: '17:00', end: '23:00' }], randomSessions: { enabled: true, perDay: 2, minMinutes: 30, maxMinutes: 90 } }
  const d = at('2026-12-15T18:00:00') // Tuesday
  const a = randomSessionsFor('x', s, d); const b = randomSessionsFor('x', s, d)
  assert.deepEqual(a, b)
  for (const x of a) { assert.ok(x.start >= 17 * 60 && x.end <= 23 * 60); assert.ok(x.end - x.start >= 29) }
})
