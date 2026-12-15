// EarthGeo: Earth coordinates ↔ Minecraft blocks, at 1 block = 1 metre.
//
// A region is anchored at a geodetic point (lat, lon, h). Positions are converted WGS84 → ECEF →
// local East-North-Up metres at the anchor → blocks (x = east, z = south, y = up). The flat local
// plane is accurate near the anchor and distorts with distance; distortion() reports how much, so a
// build is split into regions before the error matters. Elevation comes on demand from Terrarium
// tiles (Mapzen/Tilezen terrain data on AWS Open Data); only the tiles a region needs are fetched and
// the cache is capped, never a planetary dataset.
import fs from 'node:fs'
import path from 'node:path'
import https from 'node:https'
import { decodePNG } from './png.js'

export const WGS84 = { a: 6378137, f: 1 / 298.257223563 }
WGS84.b = WGS84.a * (1 - WGS84.f)
WGS84.e2 = WGS84.f * (2 - WGS84.f)
const R_MEAN = 6371008.8
const rad = d => d * Math.PI / 180
const deg = r => r * 180 / Math.PI

export const ATTRIBUTION = 'Elevation: Terrain Tiles (Mapzen/Tilezen) on the Registry of Open Data on AWS. Sources include SRTM and USGS 3DEP/NED (public domain), GMTED2010, ETOPO1, EU-DEM (produced using Copernicus data), Contains OS data © Crown copyright (UK), Geoscience Australia, LINZ (CC BY 4.0) and others; see https://github.com/tilezen/joerd/blob/master/docs/attribution.md'
export const TILE_URL = (z, x, y) => `https://elevation-tiles-prod.s3.amazonaws.com/terrarium/${z}/${x}/${y}.png`

export function geodeticToEcef (lat, lon, h = 0) {
  const sl = Math.sin(rad(lat)); const cl = Math.cos(rad(lat))
  const N = WGS84.a / Math.sqrt(1 - WGS84.e2 * sl * sl)
  return [(N + h) * cl * Math.cos(rad(lon)), (N + h) * cl * Math.sin(rad(lon)), (N * (1 - WGS84.e2) + h) * sl]
}

export function ecefToGeodetic (x, y, z) {
  // Bowring's method; sub-millimetre for terrestrial points.
  const { a, b, e2 } = WGS84
  const ep2 = (a * a - b * b) / (b * b)
  const p = Math.hypot(x, y)
  const th = Math.atan2(z * a, p * b)
  const lat = Math.atan2(z + ep2 * b * Math.sin(th) ** 3, p - e2 * a * Math.cos(th) ** 3)
  const lon = Math.atan2(y, x)
  const N = a / Math.sqrt(1 - e2 * Math.sin(lat) ** 2)
  return { lat: deg(lat), lon: deg(lon), h: p / Math.cos(lat) - N }
}

export class Anchor {
  // block: the Minecraft block that the anchor point maps to. y is the block for height h.
  constructor ({ lat, lon, h = 0, block = { x: 0, y: 64, z: 0 }, vertical = {} }) {
    Object.assign(this, { lat, lon, h, block })
    this.o = geodeticToEcef(lat, lon, h)
    const sl = Math.sin(rad(lat)); const cl = Math.cos(rad(lat)); const so = Math.sin(rad(lon)); const co = Math.cos(rad(lon))
    this.E = [-so, co, 0]; this.N = [-sl * co, -sl * so, cl]; this.U = [cl * co, cl * so, sl]
    // Vertical mapping: metres above the anchor → blocks, compressed above `kneeM` so mountains fit
    // the world height. Below the knee it is 1:1.
    this.vertical = { kneeM: 160, above: 0.25, minY: -64, maxY: 319, seaLevelM: 0, ...vertical }
  }

  toEnu (lat, lon, h = 0) {
    const p = geodeticToEcef(lat, lon, h)
    const d = [p[0] - this.o[0], p[1] - this.o[1], p[2] - this.o[2]]
    const dot = v => v[0] * d[0] + v[1] * d[1] + v[2] * d[2]
    return { e: dot(this.E), n: dot(this.N), u: dot(this.U) }
  }

  fromEnu (e, n, u = 0) {
    const x = this.o[0] + e * this.E[0] + n * this.N[0] + u * this.U[0]
    const y = this.o[1] + e * this.E[1] + n * this.N[1] + u * this.U[1]
    const z = this.o[2] + e * this.E[2] + n * this.N[2] + u * this.U[2]
    return ecefToGeodetic(x, y, z)
  }

