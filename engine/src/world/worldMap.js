// Live World Map (administrator view). Built from chunk columns the AI clients legitimately received.
// This map is shown to the user only. It is never put into any agent's prompt or memory: agents know
// only what PlayerDNA holds (their own observations and what they were told).
import { colorOf, isAir } from './blockColors.js'

export class WorldMap {
  constructor ({ emit }) {
    this.emit = emit
    this.palette = [[0, 0, 0]] // index 0 = unknown
    this.paletteIndex = new Map()
    this.tiles = new Map() // `${dim}:${cx}:${cz}` -> { dim, cx, cz, colors: Uint8Array(256), heights: Int16Array(256), t }
    this.markers = new Map() // id -> marker
    this.trails = new Map() // playerId -> [{x,z,t}]
    this.positions = new Map() // name -> {x,y,z,dim,ai,t}
    this.pendingTiles = new Set()
  }

  _pal (name) {
    let i = this.paletteIndex.get(name)
    if (i !== undefined) return i
    const c = colorOf(name) || [0, 0, 0]
    i = this.palette.length
    if (i > 254) return 0
    this.palette.push(c)
    this.paletteIndex.set(name, i)
    this.emit?.('map.palette', { index: i, name, rgb: c })
    return i
  }

  // Called on a bot's chunkColumnLoad / blockUpdate. Computes top surface colour per column.
  ingestColumn (bot, cx, cz) {
    const dim = bot.game?.dimension || 'overworld'
    const key = `${dim}:${cx}:${cz}`
    const col = bot.world.getColumn?.(cx, cz)
    if (!col) return
    const minY = col.minY ?? bot.game?.minY ?? -64
    const top = dim.includes('nether') ? 120 : (minY + (col.worldHeight ?? 384) - 1)
    const colors = new Uint8Array(256); const heights = new Int16Array(256)
    const pos = { x: 0, y: 0, z: 0 }
    const reg = bot.registry
    for (let x = 0; x < 16; x++) {
      for (let z = 0; z < 16; z++) {
        pos.x = x; pos.z = z
        let found = 0; let h = minY
        for (let y = top; y >= minY; y--) {
          pos.y = y
          const sid = col.getBlockStateId(pos)
          if (!sid) continue
          const b = reg.blocksByStateId[sid]
          if (!b || isAir(b.name)) continue
          found = this._pal(b.name); h = y; break
        }
        colors[z * 16 + x] = found; heights[z * 16 + x] = h
      }
    }
    this.tiles.set(key, { dim, cx, cz, colors, heights, t: Date.now() })
    this.pendingTiles.add(key)
  }

  // Batched tile updates for the host (base64 to keep the bridge light).
  flushTiles (max = 24) {
    const out = []
    for (const key of this.pendingTiles) {
      const t = this.tiles.get(key)
      if (t) out.push({ dim: t.dim, cx: t.cx, cz: t.cz, colors: Buffer.from(t.colors).toString('base64'), heights: Buffer.from(t.heights.buffer).toString('base64') })
      this.pendingTiles.delete(key)
      if (out.length >= max) break
    }
    return out
  }

  tilesNear (dim, x, z, radiusChunks = 8) {
    const cx0 = Math.floor(x / 16); const cz0 = Math.floor(z / 16)
    const out = []
    for (const t of this.tiles.values()) {
      if (t.dim !== dim || Math.abs(t.cx - cx0) > radiusChunks || Math.abs(t.cz - cz0) > radiusChunks) continue
      out.push({ dim: t.dim, cx: t.cx, cz: t.cz, colors: Buffer.from(t.colors).toString('base64'), heights: Buffer.from(t.heights.buffer).toString('base64') })
    }
    return out
  }

  updatePosition (name, pos, dim, { ai = false, playerId = null } = {}) {
    this.positions.set(name, { name, x: pos.x, y: pos.y, z: pos.z, dim, ai, playerId, t: Date.now() })
    if (ai && playerId) {
      const tr = this.trails.get(playerId) || []
      const last = tr[tr.length - 1]
      if (!last || Math.hypot(last.x - pos.x, last.z - pos.z) > 4) {
        tr.push({ x: Math.round(pos.x), z: Math.round(pos.z), dim, t: Date.now() })
        if (tr.length > 2000) tr.splice(0, 500)
        this.trails.set(playerId, tr)
      }
    }
  }

  addMarker (m) { const id = m.id || `${m.type}-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`; const e = { id, t: Date.now(), ...m }; this.markers.set(id, e); this.emit?.('map.marker', e); return e }
  removeMarker (id) { this.markers.delete(id) }

  state () {
    return { palette: this.palette, positions: [...this.positions.values()], markers: [...this.markers.values()], trails: Object.fromEntries(this.trails), tileCount: this.tiles.size }
  }
}
