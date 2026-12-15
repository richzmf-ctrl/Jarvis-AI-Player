import { test } from 'node:test'
import assert from 'node:assert/strict'
import { ChronosSpeed, effectiveRequest, buildPauseMs } from '../src/server/speed.js'
import { parseTickQuery, engineCommandAllowed } from '../src/server/rcon.js'

// A stand-in for the server's RCON answers: a game clock that advances at most `capacity` ticks/s.
function fakeServer (capacity) {
  let rate = 20; let frozen = false; let gt = 0; let last = Date.now(); const sent = []
  const advance = () => { const now = Date.now(); if (!frozen) gt += Math.min(rate, capacity) * (now - last) / 1000; last = now }
  return {
    sent,
    async command (c) {
      advance(); sent.push(c)
      let m
      if (c === 'tick freeze') { frozen = true; return 'The game has been frozen' }
      if (c === 'tick unfreeze') { frozen = false; return 'The game is running normally' }
      if ((m = /^tick rate ([\d.]+)$/.exec(c))) { rate = Number(m[1]); return `Set the target tick rate to ${rate} per second` }
      if (c === 'tick query') return `${frozen ? 'The game is frozen' : 'The game is running normally'}Target tick rate: ${rate.toFixed(1)} per second.\nAverage time per tick: ${(1000 / capacity).toFixed(1)}ms (Target: ${(1000 / rate).toFixed(1)}ms)`
      if (c === 'time query gametime') return `The time is ${Math.floor(gt)}`
      return ''
    }
  }
}
const wait = ms => new Promise(resolve => setTimeout(resolve, ms))

test('mode caps and the human hold', () => {
  const r = effectiveRequest({ requested: { world: 100, construction: 100, ai: 2, citizens: 1 }, mode: 'engineering', humansOnline: [] })
  assert.equal(r.values.world, 20); assert.equal(r.values.construction, 10)
  const h = effectiveRequest({ requested: { world: 10, construction: 5, ai: 2, citizens: 1 }, mode: 'fastforward', humansOnline: ['Zachary'] })
  assert.equal(h.values.world, 1); assert.equal(h.values.construction, 1); assert.equal(h.values.ai, 2)
  assert.ok(h.reasons.some(x => /Zachary is online/.test(x)))
})

test('only listed multipliers and subsystems are accepted', async () => {
  const ctl = new ChronosSpeed({ getRcon: async () => fakeServer(1000) })
  await assert.rejects(ctl.set({ requested: { world: 7 } }), /multiplier must be one of/)
  await assert.rejects(ctl.set({ requested: { blocks: 2 } }), /unknown subsystem/)
  await assert.rejects(ctl.set({ mode: 'creative' }), /unknown mode/)
})

test('auto-throttle lowers the applied rate to what is measured, keeps the request, and recovers', async () => {
  const srv = fakeServer(110) // the server can only manage 110 ticks/s = 5.5x
  const ctl = new ChronosSpeed({ getRcon: async () => srv })
  await ctl.set({ mode: 'engineering', requested: { world: 20 } })
  assert.ok(srv.sent.includes('tick rate 400'))
  for (let i = 0; i < 6 && ctl.state.throttledTo == null; i++) { await wait(120); await ctl.sample() }
  assert.equal(ctl.state.throttledTo, 5)
  assert.equal(ctl.state.applied.world, 5)
  assert.equal(ctl.state.requested.world, 20)
  assert.ok(srv.sent.includes('tick rate 100'))
})

test('0x freezes and leaving 0x unfreezes', async () => {
  const srv = fakeServer(1000)
  const ctl = new ChronosSpeed({ getRcon: async () => srv })
  await ctl.set({ requested: { world: 0 } })
  assert.equal(srv.sent.at(-1), 'tick freeze')
  await ctl.set({ requested: { world: 2 } })
  assert.ok(srv.sent.includes('tick unfreeze')); assert.equal(srv.sent.at(-1), 'tick rate 40')
})

test('build pause follows the watch pace and the construction multiplier', () => {
  assert.equal(buildPauseMs('normal', 1), 0)
  assert.equal(buildPauseMs('slow', 1), 1500)
  assert.equal(buildPauseMs('slow', 3), 500)
  assert.equal(buildPauseMs('normal', 0), null)
})

test('tick query parsing and the engine command allow-list', () => {
  const q = parseTickQuery("The game is running, but can't keep up with the target tick rateTarget tick rate: 2000.0 per second.\nAverage time per tick: 15.0ms (Target: 0.5ms)Percentiles: P50: 0.0ms P95: 15.1ms P99: 70.1ms. Sample: 100")
  assert.equal(q.targetRate, 2000); assert.equal(q.msPerTick, 15); assert.equal(q.behind, true); assert.equal(q.p95, 15.1)
  assert.equal(engineCommandAllowed('tick rate 40'), true)
  assert.equal(engineCommandAllowed('op Asher'), false)
  assert.equal(engineCommandAllowed('tick rate 40; op Asher'), false)
})

test('after a server restart the applied rate is sent again; a console change is adopted, not fought', async () => {
  let srv = fakeServer(1000)
  const ctl = new ChronosSpeed({ getRcon: async () => srv })
  await ctl.set({ mode: 'engineering', requested: { world: 10 } })
  assert.equal(srv.sent.at(-1), 'tick rate 200')
  srv = fakeServer(1000) // crash + restart: vanilla is back at 20 ticks/s
  const r = await ctl.sample()
  assert.equal(r.drift.action, 're-applied')
  assert.ok(srv.sent.includes('tick rate 200'))
  assert.equal(ctl.state.applied.world, 10)
  await srv.command('tick rate 60') // an administrator types /tick rate 60 in the console
  const r2 = await ctl.sample()
  assert.equal(r2.drift.action, 'adopted')
  assert.equal(ctl.state.applied.world, 3)
  assert.ok(!srv.sent.slice(-3).some(c => c === 'tick rate 200'), 'ZMF must not override the console')
})