  // Horizontal position in blocks. Height uses elevation (metres) through the vertical mapping, not
  // the ENU up component, so the ground stays level across a region instead of curving away.
  toBlock (lat, lon, elevationM = this.h) {
    const { e, n } = this.toEnu(lat, lon, this.h)
    return { x: this.block.x + Math.round(e), y: this.heightToY(elevationM), z: this.block.z - Math.round(n) }
  }

  fromBlock (x, z) {
    const g = this.fromEnu(x - this.block.x, -(z - this.block.z), 0)
    return { lat: g.lat, lon: g.lon }
  }

  heightToY (m) {
    const v = this.vertical
    const rel = m - this.h
    const comp = rel <= v.kneeM ? rel : v.kneeM + (rel - v.kneeM) * v.above
    return Math.max(v.minY, Math.min(v.maxY, this.block.y + Math.round(comp)))
  }

  // Relative error of distances measured on the flat plane versus the true great-circle distance.
  distortion (lat, lon) {
    const { e, n } = this.toEnu(lat, lon, this.h)
    const flat = Math.hypot(e, n)
    const gd = geodesic(this.lat, this.lon, lat, lon) * (1 + this.h / R_MEAN) // at the anchor height
    return gd < 1 ? 0 : Math.abs(flat - gd) / gd
  }

  // Largest radius (metres) whose distortion stays under `tolerance` (e.g. 0.001 = 1 block per km).
  maxRadius (tolerance = 0.001) {
    let lo = 0; let hi = 2e6
    for (let i = 0; i < 40; i++) {
      const mid = (lo + hi) / 2
      const p = this.fromEnu(mid, 0, 0)
      if (this.distortion(p.lat, p.lon) <= tolerance) lo = mid; else hi = mid
    }
    return Math.round(lo)
  }
}

export function greatCircle (lat1, lon1, lat2, lon2) {
  const dl = rad(lat2 - lat1); const dn = rad(lon2 - lon1)
  const a = Math.sin(dl / 2) ** 2 + Math.cos(rad(lat1)) * Math.cos(rad(lat2)) * Math.sin(dn / 2) ** 2
  return 2 * R_MEAN * Math.asin(Math.min(1, Math.sqrt(a)))
}

// Ellipsoidal distance (Vincenty's inverse formula), metres.
export function geodesic (lat1, lon1, lat2, lon2) {
  const { a, b, f } = WGS84
  const L = rad(lon2 - lon1)
  const U1 = Math.atan((1 - f) * Math.tan(rad(lat1))); const U2 = Math.atan((1 - f) * Math.tan(rad(lat2)))
  const sU1 = Math.sin(U1); const cU1 = Math.cos(U1); const sU2 = Math.sin(U2); const cU2 = Math.cos(U2)
  let lam = L; let prev; let iter = 0; let sS, cS, sig, ca2, c2sm
  do {
    const sl = Math.sin(lam); const cl = Math.cos(lam)
    sS = Math.sqrt((cU2 * sl) ** 2 + (cU1 * sU2 - sU1 * cU2 * cl) ** 2)
    if (sS === 0) return 0
    cS = sU1 * sU2 + cU1 * cU2 * cl
    sig = Math.atan2(sS, cS)
    const sa = cU1 * cU2 * sl / sS
    ca2 = 1 - sa * sa
    c2sm = ca2 ? cS - 2 * sU1 * sU2 / ca2 : 0
    const C = f / 16 * ca2 * (4 + f * (4 - 3 * ca2))
    prev = lam
    lam = L + (1 - C) * f * sa * (sig + C * sS * (c2sm + C * cS * (-1 + 2 * c2sm * c2sm)))
  } while (Math.abs(lam - prev) > 1e-12 && ++iter < 200)
  const u2 = ca2 * (a * a - b * b) / (b * b)
  const A = 1 + u2 / 16384 * (4096 + u2 * (-768 + u2 * (320 - 175 * u2)))
  const B = u2 / 1024 * (256 + u2 * (-128 + u2 * (74 - 47 * u2)))
  const dS = B * sS * (c2sm + B / 4 * (cS * (-1 + 2 * c2sm * c2sm) - B / 6 * c2sm * (-3 + 4 * sS * sS) * (-3 + 4 * c2sm * c2sm)))
  return b * A * (sig - dS)
}

// Web-Mercator tile math.
export function lonLatToTile (lon, lat, z) {
  const n = 2 ** z
  const x = (lon + 180) / 360 * n
  const y = (1 - Math.log(Math.tan(rad(lat)) + 1 / Math.cos(rad(lat))) / Math.PI) / 2 * n
  return { x, y }
}
export function metresPerPixel (lat, z) { return 156543.03392 * Math.cos(rad(lat)) / 2 ** z }
export const terrarium = (r, g, b) => r * 256 + g + b / 256 - 32768

