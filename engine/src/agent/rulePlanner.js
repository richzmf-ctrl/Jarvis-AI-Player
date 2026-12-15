// Deterministic survival planner. Used when no local model is loaded, when the model is busy for too
// long, or after repeated invalid model output. The UI labels decisions from it as "rules", never as
// J.A.R.V.I.S., so the user can always tell which system made a choice.
import { world } from '../mindcraftBridge.js'

const has = (inv, re) => Object.keys(inv).some(k => re.test(k) && inv[k] > 0)
const count = (inv, re) => Object.entries(inv).filter(([k]) => re.test(k)).reduce((s, [, n]) => s + n, 0)

export function ruleDecision ({ bot, profile, memory, perms = {} }) {
  const inv = world.getInventoryCounts(bot)
  const t = profile.traits
  const time = bot.time?.timeOfDay ?? 6000
  const night = time > 12800 && time < 23200
  const foods = Object.keys(bot.registry.foodsByName || {})
  const foodCount = foods.reduce((s, f) => s + (inv[f] || 0), 0)
  const shelter = memory.findPlace('shelter') || memory.findPlace('base')
  const pos = bot.entity.position
  const nearShelter = shelter && Math.hypot(shelter.x - pos.x, shelter.z - pos.z) < 12
  const blocks = count(inv, /^(cobblestone|cobbled_deepslate|dirt|stone|.*_planks)$/)

  const d = (name, args, thought) => ({ thought, say: '', action: { name, args }, source: 'rules' })

  if (bot.food < 14 && foodCount > 0) return d('eat', {}, 'I am hungry and have food.')
  if (perms.oneblock) {
    // Void world: everything comes from the regenerating block; no trees, ores or terrain to explore.
    if (!has(inv, /_pickaxe$/) && count(inv, /_(log|planks)$/) >= 3) return d('craftWoodenTools', {}, 'Enough wood from the One Block for tools.')
    if (has(inv, /^(beef|porkchop|chicken|mutton|rabbit|cod|salmon)$/) && foodCount < 4) return d('cookFood', {}, 'Cooking what the One Block gave me.')
    return d('mineOneBlock', { times: 8 }, 'Breaking the One Block for resources.')
  }
  if (bot.food < 10 && foodCount === 0) return d('getFood', {}, 'I need food.')
  if (night && !nearShelter) {
    if (blocks >= 30) return d('buildShelter', { size: 3 }, 'It is night; I should get inside.')
    if (shelter) return d('goToRememberedPlace', { name: shelter.name }, 'Heading back to my shelter for the night.')
    return d('collectBlocks', { type: 'dirt', num: 32 }, 'I need blocks for a shelter before it gets dangerous.')
  }
  if (!has(inv, /_(log|planks)$/) && !has(inv, /_pickaxe$/)) return d('gatherWood', { num: 6 }, 'Every run starts with wood.')
  if (!has(inv, /_pickaxe$/)) return d('craftWoodenTools', {}, 'Time to make basic tools.')
  if (!has(inv, /^(stone|iron|diamond|netherite)_pickaxe$/)) return d('upgradeToStoneTools', {}, 'Stone tools are much better.')
  if (foodCount < 4) {
    if (has(inv, /^(beef|porkchop|chicken|mutton|rabbit|cod|salmon)$/)) return d('cookFood', {}, 'Cooking the raw food I carry.')
    return d('getFood', {}, 'Stocking up on food.')
  }
  if (!shelter && t.buildingSkill >= 5 && blocks >= 30) return d('buildShelter', { size: 5 }, 'Building a base.')
  if (!has(inv, /^torch$/) && has(inv, /^coal$/)) return d('craftRecipe', { item: 'torch', num: 4 }, 'Torches for the caves.')
  if (t.exploration >= 7 || Math.random() < t.exploration / 20) return d('explore', { distance: 64 }, 'Let us see what is out there.')
  if (!has(inv, /^coal$/)) return d('mineOre', { ore: 'coal', num: 6 }, 'I need coal.')
  if (!has(inv, /^iron_ingot$/) && !has(inv, /^raw_iron$/)) return d('mineOre', { ore: 'iron', num: 6 }, 'Iron next.')
  if (has(inv, /^raw_iron$/)) return d('smeltItem', { item: 'raw_iron', num: Math.min(inv.raw_iron, 8) }, 'Smelting iron.')
  return d('explore', { distance: 48 }, 'Exploring for resources.')
}
