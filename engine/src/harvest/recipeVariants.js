// Fills gaps in minecraft-data's crafting recipe variants.
//
// minecraft-data lists tag-based recipes as concrete item variants, but for recipes with more than
// one tag slot it does not list every combination: 26.4's campfire, for example, exists with
// oak_log + coal but not oak_log + charcoal, so mineflayer's recipesFor() reports "no recipe" to a
// player who holds oak logs, sticks and charcoal, although the server accepts that craft.
//
// When recipesFor() finds nothing, this takes each known shape for the item, maps its cells to the
// ingredient groups of the official 26.4 recipe (content/harvest/data-26.4.json, generated from the
// official server's data), and substitutes items the player actually holds within the same group.
// Only substitutions the official recipe allows are made; the server still decides every craft.
import { readJSON } from '../content/index.js'

let official = null
function officialFor (name) {
  if (!official) {
    official = new Map()
    try {
      for (const r of readJSON('harvest/data-26.4.json').recipes) {
        if (r.station !== 'crafting') continue
        if (!official.has(r.out)) official.set(r.out, [])
        official.get(r.out).push(r)
      }
    } catch { /* no fact table: nothing to add */ }
  }
  return official.get(name) || []
}

const cellsOf = (raw) => raw.inShape ? raw.inShape.flat().filter(x => x != null) : (raw.ingredients || [])
const idOf = (x) => (x && typeof x === 'object' ? x.id : x)

// Assigns each cell's item to a group of the official recipe; returns group index per cell or null.
function assignGroups (cellIds, recipe, registry) {
  const left = recipe.in.map(g => g.n)
  const out = []
  for (const id of cellIds) {
    const name = registry.items[id]?.name
    const gi = recipe.in.findIndex((g, i) => left[i] > 0 && g.any.includes(name))
    if (gi < 0) return null
    left[gi]--; out.push(gi)
  }
  return left.every(n => n === 0) ? out : null
}

// Adds recipe variants for itemType that use what `have` (Map itemId -> count) contains.
// Returns how many variants were added.
export function addVariantsFor (registry, itemType, have) {
  const name = registry.items[itemType]?.name
  const variants = registry.recipes[itemType]
  if (!name || !variants?.length) return 0
  const recipes = officialFor(name)
  if (!recipes.length) return 0
  const seen = new Set(variants.map(v => JSON.stringify(v.inShape || v.ingredients)))
  let added = 0
  for (const v of variants.slice()) {
    const cells = cellsOf(v).map(idOf)
    for (const r of recipes) {
      if ((r.count || 1) !== (v.result?.count || 1)) continue
      const groups = assignGroups(cells, r, registry)
      if (!groups) continue
      // For each group pick the member the player holds most of (enough for the whole group).
      const pick = r.in.map((g, gi) => {
        const need = groups.filter(x => x === gi).length
        const opts = g.any.map(n => registry.itemsByName[n]?.id).filter(id => id != null)
        return opts.filter(id => (have.get(id) || 0) >= need).sort((a, b) => (have.get(b) || 0) - (have.get(a) || 0))[0]
      })
      if (pick.some(p => p == null)) continue
      let k = 0
      const sub = () => pick[groups[k++]]
      const raw = v.inShape
        ? { inShape: v.inShape.map(row => row.map(c => (c == null ? c : sub()))), result: v.result }
        : { ingredients: v.ingredients.map(() => sub()), result: v.result }
      const key = JSON.stringify(raw.inShape || raw.ingredients)
      if (seen.has(key)) continue
      seen.add(key); variants.push(raw); added++
    }
  }
  return added
}

// Wraps bot.recipesFor so that a missing variant is added from the player's inventory and retried.
// mineflayer injects recipesFor() after createBot() returns, so installing early waits for login.
export function installRecipeVariants (bot) {
  if (bot._zmfRecipeVariants) return
  if (typeof bot.recipesFor !== 'function') {
    if (!bot._zmfRecipeVariantsPending && typeof bot.once === 'function') { bot._zmfRecipeVariantsPending = true; bot.once('login', () => installRecipeVariants(bot)) }
    return
  }
  bot._zmfRecipeVariants = true
  const original = bot.recipesFor.bind(bot)
  bot.recipesFor = function (itemType, metadata, minResultCount, craftingTable) {
    const found = original(itemType, metadata, minResultCount, craftingTable)
    if (found.length || !bot.inventory) return found
    const have = new Map()
    for (const it of bot.inventory.items()) have.set(it.type, (have.get(it.type) || 0) + it.count)
    if (!addVariantsFor(bot.registry, itemType, have)) return found
    return original(itemType, metadata, minResultCount, craftingTable)
  }
}
