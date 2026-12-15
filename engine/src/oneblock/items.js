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

// Owned garments (inventory plus worn armour slots), keyed by garment id.
export function garmentsFromItems (items) {
  const out = {}
  for (const it of items) {
    const d = zmfData(it)
    if (!d?.garment) continue
    out[d.garment] = { id: d.garment, slot: d.slot, collection: d.collection, warmth: d.warmth, formality: d.formality, occasions: String(d.occasions || '').split(',').filter(Boolean), count: (out[d.garment]?.count || 0) + it.count, inventorySlot: it.slot }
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

// Crafts one ZMF recipe with explicit window clicks and waits for the SERVER to put the result in
// the output slot. Unlike mineflayer's generic craft(), it never predicts the result locally, and it
// never uses a coin or garment (an item with ZMF data) as an ingredient. Returns the crafted item as
// the server described it; throws if the server produces nothing (for example, the recipe is not
// unlocked in the current age).
export async function craftCustom (bot, { shape, key }, tableBlock = null, { timeoutMs = 3000 } = {}) {
  const size = tableBlock ? 3 : 2
  if (shape.length > size || shape.some(r => r.length > size)) throw new Error('crafting: this recipe needs a crafting table')
  let window = bot.inventory
  if (tableBlock) {
    bot.activateBlock(tableBlock)
    window = await new Promise((resolve, reject) => {
      const t = setTimeout(() => reject(new Error('crafting: table did not open')), 5000)
      bot.once('windowOpen', w => { clearTimeout(t); resolve(w) })
    })
  }
  const first = window.inventoryStart
  const plain = id => {
    for (let s = first; s < window.inventoryEnd; s++) {
      const it = window.slots[s]
      if (it && it.type === id && !zmfData(it)) return it
    }
    return null
  }
  try {
    for (let y = 0; y < shape.length; y++) {
      for (let x = 0; x < shape[y].length; x++) {
        const ch = shape[y][x]
        if (ch === ' ') continue
        const id = bot.registry.itemsByName[bare(key[ch])]?.id
        const src = plain(id)
        if (!src) throw new Error(`crafting: missing ingredient ${key[ch]}`)
        const from = src.slot
        await bot.clickWindow(from, 0, 0) // pick up the stack
        await bot.clickWindow(1 + x + size * y, 1, 0) // drop one into the grid
        if (window.selectedItem) await bot.clickWindow(from, 0, 0) // put the rest back
      }
    }
    const result = await until(() => window.slots[0], timeoutMs, 'the server to produce a result (is the recipe unlocked in this age?)').catch(async e => {
      // Nothing produced: take the ingredients back out of the grid.
      for (let s = 1; s <= size * size; s++) if (window.slots[s]) await bot.clickWindow(s, 0, 1)
      throw e
    })
    const made = { name: result.name, count: result.count, zmf: zmfData(result) }
    await bot.clickWindow(0, 0, 1) // shift-click the result into the inventory
    await sleep(150)
    return made
  } finally {
    if (tableBlock) bot.closeWindow(window)
  }
}
