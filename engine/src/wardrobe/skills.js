// Wardrobe skills for AI players: sewing a designed garment, putting on an outfit, and handing a
// garment (or coins) to another player. Every step is an ordinary client action; the result is
// whatever the server reports.
import { createRequire } from 'node:module'
import { skills } from '../mindcraftBridge.js'
import { craftCells, zmfData, dyedColor, garmentsFromItems } from '../oneblock/items.js'
import { tailoring, mixDyes, hex } from './tailor.js'
const require = createRequire(import.meta.url)

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const log = (bot, m) => { try { skills.log(bot, m) } catch {} }
const SLOT_DEST = { head: 'head', chest: 'torso', legs: 'legs', feet: 'feet' }
const ARMOR_SLOT = { head: 5, chest: 6, legs: 7, feet: 8 }

async function waitFor (fn, ms) { const t = Date.now(); while (Date.now() - t < ms) { const v = fn(); if (v) return v; await sleep(100) } return null }

export function hasTool (bot, toolId) { return bot.inventory.slots.some(it => it && zmfData(it)?.tool === toolId) }

export async function nearTable (bot, maxDistance = 32) {
  const t = bot.findBlock({ matching: bot.registry.blocksByName.crafting_table.id, maxDistance })
  if (!t) return null
  if (bot.entity.position.distanceTo(t.position) > 4 && bot.pathfinder) {
    const { goals } = require('mineflayer-pathfinder')
    try { await bot.pathfinder.goto(new goals.GoalNear(t.position.x, t.position.y, t.position.z, 2)) } catch {}
  }
  return bot.blockAt(t.position)
}

// Crafts a vanilla item with mineflayer's recipe data; the server decides the result.
async function craftVanilla (bot, name, table) {
  const id = bot.registry.itemsByName[name].id
  const before = bot.inventory.count(id)
  const r = bot.recipesFor(id, null, 1, table)[0]
  if (!r) throw new Error(`no usable recipe for ${name} (materials or unlock missing)`)
  await bot.craft(r, 1, table)
  if (!(await waitFor(() => bot.inventory.count(id) > before, 4000))) throw new Error(`crafting ${name} produced nothing`)
}

// Sews a design: leather garment, dye crafts, sewing. `onStep` reports progress for the app.
// Returns { ok, rgb, steps } where every colour is the server's.
export async function sewDesign (bot, design, { onStep = () => {}, signal, paceMs } = {}) {
  const t = tailoring()
  const tier = t.tiers[design.tier]
  if (!hasTool(bot, tier.tool)) throw new Error(`${design.tierName} needs a ${t.tools[tier.tool].name} in the tailor's inventory`)
  const table = await nearTable(bot)
  if (!table) throw new Error('no crafting table within 32 blocks')
  const pause = paceMs ?? tier.secondsPerStep * 1000
  const base = design.baseItem.replace('minecraft:', '')
  const baseId = bot.registry.itemsByName[base].id
  const plainBase = it => it.type === baseId && !zmfData(it) && dyedColor(it) == null
  const steps = []
  const step = (s) => { steps.push(s); onStep(s) }

  if (!bot.inventory.slots.some(it => it && plainBase(it))) {
    await craftVanilla(bot, base, table)
    step({ kind: 'craft', item: base, ok: true })
    await sleep(pause)
  }
  let colour = null
  for (const dyes of design.dyeCrafts) {
    if (signal?.aborted) throw new Error('stopped')
    const want = mixDyes(colour, dyes)
    const prev = colour
    const cells = [{ x: 0, y: 0, label: base, pick: it => it.type === baseId && !zmfData(it) && dyedColor(it) === prev }]
    dyes.forEach((d, i) => { const id = bot.registry.itemsByName[d + '_dye'].id; cells.push({ x: (i + 1) % 3, y: Math.floor((i + 1) / 3), label: d + '_dye', pick: it => it.type === id }) })
    const made = await craftCells(bot, cells, table)
    if (made.dyedColor !== want) throw new Error(`dye bath gave ${hex(made.dyedColor ?? 0)}, expected ${hex(want)}`)
    colour = made.dyedColor
    step({ kind: 'dye', dyes, color: hex(colour), ok: true })
    await sleep(pause)
  }
  if (signal?.aborted) throw new Error('stopped')
  const stringId = bot.registry.itemsByName.string.id
  const made = await craftCells(bot, [
    { x: 0, y: 0, label: base, pick: it => it.type === baseId && !zmfData(it) && dyedColor(it) === colour },
    { x: 1, y: 0, label: 'string', pick: it => it.type === stringId }
  ], table)
  if (made.zmf?.garment !== 'custom' || made.dyedColor !== design.rgb) throw new Error(`sewing gave ${JSON.stringify(made.zmf)} ${hex(made.dyedColor ?? 0)}, expected custom ${design.color}`)
  step({ kind: 'sew', color: hex(made.dyedColor), ok: true })
  log(bot, `Sewed ${design.name} (${design.color}).`)
  return { ok: true, rgb: made.dyedColor, steps }
}

