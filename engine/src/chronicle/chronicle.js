// The Chronicle: the season's history archive. Entries are appended as they happen, each with its
// source (server message, server data, player chat, engine); snapshots of the civilization's state
// are stored incrementally (only what changed since the previous snapshot) so a long season stays
// small on the phone. A full state for any snapshot is rebuilt by replaying the deltas.
import fs from 'node:fs'
import path from 'node:path'

const SOURCES = new Set(['server message', 'server data', 'player chat', 'engine', 'user'])

function diff (a, b, prefix = '') {
  const out = {}
  const keys = new Set([...Object.keys(a || {}), ...Object.keys(b || {})])
  for (const k of keys) {
    const x = a?.[k]; const y = b?.[k]
    if (x && y && typeof x === 'object' && typeof y === 'object' && !Array.isArray(x) && !Array.isArray(y)) Object.assign(out, diff(x, y, prefix + k + '.'))
    else if (JSON.stringify(x) !== JSON.stringify(y)) out[prefix + k] = y === undefined ? null : y
  }
  return out
}

function applyDelta (state, delta) {
  const s = JSON.parse(JSON.stringify(state || {}))
  for (const [p, v] of Object.entries(delta)) {
    const parts = p.split('.'); let o = s
    for (const k of parts.slice(0, -1)) o = (o[k] ||= {})
    if (v === null) delete o[parts.at(-1)]; else o[parts.at(-1)] = v
  }
  return s
}

export class Chronicle {
  constructor (dir, { now = () => Date.now() } = {}) {
    this.dir = dir
    this.now = now
    fs.mkdirSync(dir, { recursive: true })
    this.entriesFile = path.join(dir, 'entries.jsonl')
    this.snapFile = path.join(dir, 'snapshots.jsonl')
    this.entries = readLines(this.entriesFile)
    this.snaps = readLines(this.snapFile)
    this.last = this.snaps.length ? this.stateAt(this.snaps.length - 1) : null
  }

  add ({ type, text, source, age = null, data = null }) {
    if (!SOURCES.has(source)) throw new Error(`chronicle source must be one of: ${[...SOURCES].join(', ')}`)
    const e = { id: this.entries.length + 1, t: this.now(), type, text: String(text || '').slice(0, 400), source, age, data }
    this.entries.push(e)
    fs.appendFileSync(this.entriesFile, JSON.stringify(e) + '\n')
    return e
  }

  // Stores only the fields that changed since the previous snapshot.
  snapshot (state, label = '') {
    const delta = diff(this.last || {}, state)
    if (this.last && !Object.keys(delta).length) return null
    const s = { i: this.snaps.length, t: this.now(), label, full: this.last ? undefined : state, delta: this.last ? delta : undefined }
    this.snaps.push(s)
    fs.appendFileSync(this.snapFile, JSON.stringify(s) + '\n')
    this.last = JSON.parse(JSON.stringify(state))
    return { i: s.i, changed: Object.keys(delta).length }
  }

  stateAt (i) {
    let st = null
    for (const s of this.snaps.slice(0, i + 1)) st = s.full ? JSON.parse(JSON.stringify(s.full)) : applyDelta(st, s.delta)
    return st
  }

  list ({ since = 0, types = null, limit = 200 } = {}) {
    return this.entries.filter(e => e.t >= since && (!types || types.includes(e.type))).slice(-limit)
  }

  timeline () { return this.snaps.map(s => ({ i: s.i, t: s.t, label: s.label, size: JSON.stringify(s.full || s.delta).length })) }
}

function readLines (f) {
  if (!fs.existsSync(f)) return []
  return fs.readFileSync(f, 'utf8').split('\n').filter(Boolean).map(l => { try { return JSON.parse(l) } catch { return null } }).filter(Boolean)
}

export { diff, applyDelta }
