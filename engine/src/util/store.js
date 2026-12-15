// Small durable JSON document store with atomic writes (write temp file, fsync, rename).
// Each document lives in its own file under the engine data directory, which the iOS host
// places inside the app's Application Support container (excluded from iCloud backup for tokens:
// tokens never go here, they go to the iOS Keychain through the bridge).
import fs from 'node:fs'
import path from 'node:path'

export class JsonStore {
  constructor (dir) {
    this.dir = dir
    fs.mkdirSync(dir, { recursive: true })
    this._timers = new Map()
  }

  file (name) {
    if (!/^[a-zA-Z0-9._-]+$/.test(name)) throw new Error(`invalid document name: ${name}`)
    return path.join(this.dir, name + '.json')
  }

  read (name, fallback) {
    try {
      return JSON.parse(fs.readFileSync(this.file(name), 'utf8'))
    } catch (e) {
      if (e.code !== 'ENOENT') {
        // Preserve a corrupt document for diagnostics instead of silently discarding it.
        try { fs.renameSync(this.file(name), this.file(name) + '.corrupt-' + Date.now()) } catch {}
      }
      return typeof fallback === 'function' ? fallback() : structuredClone(fallback)
    }
  }

  // After a backup restore the old engine must never write again (its memory is stale).
  freeze () { this.frozen = true; for (const t of this._timers.values()) clearTimeout(t); this._timers.clear() }

  write (name, value) {
    if (this.frozen) return
    const target = this.file(name)
    const tmp = target + '.tmp-' + process.pid
    const fd = fs.openSync(tmp, 'w')
    try {
      fs.writeSync(fd, JSON.stringify(value, null, 1))
      fs.fsyncSync(fd)
    } finally { fs.closeSync(fd) }
    fs.renameSync(tmp, target)
  }

  // Coalesce frequent writes (agent memories change many times a second during combat).
  writeSoon (name, getValue, delayMs = 1500) {
    if (this.frozen || this._timers.has(name)) return
    this._timers.set(name, setTimeout(() => {
      this._timers.delete(name)
      try { this.write(name, getValue()) } catch {}
    }, delayMs))
    this._timers.get(name).unref?.()
  }

  flushAll (getters) {
    for (const [name, t] of this._timers) {
      clearTimeout(t)
      const g = getters?.[name]
      if (g) this.write(name, g())
    }
    this._timers.clear()
  }

  list (prefix = '') {
    return fs.readdirSync(this.dir).filter(f => f.endsWith('.json') && f.startsWith(prefix)).map(f => f.slice(0, -5))
  }

  remove (name) { try { fs.unlinkSync(this.file(name)) } catch {} }
}
