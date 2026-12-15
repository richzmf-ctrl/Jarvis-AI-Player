import { test } from 'node:test'
import assert from 'node:assert/strict'
import { WorkMode } from '../src/workmode/workmode.js'
import { Colonies, atlas } from '../src/cosmos/colonies.js'
import { JobBoard } from '../src/society/society.js'

test('Return Home report: only recorded activity, and gaps when the engine was not running', () => {
  let t = 1_000_000
  const now = () => t
  const jobs = new JobBoard({ now })
  let placed = 0; let stock = { oak_log: 10 }
  const entries = []
  const w = new WorkMode({
    now,
    snapshot: () => ({ resources: { ...stock }, blocksPlaced: placed }),
    entries: (a, b) => entries.filter(e => e.t >= a && e.t <= b),
    jobsDone: (a, b) => jobs.list('done').filter(j => j.doneAt >= a && j.doneAt <= b),
    postJob: j => jobs.post(j)
  })
  assert.throws(() => w.start({ hours: 30 }), /between 0 and 24/)
  const s = w.start({ hours: 2, goals: [{ kind: 'gather', item: 'oak_log', count: 32 }, { kind: 'build', title: 'Harbour wall' }], runtime: 'iphone' })
  assert.match(s.limits, /iOS suspends apps/)
  assert.equal(jobs.list('open').length, 2)
  // 10 minutes of normal heartbeats with real progress.
  for (let i = 0; i < 10; i++) { t += 60000; w.heartbeat(true) }
  const j = jobs.list('open').find(x => x.kind === 'gather'); jobs.claim(j.id, 'Rowan'); jobs.complete(j.id, 'Rowan', { inventoryCount: 32 })
  placed += 120; stock = { oak_log: 42, cobblestone: 64 }
  entries.push({ t, type: 'earth', text: 'Asher placed 120 blocks', source: 'server data' })
  // The phone suspended the app for 40 minutes: no heartbeats.
  t += 40 * 60000; w.heartbeat(true)
  // 5 minutes with no AI player connected.
  for (let i = 0; i < 5; i++) { t += 60000; w.heartbeat(false) }
  t += 60000; w.heartbeat(true)
  const r = w.stop()
  assert.equal(r.blocksPlaced, 120)
  assert.deepEqual(r.resources, { cobblestone: 64, oak_log: 32 })
  assert.equal(r.jobsCompleted.length, 1)
  assert.equal(r.coverage.gaps.length, 2)
  assert.match(r.coverage.gaps[0].reason, /no heartbeat/); assert.match(r.coverage.gaps[1].reason, /no AI player/)
  assert.equal(r.coverage.gapMinutes, 45)
  assert.equal(r.highlights.length, 1)
  assert.equal(w.session, null); assert.equal(w.history.length, 1)
})

test('Work Mode ends itself at the planned time', () => {
  let t = 0
  const w = new WorkMode({ now: () => t, snapshot: () => ({}), entries: () => [], jobsDone: () => [], postJob: j => ({ id: 'x', ...j }) })
  w.start({ hours: 0.05, runtime: 'windows' })
  t += 60000; assert.equal(w.heartbeat(true), null)
  t += 60000; assert.equal(w.heartbeat(true), null)
  t += 60000; const r = w.heartbeat(true)
  assert.equal(r.reason, 'time up')
})

test('atlas classes and sources; colonies only advance on evidence', () => {
  const a = atlas()
  for (const b of a.bodies) { assert.ok(a.sources[b.source], b.id); assert.ok(a.classes[b.class], b.id) }
  assert.deepEqual(a.bodies.filter(b => b.status === 'accessible').map(b => b.id), ['moon'])
  const c = new Colonies()
  assert.throws(() => c.found({ body: 'mars' }), /no playable region/)
  const col = c.found({ body: 'moon', by: 'Zachary' })
  assert.equal(c.recordHabitat(col.id, { ok: true, checkedBy: 'Asher' }).to, 'planned', 'a habitat without a landing is not a colony stage')
  for (const p of ['Asher', 'Kai']) c.recordLanding(col.id, { player: p, score: 1 })
  assert.equal(c.get(col.id).stage, 'habitat')
  c.recordLanding(col.id, { player: 'Theo', score: 2 })
  assert.equal(c.get(col.id).stage, 'settlement')
  assert.equal(c.map().find(b => b.id === 'mars').colonyStage, null)
})
