// ZMF Chronos: who should be online, and when.
//
// Chronos only runs while the iOS app is running (foreground, or the short background time iOS
// grants). It does not keep the app alive and does not wake it. Each evaluation returns the set of
// players that should be online now; the engine applies it with the controlled login sequence.
//
// Schedule per player (profile.schedule):
//   mode: 'always' | 'windows' | 'manual'
//   windows: [{ days: [0..6], start: 'HH:MM', end: 'HH:MM' }]   (device local time; may cross midnight)
//   randomSessions: { enabled, perDay, minMinutes, maxMinutes }  (sessions inside the windows)
//   override: { state: 'online'|'offline', until: epochMs } | null  (manual override)
// Group events (season.events): premiere, meeting, battle, arrival, finale – they force their
// listed players online for their duration (arrival: first time a player may join at all).
import crypto from 'node:crypto'

const mins = s => { const [h, m] = String(s).split(':').map(Number); return h * 60 + (m || 0) }

function seeded (seed) {
  let h = crypto.createHash('sha256').update(seed).digest()
  let i = 0
  return () => { if (i >= 28) { h = crypto.createHash('sha256').update(h).digest(); i = 0 } const v = h.readUInt32LE(i) / 2 ** 32; i += 4; return v }
}

export function inWindow (w, date) {
  const day = date.getDay()
  const m = date.getHours() * 60 + date.getMinutes()
  const s = mins(w.start); const e = mins(w.end)
  if (s <= e) return w.days.includes(day) && m >= s && m < e
  const prev = (day + 6) % 7
  return (w.days.includes(day) && m >= s) || (w.days.includes(prev) && m < e)
}

// Deterministic random sessions for a player and day: same answer every evaluation that day.
export function randomSessionsFor (playerId, schedule, date) {
  const rs = schedule.randomSessions
  if (!rs?.enabled) return []
  const dayKey = `${playerId}:${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`
  const rnd = seeded(dayKey)
  const windows = (schedule.windows || []).filter(w => w.days.includes(date.getDay()))
  if (!windows.length) return []
  const out = []
  for (let i = 0; i < Math.max(1, Math.min(6, rs.perDay)); i++) {
    const w = windows[Math.floor(rnd() * windows.length)]
    const s = mins(w.start); let e = mins(w.end); if (e <= s) e += 1440
    const len = rs.minMinutes + rnd() * Math.max(0, rs.maxMinutes - rs.minMinutes)
    const startM = s + rnd() * Math.max(0, e - s - len)
    out.push({ start: Math.round(startM), end: Math.round(Math.min(e, startM + len)) })
  }
  return out
}

export function evaluate ({ profiles, events = [], now = new Date(), objectiveBias = () => 0 }) {
  const t = now.getTime()
  const result = {}
  const minute = now.getHours() * 60 + now.getMinutes()
  for (const p of profiles) {
    const s = p.schedule || { mode: 'always' }
    let want = false; let reason = 'off schedule'
    const arrival = events.find(e => e.type === 'arrival' && (e.players || []).includes(p.id))
    if (arrival && t < Date.parse(arrival.at)) { result[p.id] = { online: false, reason: `arrives ${arrival.at}` }; continue }
    if (s.override && (!s.override.until || s.override.until > t)) {
      result[p.id] = { online: s.override.state === 'online', reason: 'manual override' }
      continue
    }
    const ev = events.find(e => e.type !== 'arrival' && (!e.players?.length || e.players.includes(p.id)) && t >= Date.parse(e.at) && t < Date.parse(e.at) + (e.durationMin || 60) * 60000)
    if (ev) { result[p.id] = { online: true, reason: `${ev.type}: ${ev.title || ''}`.trim() }; continue }
    if (s.mode === 'always') { want = true; reason = 'always on' } else if (s.mode === 'manual') { want = false; reason = 'manual only' } else if (s.mode === 'windows') {
      const inside = (s.windows || []).some(w => inWindow(w, now))
      if (inside && s.randomSessions?.enabled) {
        const sessions = randomSessionsFor(p.id, s, now)
        want = sessions.some(x => minute >= x.start && minute < x.end)
        reason = want ? 'random session' : 'between random sessions'
      } else { want = inside; reason = inside ? 'schedule window' : 'outside windows' }
    }
    // Agents may stretch or cut a session a little based on their objectives (bias -1..1 ⇒ ±15 min).
    const bias = objectiveBias(p.id)
    if (bias && s.mode === 'windows') {
      const shifted = new Date(t - bias * 15 * 60000)
      const insideShifted = (s.windows || []).some(w => inWindow(w, shifted))
      if (insideShifted !== want) { want = insideShifted; reason += bias > 0 ? ' (stayed longer for objectives)' : ' (left early)' }
    }
    result[p.id] = { online: want, reason }
  }
  return result
}
