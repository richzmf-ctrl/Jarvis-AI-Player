import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
export function tmpDir (prefix = 'zmf-') { return fs.mkdtempSync(path.join(os.tmpdir(), prefix)) }
export const wait = ms => new Promise(r => setTimeout(r, ms))
export async function until (fn, { timeout = 10000, every = 50, what = 'condition' } = {}) {
  const t0 = Date.now()
  while (Date.now() - t0 < timeout) { const v = await fn(); if (v) return v; await wait(every) }
  throw new Error('timed out waiting for ' + what)
}
