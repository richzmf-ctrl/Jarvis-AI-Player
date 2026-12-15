// Season event journal: append-only JSON Lines file per season. Every entry records its source
// (server message, server attribute, kick reason, agent chat, user action) so the recap generator and
// the user can see exactly where a claim came from.
import fs from 'node:fs'
import path from 'node:path'

export class Journal {
  constructor (dir, seasonId, onAdd) {
    this.file = path.join(dir, `journal-${seasonId}.jsonl`)
    fs.mkdirSync(dir, { recursive: true })
    this.onAdd = onAdd
    this.seq = 0
    this.cache = []
    if (fs.existsSync(this.file)) {
      for (const line of fs.readFileSync(this.file, 'utf8').split('\n')) {
        if (!line.trim()) continue
        try { const e = JSON.parse(line); this.cache.push(e); this.seq = Math.max(this.seq, e.seq || 0) } catch {}
      }
    }
  }

  add (event) {
    const e = { seq: ++this.seq, t: Date.now(), ...event }
    fs.appendFileSync(this.file, JSON.stringify(e) + '\n')
    this.cache.push(e)
    if (this.cache.length > 5000) this.cache.splice(0, 1000)
    this.onAdd?.(e)
    return e
  }

  list ({ since = 0, types, limit = 500 } = {}) {
    return this.cache.filter(e => e.seq > since && (!types || types.includes(e.type))).slice(-limit)
  }

  between (t0, t1) { return this.cache.filter(e => e.t >= t0 && e.t <= t1) }
}
