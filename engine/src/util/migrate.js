// Save migrations. Before the first write of a new engine version, the whole state directory is
// copied to backups/<time>-from-<old version>/ and the migration only adds new documents and fields;
// it never deletes or overwrites the user's existing SMP data (servers, players, seasons, memories,
// journals, lifesteal standings). Migrations are idempotent and recorded in the `schema` document.
import fs from 'node:fs'
import path from 'node:path'

export const SCHEMA = 3 // 1 = V0.1.0, 2 = V0.2.0, 3 = V0.3.0

const MIGRATIONS = {
  // V0.1.0 → V0.2.0: new documents for One Block Earth; existing documents keep every field.
  2: (store) => {
    const added = []
    const ensure = (name, value) => { if (!fs.existsSync(store.file(name))) { store.write(name, value); added.push(name) } }
    ensure('resources', null)
    ensure('economy', null)
    ensure('society', null)
    ensure('jobs', null)
    ensure('earth', { placement: 'atlas', regions: {}, ledger: null })
    // Seasons gain a preset id where missing (V0.1.0 only had Lifesteal S1).
    const seasons = store.read('seasons', [])
    let changed = false
    for (const s of seasons) if (!s.preset) { s.preset = 'lifesteal-s1'; changed = true }
    if (changed) { store.write('seasons', seasons); added.push('seasons.preset') }
    const settings = store.read('settings', null)
    if (settings && !settings.povProfile) { settings.povProfile = 'BALANCED'; store.write('settings', settings); added.push('settings.povProfile') }
    return added
  },
  // V0.2.0 → V0.3.0: One Block Universe documents (families, colonies, Work Mode, speed). Existing
  // documents are untouched; server profiles gain RCON defaults when they are next read.
  3: (store) => {
    const added = []
    for (const name of ['lifedna', 'colonies', 'workmode', 'speed']) if (!fs.existsSync(store.file(name))) { store.write(name, null); added.push(name) }
    return added
  }
}

function copyDir (src, dst) {
  fs.mkdirSync(dst, { recursive: true })
  for (const e of fs.readdirSync(src, { withFileTypes: true })) {
    const s = path.join(src, e.name); const d = path.join(dst, e.name)
    if (e.isDirectory()) copyDir(s, d); else fs.copyFileSync(s, d)
  }
}

// dataDir: the engine data directory; store: JsonStore on dataDir/state.
export function migrate ({ dataDir, store, engineVersion, now = () => new Date() }) {
  const schema = store.read('schema', null)
  const hasData = fs.existsSync(store.dir) && store.list().some(n => n !== 'schema')
  const from = schema?.version ?? (hasData ? 1 : SCHEMA)
  const result = { from, to: SCHEMA, backup: null, applied: [] }
  if (from >= SCHEMA) {
    if (!schema) store.write('schema', { version: SCHEMA, engine: engineVersion, history: [] })
    return result
  }
  const stamp = now().toISOString().replace(/[:.]/g, '-')
  const backup = path.join(dataDir, 'backups', `${stamp}-from-schema-${from}`)
  for (const sub of ['state', 'journals', 'replays', 'chronicle']) {
    const src = path.join(dataDir, sub)
    if (fs.existsSync(src)) copyDir(src, path.join(backup, sub))
  }
  result.backup = backup
  for (let v = from + 1; v <= SCHEMA; v++) result.applied.push({ version: v, changes: MIGRATIONS[v](store) })
  const history = (schema?.history || []).concat([{ from, to: SCHEMA, at: now().toISOString(), backup, engine: engineVersion }])
  store.write('schema', { version: SCHEMA, engine: engineVersion, history })
  return result
}

const SAVED = ['state', 'journals', 'replays', 'chronicle']

export function listBackups (dataDir) {
  const dir = path.join(dataDir, 'backups')
  if (!fs.existsSync(dir)) return []
  return fs.readdirSync(dir).sort().map(name => {
    const p = path.join(dir, name)
    let bytes = 0; const walk = d => { for (const e of fs.readdirSync(d, { withFileTypes: true })) { const q = path.join(d, e.name); if (e.isDirectory()) walk(q); else bytes += fs.statSync(q).size } }
    try { walk(p) } catch {}
    return { name, path: p, bytes, parts: SAVED.filter(s => fs.existsSync(path.join(p, s))) }
  })
}

// Copies the current save into backups/<time>-<label>/.
export function createBackup (dataDir, label = 'manual', now = () => new Date()) {
  const name = `${now().toISOString().replace(/[:.]/g, '-')}-${String(label).replace(/[^a-z0-9-]/gi, '').slice(0, 30) || 'manual'}`
  const dst = path.join(dataDir, 'backups', name)
  for (const sub of SAVED) { const src = path.join(dataDir, sub); if (fs.existsSync(src)) copyDir(src, path.join(dst, sub)) }
  return { name, path: dst }
}

// Restores a backup. The current civilisation is first saved as its own backup, so a restore can
// itself be undone. Requires the caller to pass approve: true and the backup's exact name.
export function restoreBackup (dataDir, { name, approve, confirmName }, now = () => new Date()) {
  if (approve !== true || confirmName !== name) throw new Error('Restoring replaces the current civilisation. Approve it explicitly and confirm the backup name.')
  const src = path.join(dataDir, 'backups', path.basename(String(name)))
  if (!fs.existsSync(src)) throw new Error('unknown backup')
  const safety = createBackup(dataDir, 'before-restore', now)
  for (const sub of SAVED) {
    const cur = path.join(dataDir, sub); const from = path.join(src, sub)
    if (!fs.existsSync(from)) continue
    fs.rmSync(cur, { recursive: true, force: true }); copyDir(from, cur)
  }
  return { restored: name, safetyBackup: safety.name, restartRequired: true }
}
