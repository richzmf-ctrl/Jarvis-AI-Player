// Live POV feed for ZMF BlockRender (the iOS Metal/SceneKit renderer).
//
// For the selected AI client, the engine sends the blocks that client actually holds in its world
// state around its position, already reduced to *visible* blocks: a block is sent only if at least one
// face touches air/transparent space, with a 6-bit face mask. The camera pose is the bot's real
// position, eye height, yaw and pitch. Entities are the ones the client tracks.
import { colorOf, isAir, isTransparent, isLiquid } from '../world/blockColors.js'

const FACES = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]] // +x -x +y -y +z -z

export class PovFeed {
  constructor () { this.palette = []; this.index = new Map() }

  _pal (name) {
    let i = this.index.get(name)
    if (i === undefined) {
      i = this.palette.length
      const rgb = colorOf(name) || [0, 0, 0]
      this.palette.push({ name, rgb, transparent: isTransparent(name), liquid: isLiquid(name) })
      this.index.set(name, i)
    }
    return i
  }

  // Per block-state classification, cached: -1 air, else palette index * 4 + class (1 see-through, 2 solid).
  _info (reg, sid) {
    if (this._reg !== reg) { this._reg = reg; this._sidInfo = [] }
    let v = this._sidInfo[sid]
    if (v === undefined) {
      const b = reg.blocksByStateId[sid]
      v = !b || isAir(b.name) ? -1 : this._pal(b.name) * 4 + (isTransparent(b.name) || isLiquid(b.name) ? 1 : 2)
      this._sidInfo[sid] = v
    }
    return v
  }

  // Returns { origin, size, palette, blocks: base64(Int16 [dx,dy,dz,pal,mask]*) , count }
  meshData (bot, opts) {
    const it = this._mesh(bot, opts)
    let r = it.next(); while (!r.done) r = it.next()
    return r.value
  }

  // Same result, but gives the event loop back every ~8 ms so the AI clients' physics and packet
  // handling keep running while a large mesh is built (Node is single-threaded, and jitless on iOS).
  async meshDataAsync (bot, opts, sliceMs = 8) {
    const it = this._mesh(bot, opts)
    let t = Date.now(); let r = it.next()
    while (!r.done) {
      if (Date.now() - t >= sliceMs) { await new Promise(resolve => setImmediate(resolve)); t = Date.now() }
      r = it.next()
    }
    return r.value
  }

  * _mesh (bot, { radius = 20, up = 16, down = 12 } = {}) {
    const reg = bot.registry
    const o = bot.entity.position.floored()
    const ox = o.x - radius; const oy = o.y - down; const oz = o.z - radius
    const sx = radius * 2 + 1; const sy = up + down + 1; const sz = radius * 2 + 1
    const SY = sx * sz // index = y * SY + z * sx + x
    const grid = new Int32Array(sx * sy * sz).fill(-1) // -1 air/unknown, else palette index
    const solid = new Uint8Array(sx * sy * sz)
    const paletteBefore = this.palette.length
    const vec = { x: 0, y: 0, z: 0 }
    let lastCol = null; let lastCx = NaN; let lastCz = NaN
    for (let x = 0; x < sx; x++) {
      for (let z = 0; z < sz; z++) {
        const wx = ox + x; const wz = oz + z
        const cx = wx >> 4; const cz = wz >> 4
        if (cx !== lastCx || cz !== lastCz) { lastCx = cx; lastCz = cz; lastCol = bot.world.getColumn?.(cx, cz) || null }
        if (!lastCol) continue
        vec.x = wx & 15; vec.z = wz & 15
        const base = z * sx + x
        // Fast path for 1.18+ columns: read the section's palette container directly and skip
        // sections that hold no blocks. Falls back to the public getBlockStateId() otherwise.
        const secs = lastCol.sections; const minY = lastCol.minY
        const fast = Array.isArray(secs) && Number.isInteger(minY)
        const xz = (vec.z << 4) | vec.x
        for (let y = 0; y < sy; y++) {
          const wy = oy + y
          let sid
          if (fast) {
            const rel = wy - minY
            const sec = rel >= 0 ? secs[rel >> 4] : undefined
            if (!sec || sec.solidBlockCount === 0 || !sec.data) {
              if (rel >= 0) y += 15 - (rel & 15) // jump to the next section
              continue
            }
            sid = sec.data.get(((rel & 15) << 8) | xz)
          } else {
            vec.y = wy
            try { sid = lastCol.getBlockStateId(vec) } catch { continue }
          }
          if (!sid) continue
          const v = this._info(reg, sid)
          if (v < 0) continue
          const i = y * SY + base
          grid[i] = v >> 2
          solid[i] = v & 3
        }
      }
      yield
    }
    // A face is visible when the neighbour is air, or see-through next to a solid block, or a
    // different see-through block. Faces on the edge of the box are not drawn.
    const out = []
    const visible = (i, n) => { const s = solid[n]; return s === 0 || (s === 1 && (solid[i] === 2 || grid[n] !== grid[i])) }
    for (let y = 0; y < sy; y++) {
      for (let z = 0; z < sz; z++) {
        for (let x = 0; x < sx; x++) {
          const i = y * SY + z * sx + x
          if (grid[i] < 0) continue
          let mask = 0
          if (x + 1 < sx && visible(i, i + 1)) mask |= 1
          if (x > 0 && visible(i, i - 1)) mask |= 2
          if (y + 1 < sy && visible(i, i + SY)) mask |= 4
          if (y > 0 && visible(i, i - SY)) mask |= 8
          if (z + 1 < sz && visible(i, i + sx)) mask |= 16
          if (z > 0 && visible(i, i - sx)) mask |= 32
          if (mask) out.push(x - radius, y - down, z - radius, grid[i], mask)
        }
      }
      yield
    }
    const buf = Buffer.from(new Int16Array(out).buffer)
    return {
      origin: { x: o.x, y: o.y, z: o.z },
      size: { radius, up, down },
      palette: this.palette,
      paletteAdded: this.palette.length - paletteBefore,
      count: out.length / 5,
      blocks: buf.toString('base64')
    }
  }

  camera (bot) {
    const p = bot.entity.position
    return {
      x: p.x, y: p.y + (bot.entity.eyeHeight ?? 1.62), z: p.z,
      yaw: bot.entity.yaw, pitch: bot.entity.pitch,
      timeOfDay: bot.time?.timeOfDay ?? 6000,
      raining: !!bot.isRaining,
      dimension: bot.game?.dimension,
      health: bot.health, food: bot.food,
      heldItem: bot.heldItem?.name || null,
      quickBarSlot: bot.quickBarSlot,
      hotbar: Array.from({ length: 9 }, (_, i) => bot.inventory?.slots?.[36 + i]?.name || null),
      swinging: !!bot._zmfSwing && Date.now() - bot._zmfSwing < 300
    }
  }

  entities (bot, range = 48) {
    const me = bot.entity.position
    return Object.values(bot.entities)
      .filter(e => e !== bot.entity && e.position && e.position.distanceTo(me) < range)
      .slice(0, 64)
      .map(e => ({
        id: e.id, type: e.type, name: e.name, username: e.username || null, uuid: e.uuid || null,
        x: e.position.x, y: e.position.y, z: e.position.z, yaw: e.yaw, pitch: e.pitch,
        height: e.height || 1.8, width: e.width || 0.6
      }))
  }
}
