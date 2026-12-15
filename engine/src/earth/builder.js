// EarthBuilder: turns a region blueprint into construction plans and keeps the build ledger.
//
// Strict survival is the only mode in V0.2.0: every block comes from a player's inventory, is
// placed by that player through PlanExecutor and counts only once the world shows it. The ledger
// records who placed what; terrain that was not built that way (pre-generated, or placed by
// commands) is never counted as AI-built. Engineering survival is listed but not available yet.
import fs from 'node:fs'
import path from 'node:path'
import { readJSON, contentDir } from '../content/index.js'
import { Anchor } from './geo.js'

export const MODES = {
  strict: { name: 'Strict survival', available: true, text: 'Players gather every block and place it by hand from their inventories.' },
  engineering: { name: 'Engineering survival', available: false, text: 'Survival with machines (flying machines, tunnel bores) moving terrain. Not available in V0.2.0.' }
}

export const TILE = 16
const SURFACE = ['minecraft:grass_block', 'minecraft:sand', 'minecraft:stone', 'minecraft:water', 'minecraft:gravel']

export function regions () { return readJSON('geo/regions.json') }

export function loadBlueprint (id) {
  const f = path.join(contentDir(), 'geo', 'blueprints', `${id}.json`)
  if (!fs.existsSync(f)) return null
  const bp = JSON.parse(fs.readFileSync(f, 'utf8'))
  bp.heightsArr = Int16Array.from(Buffer.from(bp.heights, 'base64').reduce((a, _, i, b) => { if (i % 2 === 0) a.push(b.readInt16LE(i)); return a }, []))
  bp.surfaceArr = Uint8Array.from(Buffer.from(bp.surface, 'base64'))
  return bp
}

// Blueprint data from a sampled heightmap (see geo.sampleHeightmap).
export function makeBlueprint ({ region, anchor, heightmap, zoom, attribution }) {
  const { size, elev } = heightmap
  const heights = new Int16Array(size * size)
  const surface = new Uint8Array(size * size)
  for (let j = 0; j < size; j++) {
    for (let i = 0; i < size; i++) {
      const k = j * size + i
      const m = elev[k]
      heights[k] = anchor.heightToY(Math.max(m, 0))
      const nb = [elev[k - 1], elev[k + 1], elev[k - size], elev[k + size]].filter(v => v !== undefined)
      const slope = Math.max(...nb.map(v => Math.abs(v - m)))
      surface[k] = m <= 0.5 ? 3 : m <= 2.5 ? 1 : slope >= 2 ? 2 : 0
    }
  }
  const hb = Buffer.alloc(heights.length * 2); heights.forEach((v, i) => hb.writeInt16LE(v, i * 2))
  const corner = anchor.fromBlock(anchor.block.x + size / 2, anchor.block.z + size / 2)
  return {
    id: region.id, name: region.name, size, zoom,
    anchor: { lat: anchor.lat, lon: anchor.lon, h: anchor.h, block: anchor.block, vertical: anchor.vertical },
    origin: { x: heightmap.x0, z: heightmap.z0 },
    heights: hb.toString('base64'), surface: Buffer.from(surface).toString('base64'), palette: SURFACE,
    elevation: { minM: Math.round(Math.min(...elev) * 10) / 10, maxM: Math.round(Math.max(...elev) * 10) / 10, metresPerPixel: Math.round(heightmap.metresPerPixel * 100) / 100 },
    distortionAtCorner: anchor.distortion(corner.lat, corner.lon),
    water: 'Guessed from elevation (at or below 0.5 m above sea level). Rivers and lakes above sea level are not detected.',
    landmarks: region.landmarks || [], notes: region.notes || '', attribution, generatedAt: new Date().toISOString()
  }
}

// Construction layout for one 16x16 tile: the surface block of each column and `depth - 1` support
// blocks under it (a floating shell; it is placed outward from existing ground or structure).
// Water columns get a floor block and a water source on top.
export function tileLayout (bp, tx, tz, { depth = 2 } = {}) {
  const blocks = []; const fluids = []
  const size = bp.size
  for (let dz = 0; dz < TILE; dz++) {
    for (let dx = 0; dx < TILE; dx++) {
      const i = tx * TILE + dx; const j = tz * TILE + dz
      if (i >= size || j >= size) continue
      const k = j * size + i
      const x = bp.origin.x + i; const z = bp.origin.z + j; const y = bp.heightsArr[k]
      const kind = bp.palette[bp.surfaceArr[k]]
      if (kind === 'minecraft:water') {
        blocks.push([x, y - 1, z, 'minecraft:sand'])
        fluids.push([x, y, z, 'water'])
        continue
      }
      blocks.push([x, y, z, kind])
      for (let d = 1; d < depth; d++) blocks.push([x, y - d, z, kind === 'minecraft:stone' ? 'minecraft:stone' : 'minecraft:dirt'])
    }
  }
  return { anchor: 'world', blocks, fluids, tile: { tx, tz } }
}

export function tileCount (bp) { return Math.ceil(bp.size / TILE) ** 2 }

