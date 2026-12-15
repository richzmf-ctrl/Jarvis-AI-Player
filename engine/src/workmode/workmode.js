// Work Mode ("BUILD WHILE I'M AT WORK") and the Return Home report.
//
// Work Mode posts the chosen goals to the job board and keeps a heartbeat while the engine runs.
// The Return Home report is built only from records: chronicle entries, jobs the server verified,
// block placements the server confirmed, and inventory observations. Time without heartbeats (the
// phone suspended the app, the PC slept, the engine was closed) and time with no AI player
// connected are reported as gaps; no activity is attributed to them.

const GAP_MS = 150000 // a missed heartbeat window (heartbeat every 60 s)

export const WORK_GOALS = {
  gather: { name: 'Gather', fields: ['item', 'count'] },
  build: { name: 'Build project', fields: ['title'] },
  farm: { name: 'Tend farms', fields: [] },
  sew: { name: 'Finish sewing orders', fields: [] },
  explore: { name: 'Survey nearby land', fields: [] }
}

export class WorkMode {
  constructor ({ now = () => Date.now(), snapshot, entries, jobsDone, postJob } = {}) {
    Object.assign(this, { now, snapshot, entries, jobsDone, postJob })
    this.session = null
    this.history = []
  }

  start ({ hours = 8, goals = [], runtime = 'iphone' } = {}) {
    if (this.session) throw new Error('Work Mode is already running')
    if (!(hours > 0 && hours <= 24)) throw new Error('hours must be between 0 and 24')
    if (!['iphone', 'windows'].includes(runtime)) throw new Error('runtime must be iphone or windows')
    const t = this.now()
    const posted = []
    for (const g of goals) {
      if (!WORK_GOALS[g.kind]) throw new Error(`unknown goal ${g.kind}`)
      const title = g.kind === 'gather' ? `Gather ${g.count || 1} ${g.item}` : g.kind === 'build' ? String(g.title || 'Build project').slice(0, 80) : WORK_GOALS[g.kind].name
      posted.push(this.postJob({ title, kind: g.kind === 'farm' ? 'farm' : g.kind === 'sew' ? 'craft' : g.kind, item: g.item || null, count: g.count || 1, postedBy: 'Work Mode', verify: g.kind === 'gather' ? { type: 'inventory', count: g.count || 1 } : { type: 'guidance' } }).id)
    }
    this.session = {
      id: `work_${t}`, startedAt: t, until: t + hours * 3600000, runtime, goals, jobs: posted,
      start: this.snapshot(), beats: [{ t, online: true }], gaps: [],
      limits: runtime === 'iphone'
        ? 'iPhone: iOS suspends apps in the background. AI players only act while ZMF is open in the foreground (plugged in, screen on, Auto-Lock off), or during brief background time. Use the Windows runtime for a full work day.'
        : 'Windows runtime: runs while the PC is awake and the runtime is open.'
    }
    return this.session
  }

  // online: at least one AI player is connected to the server.
  heartbeat (online) {
    const s = this.session; if (!s) return null
    const t = this.now()
    const last = s.beats[s.beats.length - 1]
    if (t - last.t > GAP_MS) s.gaps.push({ from: last.t, to: t, reason: 'engine not running (no heartbeat)' })
    else if (!online && last.online) s.gaps.push({ from: t, to: null, reason: 'no AI player connected to the server' })
    else if (online && !last.online) { const g = [...s.gaps].reverse().find(x => x.to == null); if (g) g.to = t }
    s.beats.push({ t, online: !!online })
    if (s.beats.length > 2000) s.beats.splice(1, s.beats.length - 2000)
    return t >= s.until ? this.stop('time up') : null
  }

  stop (reason = 'stopped by user') {
    const s = this.session; if (!s) throw new Error('Work Mode is not running')
    const r = this.report(reason)
    this.history.push(r); if (this.history.length > 50) this.history.shift()
    this.session = null
    return r
  }

  report (reason = 'in progress') {
    const s = this.session; if (!s) return this.history[this.history.length - 1] || null
    const t = this.now()
    const last = s.beats[s.beats.length - 1]
    const gaps = s.gaps.map(g => ({ ...g, to: g.to ?? t }))
    if (t - last.t > GAP_MS) gaps.push({ from: last.t, to: t, reason: 'engine not running (no heartbeat)' })
    const gapMs = gaps.reduce((a, g) => a + (g.to - g.from), 0)
    const end = this.snapshot()
    const res = {}
    for (const k of new Set([...Object.keys(s.start.resources || {}), ...Object.keys(end.resources || {})])) {
      const d = (end.resources?.[k] || 0) - (s.start.resources?.[k] || 0); if (d) res[k] = d
    }
    const entries = this.entries(s.startedAt, t)
    const byType = {}; for (const e of entries) byType[e.type] = (byType[e.type] || 0) + 1
    const jobs = this.jobsDone(s.startedAt, t)
    return {
      id: s.id, reason, runtime: s.runtime, window: { from: s.startedAt, to: t, plannedUntil: s.until },
      coverage: { totalMinutes: Math.round((t - s.startedAt) / 60000), gapMinutes: Math.round(gapMs / 60000), gaps },
      blocksPlaced: (end.blocksPlaced || 0) - (s.start.blocksPlaced || 0),
      resources: Object.fromEntries(Object.entries(res).sort((a, b) => Math.abs(b[1]) - Math.abs(a[1])).slice(0, 30)),
      jobsCompleted: jobs.map(j => ({ id: j.id, title: j.title, by: j.completedBy || j.claimedBy, evidence: j.evidence || null })),
      workGoals: s.jobs,
      events: byType,
      highlights: entries.filter(e => ['earth', 'colony', 'family', 'era', 'job', 'speed', 'election'].includes(e.type)).slice(-40).map(e => ({ t: e.t, type: e.type, text: e.text, source: e.source })),
      census: { start: s.start.census || null, end: end.census || null },
      limits: s.limits,
      basis: 'Only recorded server data and engine records. Gaps are periods with no data; nothing is attributed to them.'
    }
  }

  toJSON () { return { session: this.session, history: this.history } }
  load (s) { if (s) { this.session = s.session || null; this.history = s.history || [] } }
}