// Puts on the garments of an outfit that this player owns. keys: { head: inventoryKey, ... }.
// Returns { worn: [slot], missing: [slot] } from the server's armour slots after equipping.
export async function wearKeys (bot, keys) {
  const worn = []; const missing = []
  for (const [slot, key] of Object.entries(keys)) {
    if (!key) continue
    const wornNow = bot.inventory.slots[ARMOR_SLOT[slot]]
    if (wornNow && garmentKey(wornNow) === key) { worn.push(slot); continue }
    const it = bot.inventory.slots.find((i, idx) => i && idx >= 9 && garmentKey(i) === key)
    if (!it) { missing.push(slot); continue }
    try { await bot.equip(it, SLOT_DEST[slot]) } catch {}
    const ok = await waitFor(() => { const w = bot.inventory.slots[ARMOR_SLOT[slot]]; return w && garmentKey(w) === key }, 3000)
    ;(ok ? worn : missing).push(slot)
  }
  return { worn, missing }
}

export function garmentKey (item) {
  const g = garmentsFromItems([item])
  return Object.keys(g)[0] || null
}

// What a player entity is wearing, as the server sent it to this bot (entity equipment).
// For the bot itself the armour slots of its own inventory are used.
export function wornBy (bot, entity) {
  const slots = entity === bot.entity
    ? { head: bot.inventory.slots[5], chest: bot.inventory.slots[6], legs: bot.inventory.slots[7], feet: bot.inventory.slots[8] }
    : { head: entity.equipment?.[5], chest: entity.equipment?.[4], legs: entity.equipment?.[3], feet: entity.equipment?.[2] }
  const out = {}
  for (const [s, it] of Object.entries(slots)) {
    if (!it) continue
    out[s] = { item: it.name, key: garmentKey(it), color: dyedColor(it) != null ? hex(dyedColor(it)) : null, name: zmfData(it)?.garment ? (it.customName || it.displayName) : it.displayName }
  }
  return out
}

// Walks to a player and drops items for them, then waits for the SERVER to report that this
// player picked them up (collect event naming the receiver). Returns true only on that report.
// When the receiver is an AI player, pass its bot as `receiver` so it walks onto the dropped item.
export async function handTo (bot, receiverName, pickItem, count = 1, { timeoutMs = 20000, receiver = null } = {}) {
  const target = bot.players[receiverName]?.entity
  if (!target) throw new Error(`${receiverName} is not in view`)
  const { goals } = require('mineflayer-pathfinder')
  if (bot.entity.position.distanceTo(target.position) > 3 && bot.pathfinder) {
    try { await bot.pathfinder.goto(new goals.GoalFollow(target, 2)) } catch {}
  }
  const it = bot.inventory.items().find(pickItem)
  if (!it) throw new Error('item to hand over is not in the inventory')
  await bot.lookAt(target.position.offset(0, 1.2, 0), true)
  const collected = new Promise(resolve => {
    const t = setTimeout(() => { bot.removeListener('playerCollect', on); resolve(false) }, timeoutMs)
    function on (collector) { if (collector?.username === receiverName) { clearTimeout(t); bot.removeListener('playerCollect', on); resolve(true) } }
    bot.on('playerCollect', on)
  })
  const known = new Set(Object.keys(bot.entities))
  await bot.toss(it.type, it.metadata ?? null, Math.min(count, it.count)).catch(async () => { await bot.tossStack(it) })
  // The thrower could pick its own drop back up once the pickup delay (2 s) ends, so it steps
  // away from the item while the receiver walks onto it.
  const drop = await waitFor(() => Object.values(bot.entities).find(e => e.name === 'item' && !known.has(String(e.id)) && e.position.distanceTo(bot.entity.position) < 6), 3000)
  const away = drop && bot.pathfinder ? bot.pathfinder.goto(new goals.GoalInvert(new goals.GoalNear(drop.position.x, drop.position.y, drop.position.z, 3))).catch(() => {}) : Promise.resolve()
  if (drop && receiver?.pathfinder) {
    await sleep(500) // let it land
    const mine = receiver.entities[drop.id] || drop
    const p = mine.position
    try { await receiver.pathfinder.goto(new goals.GoalNear(p.x, p.y, p.z, 0.4)) } catch {}
  }
  await away
  return collected
}
