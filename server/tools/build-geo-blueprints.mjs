#!/usr/bin/env node
// Generates content/geo/blueprints/<region>.json for the starter regions from public Terrarium
// elevation tiles (fetched on demand, cached under server/test/.cache/tiles). Terrain only.
//   node server/tools/build-geo-blueprints.mjs [--only id] [--placement atlas|true]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { TileCache, sampleHeightmap, ATTRIBUTION } from '../../engine/src/earth/geo.js'
import { regions, anchorFor, makeBlueprint } from '../../engine/src/earth/builder.js'

const here = path.dirname(fileURLToPath(import.meta.url))
const arg = (n, d) => { const i = process.argv.indexOf(n); return i > 0 ? process.argv[i + 1] : d }
const only = arg('--only'); const placement = arg('--placement', 'atlas')
const out = path.join(here, '..', '..', 'content', 'geo', 'blueprints')
fs.mkdirSync(out, { recursive: true })
const cache = new TileCache({ dir: path.join(here, '..', 'test', '.cache', 'tiles'), maxDiskBytes: 128 * 1048576 })
const cfg = regions()
const summary = []
for (const region of cfg.regions) {
  if (only && region.id !== only) continue
  const zoom = region.zoom || cfg.defaults.zoom
  const h = Math.max(0, Math.round(await cache.elevation(region.lat, region.lon, zoom)))
  const anchor = anchorFor(region, { defaults: cfg.defaults, placement, h })
  const heightmap = await sampleHeightmap(anchor, { size: cfg.defaults.size, zoom, cache })
  const bp = makeBlueprint({ region, anchor, heightmap, zoom, attribution: ATTRIBUTION })
  bp.placement = placement
  fs.writeFileSync(path.join(out, `${region.id}.json`), JSON.stringify(bp))
  summary.push({ id: region.id, anchorM: h, minM: bp.elevation.minM, maxM: bp.elevation.maxM, distortion: bp.distortionAtCorner.toExponential(2) })
}
console.log(JSON.stringify({ placement, tiles: cache.stats, regions: summary }, null, 1))
