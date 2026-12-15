// Structured, bounded engine log. Entries are mirrored to the host (Diagnostics screen) when a bridge is attached.
const MAX = 2000
const entries = []
let sink = null

export function setLogSink (fn) { sink = fn }
export function recentLogs (n = 200) { return entries.slice(-n) }

function write (level, scope, msg, data) {
  const e = { t: Date.now(), level, scope, msg: String(msg) }
  if (data !== undefined) e.data = data
  entries.push(e)
  if (entries.length > MAX) entries.splice(0, entries.length - MAX)
  if (process.env.ZMF_LOG_STDOUT !== '0') {
    const line = `[${new Date(e.t).toISOString()}] ${level.toUpperCase()} ${scope}: ${e.msg}`
    if (level === 'error') console.error(line); else if (process.env.ZMF_QUIET !== '1') console.log(line)
  }
  if (sink) { try { sink(e) } catch {} }
}

export function logger (scope) {
  return {
    debug: (m, d) => { if (process.env.ZMF_DEBUG) write('debug', scope, m, d) },
    info: (m, d) => write('info', scope, m, d),
    warn: (m, d) => write('warn', scope, m, d),
    error: (m, d) => write('error', scope, m, d)
  }
}
