// Wardrobe Through Time: an AI player's outfit choice and TailorCraft planning.
//
// Garments are real server items (leather armour with ZMF custom_data, crafted from datapack
// recipes). The AI only wears what it owns, and only garments whose age the civilization has
// unlocked can be crafted. The choice is deterministic scoring, not free-form generation.
import { loadGarments } from '../content/index.js'

let catalog = null
export function garmentCatalog () { return (catalog ||= loadGarments()) }

// Score a garment for a context. Higher is better; -Infinity means do not wear.
export function scoreGarment (g, { occasion = 'daily', temperature = 'mild', era = null, profession = null, formality = null } = {}) {
  let s = 0
  if (g.occasions?.includes(occasion)) s += 4
  else if (occasion !== 'daily' && g.occasions?.includes('daily')) s += 1
  const want = { freezing: 4, cold: 3, mild: 1, warm: 0, hot: -1 }[temperature] ?? 1
  s -= Math.abs((g.warmth ?? 1) - want) * 1.5
  if (era && g.eras?.includes(era)) s += 3
  if (profession && g.profession === profession) s += 2
  if (formality != null) s -= Math.abs((g.formality ?? 0) - formality)
  return s
}

// owned: from garmentsFromItems(bot inventory + armour). Returns the best garment per vanilla slot.
export function chooseOutfit (owned, context = {}) {
  const cat = garmentCatalog()
  const byId = new Map(cat.garments.map(g => [g.id, g]))
  const bestBySlot = {}
  for (const o of Object.values(owned)) {
    const g = byId.get(o.id) || { ...o, vanillaSlot: { hat: 'head', head: 'head', coat: 'chest', torso: 'chest', chest: 'chest', dress: 'chest', legs: 'legs', feet: 'feet', shoes: 'feet' }[o.slot] || 'chest' }
    const s = scoreGarment(g, context)
    const slot = g.vanillaSlot
    if (!bestBySlot[slot] || s > bestBySlot[slot].score) bestBySlot[slot] = { id: g.id, name: g.name || g.id, score: Math.round(s * 10) / 10, slot }
  }
  return { context, outfit: bestBySlot }
}

// What can be tailored now: garments of unlocked eras whose ingredients the team holds.
export function tailorOptions ({ unlockedEras = [], stock = {}, limit = 30 } = {}) {
  const cat = garmentCatalog()
  const out = []
  for (const g of cat.garments) {
    if (!g.eras.some(e => unlockedEras.includes(e))) continue
    const need = {}
    for (const row of g.recipe.shape) for (const ch of row) if (ch !== ' ') { const it = g.recipe.key[ch].replace(/^minecraft:/, ''); need[it] = (need[it] || 0) + 1 }
    const missing = Object.entries(need).filter(([it, n]) => (stock[it] || 0) < n).map(([it, n]) => ({ item: it, need: n, have: stock[it] || 0 }))
    out.push({ id: g.id, name: g.name, collection: g.collectionName, slot: g.slot, craftable: missing.length === 0, missing })
  }
  out.sort((a, b) => Number(b.craftable) - Number(a.craftable))
  return out.slice(0, limit)
}

export function catalogSummary () {
  const cat = garmentCatalog()
  return {
    collections: cat.collections.map(c => ({ id: c.id, name: c.name, eras: c.eras, certainty: c.certainty, designs: c.garments.length, note: c.note })),
    designs: cat.collections.reduce((n, c) => n + c.garments.length, 0),
    garmentDefinitions: cat.garments.length,
    target: 500,
    note: `${cat.garments.length} garment definitions (colourways) are implemented as server-recognised items, below the 500 target.`
  }
}
