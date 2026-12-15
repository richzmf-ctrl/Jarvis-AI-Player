import { test } from 'node:test'
import assert from 'node:assert/strict'
import { InferenceScheduler } from '../src/agent/inference.js'
import { wait } from './helpers.js'

test('one model, priority order, coalescing per agent, thermal gating', async () => {
  const order = []
  let release
  const gate = new Promise(r => { release = r })
  const s = new InferenceScheduler({ backend: async (req) => { order.push(req.messages); if (req.messages === 'first') await gate; return { text: 'ok', tokens: 10, ms: 100 } } })
  const first = s.submit({ agentId: 'a', kind: 'plan', priority: 3, messages: 'first' })
  await wait(5)
  const p3 = s.submit({ agentId: 'b', kind: 'plan', priority: 3, messages: 'plan-b-old' })
  const p3b = s.submit({ agentId: 'b', kind: 'plan', priority: 3, messages: 'plan-b-new' })
  const p1 = s.submit({ agentId: 'c', kind: 'chat', priority: 1, messages: 'chat-c' })
  await assert.rejects(p3, /superseded/)
  release()
  await Promise.all([first, p3b, p1])
  assert.deepEqual(order, ['first', 'chat-c', 'plan-b-new'])
  s.setThermal('critical')
  let ran = false
  const blocked = s.submit({ agentId: 'd', kind: 'plan', priority: 3, messages: 'x' }).then(() => { ran = true })
  await wait(50)
  assert.equal(ran, false, 'routine planning waits under critical thermal state')
  s.setThermal('nominal'); s.cancelAgent('d'); await blocked.catch(() => {})
  assert.equal(s.status().stats.completed, 3)
})
