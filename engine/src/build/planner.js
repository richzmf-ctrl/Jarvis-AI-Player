// ZMF BlueprintArchitect: turns a blueprint layout (farm or EarthBuilder region) into an ordered,
// survival-legal construction plan. A plan never creates blocks: every action names the item that
// must be in the builder's inventory, and the executor checks the server's answer for each one.
//
// Layout format (relative to an anchor):
//   blocks: [[dx,dy,dz,'minecraft:block']]   solid blocks to place
//   fluids: [[dx,dy,dz,'water'|'lava']]       poured from buckets, after all blocks
//   till:   [[dx,dy,dz]]                       dirt to till with a hoe
//   plants: [[dx,dy,dz,'minecraft:item']]      saplings/seeds placed last
const bare = s => String(s).replace(/^minecraft:/, '')
const key = (x, y, z) => `${x},${y},${z}`
const NEIGHBOURS = [[1, 0, 0], [-1, 0, 0], [0, 1, 0], [0, -1, 0], [0, 0, 1], [0, 0, -1]]

// Items needed for each action (blocks are placed from the item of the same name).
export function itemForBlock (block) {
  const b = bare(block)
  const map = { water: 'water_bucket', lava: 'lava_bucket', farmland: 'dirt', wheat: 'wheat_seeds', carrots: 'carrot', potatoes: 'potato' }
  return 'minecraft:' + (map[b] || b)
}

export function materialsFor (layout) {
  const m = {}
  const add = (item, n = 1) => { m[item] = (m[item] || 0) + n }
  for (const [, , , b] of layout.blocks || []) add(itemForBlock(b))
  for (const [, , , f] of layout.fluids || []) add(`minecraft:${f}_bucket`)
  for (const [, , , p] of layout.plants || []) add(p.startsWith('minecraft:') ? p : 'minecraft:' + p)
  return m
}

// Orders block placements so that each one touches an already solid block (the support set starts
// with blocks that exist in the world, e.g. the One Block source block). Blocks that can never be
// supported are reported instead of silently skipped.
export function orderPlacements (blocks, isSolidAt) {
  const pending = new Map(blocks.map(b => [key(b.x, b.y, b.z), b]))
  const placed = new Set()
  const ordered = []
  const solid = (x, y, z) => placed.has(key(x, y, z)) || isSolidAt(x, y, z)
  let progress = true
  while (pending.size && progress) {
    progress = false
    // Lowest layers first; within a layer, anything touching support.
    const cands = [...pending.values()].sort((a, b) => a.y - b.y || a.x - b.x || a.z - b.z)
    for (const b of cands) {
      if (NEIGHBOURS.some(([dx, dy, dz]) => solid(b.x + dx, b.y + dy, b.z + dz))) {
        ordered.push(b); placed.add(key(b.x, b.y, b.z)); pending.delete(key(b.x, b.y, b.z)); progress = true
      }
    }
  }
  return { ordered, unsupported: [...pending.values()] }
}

// Builds the full plan in world coordinates.
export function makePlan (layout, origin, { isSolidAt = () => false, existing = () => null } = {}) {
  const abs = ([dx, dy, dz]) => ({ x: origin.x + dx, y: origin.y + dy, z: origin.z + dz })
  const blocks = (layout.blocks || []).map(b => ({ ...abs(b), block: b[3], item: itemForBlock(b[3]), kind: 'place' }))
    .filter(b => bare(existing(b.x, b.y, b.z) || '') !== bare(b.block)) // already there: nothing to do
  const { ordered, unsupported } = orderPlacements(blocks, isSolidAt)
  const actions = [
    ...ordered,
    ...(layout.till || []).map(t => ({ ...abs(t), kind: 'till', item: 'hoe' })),
    ...(layout.fluids || []).map(f => ({ ...abs(f), kind: 'pour', fluid: f[3], item: `minecraft:${f[3]}_bucket` })),
    ...(layout.plants || []).map(p => ({ ...abs(p), kind: 'plant', item: p[3].startsWith('minecraft:') ? p[3] : 'minecraft:' + p[3] }))
  ]
  // The bill of materials covers every block, including ones that cannot be placed yet.
  const materials = {}
  for (const a of [...actions, ...unsupported]) if (a.item !== 'hoe') materials[a.item] = (materials[a.item] || 0) + 1
  // Cells the builder must not stand in while pouring: fluid sources and their flow channels.
  const keepClear = [...(layout.fluids || []), ...(layout.keepClear || [])].map(c => abs(c))
  return { origin, actions, materials, unsupported, keepClear, total: actions.length }
}

// Compares required materials with what the builder carries plus what warehouses report.
export function shortages (materials, available) {
  const out = {}
  for (const [item, need] of Object.entries(materials)) {
    const have = available[item] || available[bare(item)] || 0
    if (have < need) out[item] = need - have
  }
  return out
}

// Splits a big plan (EarthBuilder regions) into construction regions of size x size columns.
export function splitRegions (actions, size = 16) {
  const regions = new Map()
  for (const a of actions) {
    const k = `${Math.floor(a.x / size)},${Math.floor(a.z / size)}`
    if (!regions.has(k)) regions.set(k, { key: k, actions: [], materials: {} })
    const r = regions.get(k)
    r.actions.push(a)
    if (a.item && a.item !== 'hoe') r.materials[a.item] = (r.materials[a.item] || 0) + 1
  }
  return [...regions.values()]
}
