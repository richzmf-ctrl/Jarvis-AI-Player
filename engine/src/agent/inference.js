// J.A.R.V.I.S. inference scheduling. All AI players share ONE local model instance in the iOS host
// (llama.cpp + Metal). The engine decides who gets the model next:
//   priority 0  emergency  (never used for real-time combat: reflexes handle that without the model)
//   priority 1  chat reply to a human / direct address
//   priority 2  chat reply to another AI, social decisions
//   priority 3  routine planning when an agent is idle
//   priority 4  background (memory summaries, season recaps)
// Requests are coalesced per agent and kind (a newer request replaces a queued older one), dropped
// when the agent disconnects, and throttled by the host's thermal state.
import { logger } from '../util/log.js'
const log = logger('jarvis')

export class InferenceScheduler {
  constructor ({ backend, maxQueue = 24 }) {
    this.backend = backend // async ({messages, grammar, maxTokens, temperature}) => {text, tokens, ms}
    this.queue = []
    this.running = null
    this.maxQueue = maxQueue
    this.paused = false
    this.thermal = 'nominal' // nominal | fair | serious | critical (from iOS ProcessInfo.thermalState)
    this.stats = { completed: 0, failed: 0, dropped: 0, totalMs: 0, totalTokens: 0, lastTokensPerSec: null, byPriority: {} }
  }

  setThermal (state) { this.thermal = state }

  // Under thermal pressure only urgent work runs; routine planning waits.
  _allowed (req) {
    if (this.paused) return false
    if (this.thermal === 'critical') return req.priority <= 1
    if (this.thermal === 'serious') return req.priority <= 2
    return true
  }

  submit ({ agentId, kind, priority = 3, messages, grammar, maxTokens = 160, temperature = 0.7 }) {
    return new Promise((resolve, reject) => {
      const existing = this.queue.findIndex(r => r.agentId === agentId && r.kind === kind)
      if (existing >= 0) { const [old] = this.queue.splice(existing, 1); old.reject(Object.assign(new Error('superseded'), { code: 'ESUPERSEDED' })); this.stats.dropped++ }
      if (this.queue.length >= this.maxQueue) {
        const worst = this.queue.reduce((w, r, i) => (r.priority > this.queue[w].priority ? i : w), 0)
        if (this.queue[worst].priority >= priority) {
          const [old] = this.queue.splice(worst, 1); old.reject(Object.assign(new Error('queue full'), { code: 'EQUEUEFULL' })); this.stats.dropped++
        } else { reject(Object.assign(new Error('queue full'), { code: 'EQUEUEFULL' })); return }
      }
      this.queue.push({ agentId, kind, priority, messages, grammar, maxTokens, temperature, resolve, reject, t: Date.now() })
      this.queue.sort((a, b) => a.priority - b.priority || a.t - b.t)
      this._pump()
    })
  }

  cancelAgent (agentId) {
    this.queue = this.queue.filter(r => {
      if (r.agentId !== agentId) return true
      r.reject(Object.assign(new Error('cancelled'), { code: 'ECANCELLED' })); this.stats.dropped++; return false
    })
  }

  async _pump () {
    if (this.running) return
    const idx = this.queue.findIndex(r => this._allowed(r))
    if (idx < 0) { if (this.queue.length) setTimeout(() => this._pump(), 2000); return }
    const [req] = this.queue.splice(idx, 1)
    this.running = req
    const started = Date.now()
    try {
      const res = await this.backend({ messages: req.messages, grammar: req.grammar, maxTokens: req.maxTokens, temperature: req.temperature, priority: req.priority })
      const ms = res.ms ?? (Date.now() - started)
      this.stats.completed++; this.stats.totalMs += ms; this.stats.totalTokens += res.tokens || 0
      if (res.tokens && ms) this.stats.lastTokensPerSec = +(res.tokens / (ms / 1000)).toFixed(1)
      const p = this.stats.byPriority[req.priority] ||= { n: 0, waitMs: 0 }
      p.n++; p.waitMs += started - req.t
      req.resolve(res)
    } catch (e) {
      this.stats.failed++
      log.warn(`inference failed for ${req.agentId}/${req.kind}: ${e.message}`)
      req.reject(e)
    } finally {
      this.running = null
      setImmediate(() => this._pump())
    }
  }

  status () {
    return {
      queued: this.queue.map(r => ({ agentId: r.agentId, kind: r.kind, priority: r.priority, waitingMs: Date.now() - r.t })),
      running: this.running ? { agentId: this.running.agentId, kind: this.running.kind } : null,
      thermal: this.thermal,
      paused: this.paused,
      stats: { ...this.stats, avgMs: this.stats.completed ? Math.round(this.stats.totalMs / this.stats.completed) : null }
    }
  }
}

// Backend that forwards to the iOS host's llama.cpp engine through the bridge.
export function hostBackend (bridge) {
  return async (req) => {
    const res = await bridge.request('llm.complete', req, { timeoutMs: 180000 })
    if (!res || typeof res.text !== 'string') throw new Error('host returned no text')
    return res
  }
}
