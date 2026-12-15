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

  // Returns { origin, size, palette, blocks: base64(Int16 [dx,dy,dz,pal,mask]*) , count }
  meshData (bot, { radius = 20, up = 16, down = 12 } = {}) {
    const reg = bot.registry
    const o = bot.entity.position.floored()
    const ox = o.x - radius; const oy = o.y - down; const oz = o.z - radius
    const sx = radius * 2 + 1; const sy = up + down + 1; const sz = radius * 2 + 1
    const grid = new Int32Array(sx * sy * sz).fill(-1) // -1 air/unknown, else palette index
    const solid = new Uint8Array(sx * sy * sz)
    const idx = (x, y, z) => (y * sz + z) * sx + x
    const paletteBefore = this.palette.length
    const vec = { x: 0, y: 0, z: 0 }
    let lastCol = null; let lastKey = null
    for (let x = 0; x < sx; x++) {
      for (let z = 0; z < sz; z++) {
        const wx = ox + x; const wz = oz + z
        const key = `${wx >> 4},${wz >> 4}`
        if (key !== lastKey) { lastKey = key; lastCol = bot.world.getColumn?.(wx >> 4, wz >> 4) || null }
        if (!lastCol) continue
        vec.x = wx & 15; vec.z = wz & 15
        for (let y = 0; y < sy; y++) {
          vec.y = oy + y
          let sid
          try { sid = lastCol.getBlockStateId(vec) } catch { continue }
          if (!sid) continue
          const b = reg.blocksByStateId[sid]
          if (!b || isAir(b.name)) continue
          const i = idx(x, y, z)
          grid[i] = this._pal(b.name)
          solid[i] = isTransparent(b.name) || isLiquid(b.name) ? 1 : 2
        }
      }
    }
    const out = []
    for (let y = 0; y < sy; y++) {
      for (let z = 0; z < sz; z++) {
        for (let x = 0; x < sx; x++) {
          const i = idx(x, y, z)
          if (grid[i] < 0) continue
          let mask = 0
          for (let f = 0; f < 6; f++) {
            const nx = x + FACES[f][0]; const ny = y + FACES[f][1]; const nz = z + FACES[f][2]
            if (nx < 0 || ny < 0 || nz < 0 || nx >= sx || ny >= sy || nz >= sz) { continue }
            const n = solid[idx(nx, ny, nz)]
            if (n === 0 || (n === 1 && solid[i] === 2) || (n === 1 && grid[idx(nx, ny, nz)] !== grid[i])) mask |= 1 << f
          }
          if (mask) out.push(x - radius, y - down, z - radius, grid[i], mask)
        }
      }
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