export class TileCache {
  // dir: on-disk cache (optional); maxTiles in memory; maxDiskBytes caps the disk cache.
  constructor ({ dir = null, maxTiles = 64, maxDiskBytes = 64 * 1048576, fetchTile = null } = {}) {
    this.dir = dir; this.maxTiles = maxTiles; this.maxDiskBytes = maxDiskBytes
    this.mem = new Map()
    this.fetchTile = fetchTile || httpsGet
    this.stats = { fetched: 0, diskHits: 0, memHits: 0 }
    if (dir) fs.mkdirSync(dir, { recursive: true })
  }

  async tile (z, x, y) {
    const key = `${z}/${x}/${y}`
    if (this.mem.has(key)) { const t = this.mem.get(key); this.mem.delete(key); this.mem.set(key, t); this.stats.memHits++; return t }
    let buf = null
    const file = this.dir && path.join(this.dir, `${z}-${x}-${y}.png`)
    if (file && fs.existsSync(file)) { buf = fs.readFileSync(file); this.stats.diskHits++ }
    if (!buf) {
      buf = await this.fetchTile(TILE_URL(z, x, y))
      this.stats.fetched++
      if (file) { fs.writeFileSync(file, buf); this._trimDisk() }
    }
    const img = decodePNG(buf)
    const elev = new Float32Array(img.width * img.height)
    for (let i = 0; i < elev.length; i++) { const o = i * img.channels; elev[i] = terrarium(img.data[o], img.data[o + 1], img.data[o + 2]) }
    const t = { z, x, y, size: img.width, elev }
    this.mem.set(key, t)
    while (this.mem.size > this.maxTiles) this.mem.delete(this.mem.keys().next().value)
    return t
  }

  _trimDisk () {
    const files = fs.readdirSync(this.dir).map(f => { const p = path.join(this.dir, f); const s = fs.statSync(p); return { p, size: s.size, t: s.mtimeMs } }).sort((a, b) => a.t - b.t)
    let total = files.reduce((n, f) => n + f.size, 0)
    for (const f of files) { if (total <= this.maxDiskBytes) break; fs.unlinkSync(f.p); total -= f.size }
  }

  // Bilinear elevation (metres) at a point.
  async elevation (lat, lon, z = 15) {
    const t = lonLatToTile(lon, lat, z)
    const tx = Math.floor(t.x); const ty = Math.floor(t.y)
    const tile = await this.tile(z, tx, ty)
    const px = (t.x - tx) * tile.size - 0.5; const py = (t.y - ty) * tile.size - 0.5
    const x0 = Math.max(0, Math.min(tile.size - 1, Math.floor(px))); const y0 = Math.max(0, Math.min(tile.size - 1, Math.floor(py)))
    const x1 = Math.min(tile.size - 1, x0 + 1); const y1 = Math.min(tile.size - 1, y0 + 1)
    const fx = Math.max(0, Math.min(1, px - x0)); const fy = Math.max(0, Math.min(1, py - y0))
    const e = (x, y) => tile.elev[y * tile.size + x]
    return (e(x0, y0) * (1 - fx) + e(x1, y0) * fx) * (1 - fy) + (e(x0, y1) * (1 - fx) + e(x1, y1) * fx) * fy
  }
}

function httpsGet (url) {
  return new Promise((resolve, reject) => {
    https.get(url, { headers: { 'user-agent': 'ZMF-MindCraft-EarthGeo' } }, res => {
      if (res.statusCode !== 200) { res.resume(); return reject(new Error(`tile ${url}: HTTP ${res.statusCode}`)) }
      const chunks = []; res.on('data', c => chunks.push(c)); res.on('end', () => resolve(Buffer.concat(chunks)))
    }).on('error', reject)
  })
}

// Samples a size×size block heightmap around the anchor (block centre per column).
export async function sampleHeightmap (anchor, { size = 128, zoom = 15, cache, originOffset = { x: 0, z: 0 } }) {
  const half = Math.floor(size / 2)
  const elev = new Float32Array(size * size)
  for (let j = 0; j < size; j++) {
    for (let i = 0; i < size; i++) {
      const bx = anchor.block.x + originOffset.x - half + i; const bz = anchor.block.z + originOffset.z - half + j
      const g = anchor.fromBlock(bx + 0.5, bz + 0.5)
      elev[j * size + i] = await cache.elevation(g.lat, g.lon, zoom)
    }
  }
  return { size, elev, x0: anchor.block.x + originOffset.x - half, z0: anchor.block.z + originOffset.z - half, metresPerPixel: metresPerPixel(anchor.lat, zoom) }
}
