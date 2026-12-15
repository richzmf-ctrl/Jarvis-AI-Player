import { test } from 'node:test'
import assert from 'node:assert/strict'
import zlib from 'node:zlib'
import { Anchor, geodeticToEcef, ecefToGeodetic, geodesic, lonLatToTile, terrarium, TileCache } from '../src/earth/geo.js'
import { decodePNG } from '../src/earth/png.js'
import { regions, loadBlueprint, tileLayout, BuildLedger, worldBlockFor, MODES } from '../src/earth/builder.js'
import { makePlan } from '../src/build/planner.js'

function png (w, h, rgb) { // tiny RGB PNG with filter 0 rows
  const raw = Buffer.alloc((w * 3 + 1) * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) rgb(x, y).forEach((v, c) => { raw[y * (w * 3 + 1) + 1 + x * 3 + c] = v })
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const crc = Buffer.alloc(4); return Buffer.concat([len, Buffer.from(type), data, crc]) }
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 2
  return Buffer.concat([Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))])
}

test('WGS84 ↔ ECEF round trip is sub-millimetre', () => {
  for (const [lat, lon, h] of [[40.7, -74, 10], [-33.9, 151.2, 50], [89.9, 10, 0], [0, 0, 0]]) {
    const g = ecefToGeodetic(...geodeticToEcef(lat, lon, h))
    assert.ok(Math.abs(g.lat - lat) < 1e-9 && Math.abs(g.lon - lon) < 1e-9 && Math.abs(g.h - h) < 1e-3)
  }
})

test('1 block = 1 metre: blocks east and south of the anchor match distances on the ground', () => {
  const a = new Anchor({ lat: 51.5, lon: -0.12, block: { x: 1000, y: 64, z: -500 } })
  const p = a.fromBlock(1100, -500) // 100 blocks east
  assert.ok(Math.abs(geodesic(51.5, -0.12, p.lat, p.lon) - 100) < 0.01)
  const back = a.toBlock(p.lat, p.lon)
  assert.deepEqual([back.x, back.z], [1100, -500])
  const s = a.fromBlock(1000, -400) // +z is south
  assert.ok(s.lat < 51.5)
  // Distortion grows with distance and stays tiny inside a region.
  assert.ok(a.distortion(p.lat, p.lon) < 1e-6)
  assert.ok(a.maxRadius(1e-3) > 100000)
})

test('vertical mapping compresses mountains above the knee and clamps to world height', () => {
  const a = new Anchor({ lat: 27.98, lon: 86.92, h: 0, block: { x: 0, y: 64, z: 0 } })
  assert.equal(a.heightToY(100), 164)
  assert.equal(a.heightToY(160 + 200), 64 + 160 + 50)
  assert.equal(a.heightToY(8848), 319)
})

test('Terrarium tiles: PNG decoding and elevation formula', () => {
  const buf = png(4, 4, (x, y) => [128, x * 10, y * 64]) // 128*256 - 32768 = 0 m, + x*10 + y/4
  const img = decodePNG(buf)
  assert.equal(img.width, 4)
  assert.equal(terrarium(...img.data.subarray(((2 * 4) + 3) * 3, ((2 * 4) + 3) * 3 + 3)), 30 + 128 / 256)
  const t = lonLatToTile(0, 0, 1)
  assert.deepEqual([t.x, t.y], [1, 1])
})

test('tile cache fetches on demand only and caps memory', async () => {
  let fetched = 0
  const cache = new TileCache({ maxTiles: 2, fetchTile: async () => { fetched++; return png(2, 2, () => [128, 5, 0]) } })
  assert.equal(await cache.elevation(10, 10, 5), 5)
  await cache.elevation(10, 10, 5)
  assert.equal(fetched, 1)
  await cache.elevation(50, 50, 5); await cache.elevation(-50, -50, 5)
  assert.ok(cache.mem.size <= 2)
})

test('starter regions have blueprints whose tiles become survival construction plans', () => {
  const cfg = regions()
  assert.equal(cfg.regions.length, 10)
  for (const r of cfg.regions) {
    const bp = loadBlueprint(r.id)
    assert.ok(bp, `${r.id} blueprint missing`)
    assert.equal(bp.heightsArr.length, bp.size * bp.size)
    assert.ok(bp.attribution.includes('Terrain Tiles'))
  }
  const bp = loadBlueprint('rome_colosseum')
  const layout = tileLayout(bp, 0, 0)
  assert.ok(layout.blocks.length >= 256)
  const plan = makePlan(layout, { x: 0, y: 0, z: 0 }, { isSolidAt: () => false })
  // A floating shell needs a starting support; with none, the planner reports every block.
  assert.equal(plan.unsupported.length, layout.blocks.length)
  const first = layout.blocks[0]
  const supported = makePlan(layout, { x: 0, y: 0, z: 0 }, { isSolidAt: (x, y, z) => x === first[0] && y === first[1] - 2 && z === first[2] })
  assert.ok(supported.unsupported.length < layout.blocks.length)
  assert.ok(supported.materials['minecraft:dirt'] > 0 || supported.materials['minecraft:stone'] > 0)
})

test('the build ledger counts only player-placed blocks that the world shows', () => {
  const bp = loadBlueprint('tokyo_imperial_palace')
  const ledger = new BuildLedger()
  assert.equal(ledger.regionStatus(bp).status, 'planned')
  ledger.survey(bp.id, { by: 'Asher' })
  assert.equal(ledger.regionStatus(bp).status, 'surveyed')
  const layout = tileLayout(bp, 0, 0)
  const [x, y, z, block] = layout.blocks[0]
  ledger.recordResults(bp.id, [{ kind: 'place', x, y, z, block, result: 'ok' }, { kind: 'place', x: x + 1, y, z, block, result: 'rejected' }], 'Asher')
  assert.equal(ledger.placed.size, 1)
  ledger.verify(() => null) // not loaded: no change
  assert.equal(ledger.verified.size, 0)
  ledger.verify((bx, by, bz) => (bx === x && by === y && bz === z ? block : 'air'))
  assert.equal(ledger.verified.size, 1)
  const st = ledger.regionStatus(bp)
  assert.equal(st.status, 'under-construction')
  assert.equal(st.verified, 1)
  const ms = ledger.milestones([st])
  assert.equal(ms.find(m => m.id === 1).reached, true)
  assert.equal(ms.find(m => m.id === 2).reached, false)
  // A block that disappears from the world stops counting.
  ledger.verify(() => 'air')
  assert.equal(ledger.verified.size, 0)
  assert.equal(MODES.engineering.available, false)
})

test('atlas placement keeps regions near spawn; true placement is equirectangular', () => {
  const r = regions().regions[1]
  const atlas = worldBlockFor(r, { index: 1 })
  assert.ok(Math.abs(atlas.x) < 2000 && Math.abs(atlas.z) < 2000)
  const t = worldBlockFor(r, { placement: 'true' })
  assert.ok(t.x < -8e6 && t.z < -4e6)
})
