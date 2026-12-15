// minecraft-data 26.4 lacks some tag combinations (campfire: oak_log + charcoal); the engine adds
// them from the official recipe groups. Uses the real minecraft-data 26.4 registry.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { addVariantsFor, installRecipeVariants } from '../src/harvest/recipeVariants.js'
const require = createRequire(import.meta.url)

test('campfire from oak logs and charcoal becomes craftable; invalid substitutions are not added', () => {
  const registry = require('prismarine-registry')('26.4')
  const id = n => registry.itemsByName[n].id
  const has = (v, a, b) => (v.inShape || []).flat().includes(a) && (v.inShape || []).flat().includes(b)
  assert.ok(!registry.recipes[id('campfire')].some(v => has(v, id('oak_log'), id('charcoal'))), 'gap already filled upstream')
  const added = addVariantsFor(registry, id('campfire'), new Map([[id('oak_log'), 3], [id('stick'), 3], [id('charcoal'), 1]]))
  assert.ok(added >= 1)
  assert.ok(registry.recipes[id('campfire')].some(v => has(v, id('oak_log'), id('charcoal'))))
  // Diamonds are not in any campfire ingredient group: nothing is made up.
  assert.equal(addVariantsFor(registry, id('campfire'), new Map([[id('diamond'), 64]])), 0)
  // recipesFor wrapper retries with the added variant.
  const Recipe = require('prismarine-recipe')(registry).Recipe
  const bot = { registry, inventory: { items: () => [{ type: id('oak_log'), count: 3 }, { type: id('stick'), count: 3 }, { type: id('charcoal'), count: 1 }] },
    recipesFor: (t) => Recipe.find(t).filter(r => r.delta.every(d => d.count >= 0 || bot.inventory.items().some(i => i.type === d.id && i.count >= -d.count))) }
  installRecipeVariants(bot)
  assert.ok(bot.recipesFor(id('campfire')).length >= 1)
})
