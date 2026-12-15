#!/usr/bin/env node
// Downloads the official Minecraft Java server jar for a version from Mojang's launcher
// manifest and verifies its SHA-1. The jar is never committed or redistributed.
//   node server/test/fetch-server.mjs [version=26.4] [outDir=server/test/.cache]
import fs from 'node:fs'
import path from 'node:path'
import crypto from 'node:crypto'

const version = process.argv[2] || '26.4'
const outDir = path.resolve(process.argv[3] || path.join(path.dirname(new URL(import.meta.url).pathname), '.cache'))
const get = async (url) => { const r = await fetch(url); if (!r.ok) throw new Error(`${url}: HTTP ${r.status}`); return r }
const manifest = await (await get('https://piston-meta.mojang.com/mc/game/version_manifest_v2.json')).json()
const v = manifest.versions.find(x => x.id === version)
if (!v) throw new Error(`Minecraft ${version} is not in Mojang's version manifest (latest release: ${manifest.latest.release})`)
const meta = await (await get(v.url)).json()
const s = meta.downloads.server
const jar = path.join(outDir, `server-${version}.jar`)
fs.mkdirSync(outDir, { recursive: true })
const sha1 = f => crypto.createHash('sha1').update(fs.readFileSync(f)).digest('hex')
if (!fs.existsSync(jar) || sha1(jar) !== s.sha1) {
  const buf = Buffer.from(await (await get(s.url)).arrayBuffer())
  fs.writeFileSync(jar, buf)
}
if (sha1(jar) !== s.sha1) throw new Error('SHA-1 mismatch for downloaded server jar')
fs.writeFileSync(path.join(outDir, `server-${version}.json`), JSON.stringify({ version, sha1: s.sha1, size: s.size, javaMajor: meta.javaVersion?.majorVersion, releaseTime: v.releaseTime }, null, 2))
console.log(jar)