// The build ledger: provenance of every blueprint block placed by a player.
export class BuildLedger {
  constructor ({ now = () => Date.now() } = {}) { this.placed = new Map(); this.verified = new Set(); this.surveyed = new Map(); this.now = now }

  key (x, y, z) { return `${x},${y},${z}` }

  survey (regionId, { by }) { this.surveyed.set(regionId, { by, t: this.now() }) }

  // From PlanExecutor results: only 'ok' placements by a player count.
  recordResults (regionId, results, player) {
    let n = 0
    for (const r of results) {
      if (r.result !== 'ok' || !['place', 'pour'].includes(r.kind)) continue
      this.placed.set(this.key(r.x, r.y, r.z), { region: regionId, block: r.block || r.fluid, by: player, t: this.now(), source: 'player inventory' })
      n++
    }
    return n
  }

  // blockAt(x,y,z) → name as a connected client sees it. Placed blocks still there are verified.
  verify (blockAt) {
    let ok = 0; let missing = 0
    for (const [k, p] of this.placed) {
      const [x, y, z] = k.split(',').map(Number)
      const name = blockAt(x, y, z)
      if (name == null) continue // not loaded: unknown, not counted either way
      if (String(name).replace(/^minecraft:/, '') === String(p.block).replace(/^minecraft:/, '')) { this.verified.add(k); ok++ } else { this.verified.delete(k); missing++ }
    }
    return { verified: ok, missing }
  }

  regionStatus (bp) {
    const keysByTile = new Map()
    let planned = 0; let verified = 0
    for (let tz = 0; tz < Math.ceil(bp.size / TILE); tz++) {
      for (let tx = 0; tx < Math.ceil(bp.size / TILE); tx++) {
        const layout = tileLayout(bp, tx, tz)
        const cells = [...layout.blocks, ...layout.fluids].map(b => this.key(b[0], b[1], b[2]))
        const v = cells.filter(c => this.verified.has(c)).length
        planned += cells.length; verified += v
        keysByTile.set(`${tx},${tz}`, { cells: cells.length, verified: v })
      }
    }
    const tiles = [...keysByTile.values()]
    const status = verified === planned && planned > 0 ? 'verified' : verified > 0 || [...this.placed.values()].some(p => p.region === bp.id) ? 'under-construction' : this.surveyed.has(bp.id) ? 'surveyed' : 'planned'
    return { id: bp.id, status, planned, verified, fraction: planned ? verified / planned : 0, verifiedTiles: tiles.filter(t => t.verified === t.cells).length, tiles: tiles.length }
  }

  milestones (statuses) {
    const ms = readJSON('geo/milestones.json').milestones
    const verifiedBlocks = this.verified.size
    const facts = {
      surveyedRegions: this.surveyed.size,
      verifiedBlocks,
      verifiedTiles: statuses.reduce((n, s) => n + s.verifiedTiles, 0),
      verifiedWaterColumns: [...this.placed.entries()].filter(([k, p]) => p.block === 'water' && this.verified.has(k)).length,
      verifiedReliefM: (() => { const ys = [...this.verified].map(k => Number(k.split(',')[1])); return ys.length ? Math.max(...ys) - Math.min(...ys) : 0 })(),
      regionVerifiedFraction: Math.max(0, ...statuses.map(s => s.fraction)),
      regionsStarted: statuses.filter(s => s.status === 'under-construction' || s.status === 'verified').length,
      regionsVerified: statuses.filter(s => s.status === 'verified').length
    }
    return ms.map(m => { const [k, v] = Object.entries(m.rule)[0]; return { ...m, reached: facts[k] >= v, value: facts[k] } })
  }

  toJSON () { return { placed: [...this.placed], verified: [...this.verified], surveyed: [...this.surveyed] } }
  load (s) { if (!s) return; this.placed = new Map(s.placed || []); this.verified = new Set(s.verified || []); this.surveyed = new Map(s.surveyed || []) }
}

// Where a region sits in the Minecraft world.
//  'atlas': regions in a grid near spawn, 256 blocks apart (playable; distances between regions are
//           not true, and the app says so).
//  'true':  equirectangular placement at 1 block = 1 m (x = R·lon, z = −R·lat); New York is about
//           8 million blocks from spawn. True distances along the equator only.
export function worldBlockFor (region, { placement = 'atlas', anchorY = 64, index = 0 } = {}) {
  if (placement === 'true') {
    const R = 6371008.8
    return { x: Math.round(R * region.lon * Math.PI / 180), y: anchorY, z: Math.round(-R * region.lat * Math.PI / 180) }
  }
  const col = index % 4; const row = Math.floor(index / 4)
  return { x: 256 + col * 256, y: anchorY, z: 256 + row * 256 }
}

export function anchorFor (region, { defaults = regions().defaults, placement = 'atlas', h = region.h || 0 } = {}) {
  const index = regions().regions.findIndex(r => r.id === region.id)
  return new Anchor({ lat: region.lat, lon: region.lon, h, block: worldBlockFor(region, { placement, anchorY: defaults.anchorY, index: Math.max(0, index) }), vertical: defaults.vertical })
}
