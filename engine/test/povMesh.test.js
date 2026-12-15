// The POV mesher's fast section path must give exactly what the public chunk API gives, and the
// async version must give the event loop back while building. Uses real 26.4 chunk sections.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { PovFeed } from '../src/render/povFeed.js'
const require = createRequire(import.meta.url)
const registry = require('prismarine-registry')('26.4')
const Chunk = require('prismarine-chunk')(registry)
const { Vec3 } = require('vec3')

function world () {
  const cols = new Map(); const st = n => registry.blocksByName[n].defaultState
  for (let cx = -3; cx < 3; cx++) for (let cz = -3; cz < 3; cz++) {
    const c = new Chunk({ minY: -64, worldHeight: 384 })
    for (let x = 0; x < 16; x++) for (let z = 0; z < 16; z++) {
      const h = 62 + ((x * 7 + z * 3 + cx * 5) % 5)
      for (let y = 50; y <= h; y++) c.setBlockStateId(new Vec3(x, y, z), y === h ? st('grass_block') : y > h - 3 ? st('dirt') : st('stone'))
      if ((x + z) % 9 === 0) c.setBlockStateId(new Vec3(x, h + 1, z), st('water'))
      if ((x * 3 + z) % 11 === 0) c.setBlockStateId(new Vec3(x, h + 1, z), st('glass'))
    }
    cols.set(`${cx},${cz}`, c)
  }
  return cols
}

test('fast section path equals the public getBlockStateId path; async equals sync', async () => {
  const cols = world()
  const fastBot = { registry, world: { getColumn: (x, z) => cols.get(`${x},${z}`) }, entity: { position: new Vec3(0.5, 66, 0.5) } }
  // Wrapper that exposes only getBlockStateId (forces the fallback path).
  const slowBot = { ...fastBot, world: { getColumn: (x, z) => { const c = cols.get(`${x},${z}`); return c && { getBlockStateId: p => c.getBlockStateId(p) } } } }
  const a = new PovFeed().meshData(fastBot, { radius: 20, up: 16, down: 12 })
  const b = new PovFeed().meshData(slowBot, { radius: 20, up: 16, down: 12 })
  assert.ok(a.count > 500)
  assert.equal(a.blocks, b.blocks)
  assert.deepEqual(a.palette, b.palette)
  let ticks = 0; const iv = setInterval(() => ticks++, 0)
  const c = await new PovFeed().meshDataAsync(fastBot, { radius: 32, up: 24, down: 16 }, 1)
  clearInterval(iv)
  assert.equal(c.blocks, new PovFeed().meshData(fastBot, { radius: 32, up: 24, down: 16 }).blocks)
  assert.ok(ticks > 0, 'the async mesher never yielded')
})
