// TEST FIXTURE ONLY. An in-process Minecraft 26.4 *protocol* server built on node-minecraft-protocol's
// server implementation, bound to 127.0.0.1. It speaks the real 26.4 wire format (handshake, login,
// compression, configuration, registry data, play) so the engine's VirtualClient code can be tested
// without a Minecraft server jar. It runs in offline mode because it is a local test double: the
// production engine always connects with Microsoft authentication (see src/accounts.js).
// It is NOT a Minecraft server: there is no game simulation beyond what each test scripts.
import { createRequire } from 'node:module'
import { once } from 'node:events'
import net from 'node:net'
const require = createRequire(import.meta.url)
const mc = require('minecraft-protocol')
const { Vec3 } = require('vec3')
const nbt = require('prismarine-nbt')

export const VERSION = '26.4'

export async function freePort () {
  const s = net.createServer(); s.listen(0, '127.0.0.1'); await once(s, 'listening')
  const { port } = s.address(); s.close(); return port
}

export function buildWorld (registry) {
  const Chunk = require('prismarine-chunk')(registry)
  const id = n => registry.blocksByName[n].defaultState
  const chunks = new Map()
  for (let cx = -1; cx <= 1; cx++) {
    for (let cz = -1; cz <= 1; cz++) {
      const chunk = new Chunk({ minY: -64, worldHeight: 384 })
      for (let x = 0; x < 16; x++) {
        for (let z = 0; z < 16; z++) {
          chunk.setBlockStateId(new Vec3(x, -64, z), id('bedrock'))
          for (let y = -63; y < 60; y++) chunk.setBlockStateId(new Vec3(x, y, z), id('stone'))
          for (let y = 60; y < 64; y++) chunk.setBlockStateId(new Vec3(x, y, z), id('dirt'))
          chunk.setBlockStateId(new Vec3(x, 64, z), id('grass_block'))
          for (let y = 65; y < 320; y++) chunk.setSkyLight(new Vec3(x, y, z), 15)
        }
      }
      if (cx === 1 && cz === 0) { // a small oak tree at world (20, 65..69, 4)
        for (let y = 65; y < 70; y++) chunk.setBlockStateId(new Vec3(4, y, 4), id('oak_log'))
        for (let dx = -1; dx <= 1; dx++) for (let dz = -1; dz <= 1; dz++) chunk.setBlockStateId(new Vec3(4 + dx, 70, 4 + dz), id('oak_leaves'))
      }
      if (cx === 0 && cz === 0) chunk.setBlockStateId(new Vec3(8, 65, 8), id('crafting_table'))
      chunks.set(`${cx},${cz}`, { cx, cz, chunk })
    }
  }
  return chunks
}

function chunkPacket ({ cx, cz, chunk }) {
  const lights = chunk.dumpLight()
  return {
    x: cx,
    z: cz,
    heightmaps: [],
    chunkData: chunk.dump(),
    blockEntities: [],
    skyLightMask: lights.skyLightMask,
    blockLightMask: lights.blockLightMask,
    emptySkyLightMask: lights.emptySkyLightMask,
    emptyBlockLightMask: lights.emptyBlockLightMask,
    skyLight: lights.skyLight,
    blockLight: lights.blockLight
  }
}

export async function startLoopbackServer ({ spawn = { x: 0.5, y: 65, z: 0.5 } } = {}) {
  const port = await freePort()
  const server = mc.createServer({ 'online-mode': false, host: '127.0.0.1', port, version: VERSION, motd: 'ZMF loopback 26.4', maxPlayers: 10 })
  await once(server, 'listening')
  const registry = require('prismarine-registry')(VERSION)
  const world = buildWorld(registry)
  const received = new Map() // username -> [{name, data}]
  const clients = new Map()
  let nextEntity = 100

  server.on('playerJoin', (client) => {
    const entityId = nextEntity++
    client.zmfEntityId = entityId
    clients.set(client.username, client)
    const log = []
    received.set(client.username, log)
    client.on('packet', (data, meta) => { log.push({ name: meta.name, data, t: Date.now() }) })
    client.on('chat_message', (packet) => {
      for (const c of clients.values()) {
        c.write('system_chat', { content: nbt.comp({ text: nbt.string(`<${client.username}> ${packet.message}`) }), isActionBar: false })
      }
    })
    client.on('end', () => clients.delete(client.username))
    client.write('login', { ...registry.loginPacket, entityId, enforcesSecureChat: false })
    for (const c of world.values()) client.write('map_chunk', chunkPacket(c))
    client.write('position', {
      teleportId: 1, x: spawn.x, y: spawn.y, z: spawn.z, dx: 0, dy: 0, dz: 0, yaw: 0, pitch: 0,
      flags: { x: false, y: false, z: false, yaw: false, pitch: false }
    })
    client.write('update_health', { health: 20, food: 20, foodSaturation: 5 })
  })

  return {
    port,
    server,
    registry,
    received,
    clients,
    packetsFrom: (username, name) => (received.get(username) || []).filter(p => !name || p.name === name),
    setHealth: (username, health, food = 20) => clients.get(username)?.write('update_health', { health, food, foodSaturation: 0 }),
    setMaxHealth: (username, value) => {
      const c = clients.get(username)
      c?.write('entity_update_attributes', { entityId: c.zmfEntityId, properties: [{ key: 'generic.max_health', value, modifiers: [] }] })
    },
    kick: (username, text) => clients.get(username)?.end(text),
    // Vanilla-style translatable component (e.g. a death message) as the 26.4 NBT text component.
    broadcastTranslate: (key, args) => {
      const content = nbt.comp({ translate: nbt.string(key), with: nbt.list(nbt.comp(args.map(a => ({ text: nbt.string(a), insertion: nbt.string(a) })))) })
      for (const c of clients.values()) c.write('system_chat', { content, isActionBar: false })
    },
    chatFromHuman: (name, text) => { for (const c of clients.values()) c.write('system_chat', { content: nbt.comp({ text: nbt.string(`<${name}> ${text}`) }), isActionBar: false }) },
    broadcastSystem: (text) => { for (const c of clients.values()) c.write('system_chat', { content: nbt.comp({ text: nbt.string(text) }), isActionBar: false }) },
    close: () => new Promise(resolve => { server.close(); setTimeout(resolve, 100) })
  }
}

// Test-only bot factory: same mineflayer.createBot the engine uses, pointed at the loopback server in
// offline mode. Never used by production code.
export function loopbackCreateBot (usernameFor) {
  const mineflayer = require('mineflayer')
  return (opts) => mineflayer.createBot({ ...opts, auth: 'offline', username: usernameFor(opts), profilesFolder: undefined, onMsaCode: undefined })
}
