// Reading and crafting ZMF server items (garments, coins) from a mineflayer bot.
// Garments and coins are ordinary vanilla items carrying a `custom_data` component written by
// the ZMF datapack recipes; the AI reads it from the item exactly as the server sent it.
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const nbt = require('prismarine-nbt')

const bare = id => String(id).replace(/^minecraft:/, '')

// Returns the `zmf` compound of an item's custom_data, simplified to plain JS, or null.
export function zmfData (item) {
  if (!item?.nbt) return null
  try {
    const plain = nbt.simplify(item.nbt)
    return plain?.zmf ?? null
  } catch { return null }
}

export const isGarment = item => !!zmfData(item)?.garment
export const isCoin = item => !!zmfData(item)?.coin

// Server-observed wallet: coins carried in the inventory, as integer minor units per currency.
export function walletFromInventory (items) {
  const wallet = {}
  for (const it of items) {
    const d = zmfData(it)
    if (!d?.coin) continue
    const w = wallet[d.currency] ||= { minor: 0, coins: {} }
    w.minor += d.value * it.count
    w.coins[d.unit] = (w.coins[d.unit] || 0) + it.count
  }
  return wallet
}

const dyedColorOf = item => item?.components?.find?.(c => c.type === 'dyed_color')?.data ?? null
export const garmentKeyOf = (d, rgb) => d.garment === 'custom' ? `custom:${d.slot}:${(rgb ?? 0).toString(16).padStart(6, '0')}` : d.garment
// Owned garments (inventory plus worn armour slots), keyed by garment id.
export function garmentsFromItems (items) {
  const out = {}
  for (const it of items) {
    const d = zmfData(it)
    if (!d?.garment) continue
    // Custom (tailored) garments share one marker; the slot and server-applied colour identify them.
    const id = d.garment === 'custom' ? garmentKeyOf(d, dyedColorOf(it)) : d.garment
    out[id] = { id, custom: d.garment === 'custom', rgb: dyedColorOf(it), slot: d.slot, collection: d.collection || (d.garment === 'custom' ? 'tailored' : undefined), warmth: d.warmth ?? 1, formality: d.formality ?? 1, occasions: String(d.occasions || 'daily').split(',').filter(Boolean), count: (out[id]?.count || 0) + it.count, inventorySlot: it.slot }
  }
  return out
}

// Builds a mineflayer/prismarine-recipe Recipe for a ZMF datapack recipe so the bot can craft it
// with ordinary window clicks. The server decides whether the craft succeeds (recipe unlocked,
// ingredients present); the bot never assumes the result.
export function toMineflayerRecipe (registry, { shape, key, result, count = 1 }) {
  const Recipe = require('prismarine-recipe')(registry).Recipe
  const id = name => {
    const it = registry.itemsByName[bare(name)]
    if (!it) throw new Error(`unknown item ${name}`)
    return it.id
  }
  const inShape = shape.map(row => [...row].map(ch => (ch === ' ' ? null : id(key[ch]))))
  return new Recipe({ inShape, result: { id: id(result), count } })
}

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function until (fn, ms, what) {
  const t = Date.now()
  while (Date.now() - t < ms) { const v = fn(); if (v) return v; await sleep(50) }
  throw new Error(`crafting: timed out waiting for ${what}`)
}

// The colour the server put on a dyed item (dyed_color component), or null.
export const dyedColor = item => item?.components?.find?.(c => c.type === 'dyed_color')?.data ?? null

async function openGrid (bot, tableBlock) {
  if (!tableBlock) return bot.inventory
  if (bot.currentWindow) bot.closeWindow(bot.currentWindow)
  bot.setControlState('sneak', false) // sneaking would place the held item instead of opening the table
  for (let attempt = 1; ; attempt++) {
    const opened = new Promise(resolve => {
      const t = setTimeout(() => { bot.removeListener('windowOpen', on); resolve(null) }, 4000)
      function on (w) { clearTimeout(t); resolve(w) }
      bot.once('windowOpen', on)
    })
    await bot.lookAt(tableBlock.position.offset(0.5, 0.5, 0.5), true).catch(() => {})
    bot.activateBlock(tableBlock).catch(() => {})
    const w = await opened
    if (w) return w
    if (attempt >= 3) throw new Error('crafting: table did not open')
  }
}

// Puts one item into each listed grid cell, waits for the SERVER to fill the output slot and takes
// the result. cells: [{ x, y, pick(item) → bool, label }]. Never predicts the result locally.
// Returns the crafted item as the server described it; throws if the server produces nothing.
export async function craftCells (bot, cells, tableBlock = null, { timeoutMs = 3000 } = {}) {
  const size = tableBlock ? 3 : 2
  if (cells.some(c => c.x >= size || c.y >= size)) throw new Error('crafting: this recipe needs a crafting table')
  const window = await openGrid(bot, tableBlock)
  try {
    for (const c of cells) {
      // Slot counts update as items move into the grid, so each pick sees what is left.
      let src = null
      for (let s = window.inventoryStart; s < window.inventoryEnd && !src; s++) {
        const it = window.slots[s]
        if (it && it.count > 0 && c.pick(it)) src = it
      }
      if (!src) throw new Error(`crafting: missing ingredient ${c.label}`)
      await bot.clickWindow(src.slot, 0, 0) // pick up the stack
      await bot.clickWindow(1 + c.x + size * c.y, 1, 0) // drop one into the grid
      if (window.selectedItem) await bot.clickWindow(src.slot, 0, 0) // put the rest back
    }
    const result = await until(() => window.slots[0], timeoutMs, 'the server to produce a result (is the recipe unlocked in this age?)').catch(async e => {
      for (let s = 1; s <= size * size; s++) if (window.slots[s]) await bot.clickWindow(s, 0, 1)
      throw e
    })
    const made = { name: result.name, count: result.count, zmf: zmfData(result), dyedColor: dyedColor(result) }
    await bot.clickWindow(0, 0, 1) // shift-click the result into the inventory
    await sleep(150)
    return made
  } finally {
    if (tableBlock) bot.closeWindow(window)
  }
}

// Crafts one ZMF shaped recipe. Never uses a coin or garment (an item with ZMF data) as an
// ingredient. The server decides whether it succeeds (for example, the recipe is locked in this age).
export async function craftCustom (bot, { shape, key }, tableBlock = null, opts = {}) {
  const cells = []
  for (let y = 0; y < shape.length; y++) {
    for (let x = 0; x < shape[y].length; x++) {
      const ch = shape[y][x]
      if (ch === ' ') continue
      const id = bot.registry.itemsByName[bare(key[ch])]?.id
      cells.push({ x, y, label: key[ch], pick: it => it.type === id && !zmfData(it) })
    }
  }
  return craftCells(bot, cells, tableBlock, opts)
}
