// ZMF skill registry: the only way an AI player can act.
//
// MindCraft lets the model write JavaScript (!newAction) and runs it in a SES sandbox. ZMF disables
// that path entirely: the model chooses one of the registered actions below and supplies arguments.
// Every argument is validated against the action's schema and, for item/block/entity names, against
// the live Minecraft registry of the connected server's version before anything runs.
//
// Most actions are thin wrappers over MindCraft's skills.js (vendored unmodified, MIT). Actions
// marked `source: 'zmf'` are ZMF compositions built from those skills.
import { skills, world } from '../mindcraftBridge.js'
import { mineOneBlock, buildFarm, dressFor, tailorGarment, mintCoins, claimJob, finishJob, castVote, answerHousehold, farmDesignIds } from '../oneblock/skills.js'
import { loadCurrencies } from '../content/index.js'
import { buildShelter, gatherWood, craftWoodenTools, upgradeToStoneTools, getFood, cookFood, explore, mineOre, organizeStorage, buildWall, buildFromPlan } from './composite.js'

const NAME_RE = /^[a-z0-9_]{1,48}$/
const PLAYER_RE = /^[A-Za-z0-9_]{1,16}$/

export const param = {
  item: (name, desc, opt = {}) => ({ name, type: 'item', desc, ...opt }),
  block: (name, desc, opt = {}) => ({ name, type: 'block', desc, ...opt }),
  entity: (name, desc, opt = {}) => ({ name, type: 'entity', desc, ...opt }),
  player: (name, desc, opt = {}) => ({ name, type: 'player', desc, ...opt }),
  int: (name, desc, min, max, opt = {}) => ({ name, type: 'int', desc, min, max, ...opt }),
  num: (name, desc, min, max, opt = {}) => ({ name, type: 'number', desc, min, max, ...opt }),
  text: (name, desc, maxLen = 120, opt = {}) => ({ name, type: 'text', desc, maxLen, ...opt }),
  enumOf: (name, desc, values, opt = {}) => ({ name, type: 'enum', desc, values, ...opt })
}
const p = param

// requires: 'pvp' → server permission.pvpAllowed and the season's PvP rules must allow it.
export const ACTIONS = [
  // Movement and navigation
  { name: 'goToPlayer', cat: 'movement', desc: 'Walk to a player you can see or have heard about.', params: [p.player('player', 'player name'), p.int('closeness', 'stop this many blocks away', 1, 16, { default: 3 })], run: (c, a) => skills.goToPlayer(c.bot, a.player, a.closeness) },
  { name: 'followPlayer', cat: 'movement', desc: 'Follow a player for a while.', params: [p.player('player', 'player name'), p.int('distance', 'follow distance', 2, 16, { default: 4 }), p.int('seconds', 'how long', 5, 300, { default: 60 })], run: (c, a) => skills.followPlayer(c.bot, a.player, a.distance, a.seconds) },
  { name: 'goToCoordinates', cat: 'movement', desc: 'Walk to x y z.', params: [p.int('x', 'x', -30000000, 30000000), p.int('y', 'y', -64, 320), p.int('z', 'z', -30000000, 30000000), p.int('closeness', 'stop distance', 0, 16, { default: 2 })], run: (c, a) => skills.goToPosition(c.bot, a.x, a.y, a.z, a.closeness) },
  { name: 'searchForBlock', cat: 'movement', desc: 'Find and walk to the nearest block of a type.', params: [p.block('type', 'block name'), p.int('range', 'search range', 8, 128, { default: 64 })], run: (c, a) => skills.goToNearestBlock(c.bot, a.type, 2, a.range) },
  { name: 'searchForEntity', cat: 'movement', desc: 'Find and walk to the nearest entity of a type.', params: [p.entity('type', 'entity name'), p.int('range', 'search range', 8, 128, { default: 64 })], run: (c, a) => skills.goToNearestEntity(c.bot, a.type, 2, a.range) },
  { name: 'moveAway', cat: 'movement', desc: 'Move away from here.', params: [p.int('blocks', 'distance', 2, 128, { default: 16 })], run: (c, a) => skills.moveAway(c.bot, a.blocks) },
  { name: 'rememberHere', cat: 'memory', desc: 'Remember this location by a name (only you will know it).', params: [p.text('name', 'place name', 32)], run: (c, a) => c.rememberPlace(a.name) },
  { name: 'goToRememberedPlace', cat: 'movement', desc: 'Walk to a place you remember.', params: [p.text('name', 'place name', 32)], run: (c, a) => c.goToRememberedPlace(a.name) },
  { name: 'explore', cat: 'exploration', desc: 'Explore new terrain in a direction you have not visited.', params: [p.int('distance', 'how far', 16, 256, { default: 64 })], source: 'zmf', run: (c, a, s) => explore(c, a.distance, s) },
  { name: 'goToSurface', cat: 'movement', desc: 'Get back to the surface.', params: [], run: (c) => skills.goToSurface(c.bot) },
  { name: 'stay', cat: 'movement', desc: 'Stay in place.', params: [p.int('seconds', 'how long', 1, 120, { default: 20 })], run: (c, a) => skills.stay(c.bot, a.seconds) },
  { name: 'goToBed', cat: 'survival', desc: 'Sleep in the nearest bed.', params: [], run: (c) => skills.goToBed(c.bot) },

  // Gathering and crafting
  { name: 'collectBlocks', cat: 'gathering', desc: 'Mine and collect blocks of a type.', params: [p.block('type', 'block name'), p.int('num', 'how many', 1, 64, { default: 4 })], run: (c, a) => skills.collectBlock(c.bot, a.type, a.num) },
  { name: 'gatherWood', cat: 'gathering', desc: 'Chop the nearest trees for logs.', params: [p.int('num', 'logs', 1, 32, { default: 6 })], source: 'zmf', run: (c, a) => gatherWood(c, a.num) },
  { name: 'mineOre', cat: 'mining', desc: 'Find and mine an ore you can reach, placing torches.', params: [p.enumOf('ore', 'ore', ['coal', 'iron', 'copper', 'gold', 'redstone', 'lapis', 'diamond', 'emerald']), p.int('num', 'how many', 1, 16, { default: 4 })], source: 'zmf', run: (c, a) => mineOre(c, a.ore, a.num) },
  { name: 'digDown', cat: 'mining', desc: 'Dig straight down carefully.', params: [p.int('distance', 'blocks', 1, 40, { default: 8 })], run: (c, a) => skills.digDown(c.bot, a.distance) },
  { name: 'craftRecipe', cat: 'crafting', desc: 'Craft an item (uses a nearby crafting table if needed).', params: [p.item('item', 'item to craft'), p.int('num', 'times', 1, 16, { default: 1 })], run: (c, a) => skills.craftRecipe(c.bot, a.item, a.num) },
  { name: 'craftWoodenTools', cat: 'crafting', desc: 'Make planks, sticks, a crafting table, a wooden pickaxe and axe.', params: [], source: 'zmf', run: (c) => craftWoodenTools(c) },
  { name: 'upgradeToStoneTools', cat: 'crafting', desc: 'Mine cobblestone and craft stone tools.', params: [], source: 'zmf', run: (c) => upgradeToStoneTools(c) },
  { name: 'smeltItem', cat: 'crafting', desc: 'Smelt an item in a furnace.', params: [p.item('item', 'item to smelt'), p.int('num', 'how many', 1, 32, { default: 1 })], run: (c, a) => skills.smeltItem(c.bot, a.item, a.num) },
  { name: 'clearFurnace', cat: 'crafting', desc: 'Take everything out of the nearest furnace.', params: [], run: (c) => skills.clearNearestFurnace(c.bot) },

  // Food and health
  { name: 'getFood', cat: 'survival', desc: 'Hunt animals or harvest food nearby.', params: [], source: 'zmf', run: (c, a, s) => getFood(c, s) },
  { name: 'cookFood', cat: 'survival', desc: 'Cook raw meat you are carrying.', params: [], source: 'zmf', run: (c) => cookFood(c) },
  { name: 'eat', cat: 'survival', desc: 'Eat a food item.', params: [p.item('item', 'food item', { optional: true })], run: (c, a) => skills.consume(c.bot, a.item || '') },
  { name: 'tillAndSow', cat: 'farming', desc: 'Till the ground at x y z and plant seeds.', params: [p.int('x', 'x', -30000000, 30000000), p.int('y', 'y', -64, 320), p.int('z', 'z', -30000000, 30000000), p.item('seed', 'seed item', { optional: true })], run: (c, a) => skills.tillAndSow(c.bot, a.x, a.y, a.z, a.seed || null) },

  // Building
  { name: 'buildShelter', cat: 'building', desc: 'Build a small closed shelter here with blocks you carry.', params: [p.int('size', 'inner width', 3, 7, { default: 3 })], source: 'zmf', run: (c, a, s) => buildShelter(c, a.size, s) },
  { name: 'buildWall', cat: 'building', desc: 'Build a straight wall from your position.', params: [p.enumOf('direction', 'direction', ['north', 'south', 'east', 'west']), p.int('length', 'length', 2, 24, { default: 8 }), p.int('height', 'height', 1, 4, { default: 2 })], source: 'zmf', run: (c, a, s) => buildWall(c, a.direction, a.length, a.height, s) },
  { name: 'buildFromPlan', cat: 'building', desc: 'Build one of the user-provided building plans.', params: [p.text('plan', 'plan name', 48)], source: 'zmf', run: (c, a, s) => buildFromPlan(c, a.plan, s) },
  { name: 'placeHere', cat: 'building', desc: 'Place a block where you stand.', params: [p.block('type', 'block name')], run: (c, a) => { const pos = c.bot.entity.position; return skills.placeBlock(c.bot, a.type, Math.floor(pos.x), Math.floor(pos.y), Math.floor(pos.z)) } },
  { name: 'organizeStorage', cat: 'building', desc: 'Put spare items into the nearest chest.', params: [], source: 'zmf', run: (c) => organizeStorage(c) },

  // Inventory
  { name: 'equip', cat: 'inventory', desc: 'Equip an item.', params: [p.item('item', 'item')], run: (c, a) => skills.equip(c.bot, a.item) },
  { name: 'discard', cat: 'inventory', desc: 'Drop items.', params: [p.item('item', 'item'), p.int('num', 'how many (-1 all)', -1, 64, { default: -1 })], run: (c, a) => skills.discard(c.bot, a.item, a.num) },
  { name: 'givePlayer', cat: 'social', desc: 'Give items to a nearby player.', params: [p.player('player', 'player'), p.item('item', 'item'), p.int('num', 'how many', 1, 64, { default: 1 })], run: (c, a) => c.giveTracked(a.player, a.item, a.num) },
  { name: 'putInChest', cat: 'inventory', desc: 'Put items in the nearest chest.', params: [p.item('item', 'item'), p.int('num', 'how many (-1 all)', -1, 64, { default: -1 })], run: (c, a) => skills.putInChest(c.bot, a.item, a.num) },
  { name: 'takeFromChest', cat: 'inventory', desc: 'Take items from the nearest chest.', params: [p.item('item', 'item'), p.int('num', 'how many (-1 all)', -1, 64, { default: -1 })], run: (c, a) => skills.takeFromChest(c.bot, a.item, a.num) },

  // Combat
  { name: 'attackMob', cat: 'combat', desc: 'Attack the nearest mob of a type.', params: [p.entity('type', 'mob name')], run: (c, a) => skills.attackNearest(c.bot, a.type, true) },
  { name: 'defendSelf', cat: 'combat', desc: 'Fight hostile mobs around you.', params: [], run: (c) => skills.defendSelf(c.bot, 9) },
  { name: 'avoidEnemies', cat: 'combat', desc: 'Run from danger.', params: [p.int('distance', 'distance', 8, 64, { default: 16 })], run: (c, a) => skills.avoidEnemies(c.bot, a.distance, 30) },
  { name: 'attackPlayer', cat: 'combat', desc: 'Fight a player (only where the server allows PvP).', params: [p.player('player', 'player')], requires: 'pvp', run: (c, a) => c.attackPlayer(a.player) },

  // Social (no movement; recorded in PlayerDNA, said in chat)
  { name: 'proposeAlliance', cat: 'social', desc: 'Ask a player to form an alliance.', params: [p.player('player', 'player'), p.text('terms', 'terms', 100)], run: (c, a) => c.social('proposeAlliance', a) },
  { name: 'acceptAlliance', cat: 'social', desc: 'Accept an alliance a player offered.', params: [p.player('player', 'player')], run: (c, a) => c.social('acceptAlliance', a) },
  { name: 'breakAlliance', cat: 'social', desc: 'End an alliance.', params: [p.player('player', 'player'), p.text('reason', 'reason', 100)], run: (c, a) => c.social('breakAlliance', a) },
  { name: 'declareWar', cat: 'social', desc: 'Declare war on a player.', params: [p.player('player', 'player'), p.text('reason', 'reason', 100)], run: (c, a) => c.social('declareWar', a) },
  { name: 'offerTrade', cat: 'social', desc: 'Offer a trade.', params: [p.player('player', 'player'), p.item('give', 'item you give'), p.int('giveCount', 'count', 1, 64), p.item('want', 'item you want'), p.int('wantCount', 'count', 1, 64)], run: (c, a) => c.social('offerTrade', a) },
  { name: 'makePromise', cat: 'social', desc: 'Promise something to a player.', params: [p.player('player', 'player'), p.text('promise', 'what you promise', 100)], run: (c, a) => c.social('makePromise', a) },
  { name: 'callMeeting', cat: 'social', desc: 'Ask players to meet at a place you know.', params: [p.text('place', 'place name or x y z', 40), p.text('topic', 'topic', 80)], run: (c, a) => c.social('callMeeting', a) },
  // One Block Earth (requires: 'oneblock' → only offered in One Block Earth seasons)
  { name: 'mineOneBlock', cat: 'oneblock', desc: 'Break the regenerating One Block several times (opens chests it turns into).', params: [p.int('times', 'how many breaks', 1, 32, { default: 6 })], requires: 'oneblock', source: 'zmf', run: (c, a, s) => mineOneBlock(c, a.times, s) },
  { name: 'buildFarm', cat: 'oneblock', desc: 'Build a farm design at x y z from your inventory, then check that it produces.', params: [p.enumOf('design', 'farm design', farmDesignIds()), p.int('x', 'x', -30000000, 30000000), p.int('y', 'y', -64, 320), p.int('z', 'z', -30000000, 30000000)], requires: 'oneblock', source: 'zmf', run: (c, a, s) => buildFarm(c, a.design, a.x, a.y, a.z, s) },
  { name: 'dressFor', cat: 'wardrobe', desc: 'Change into the best clothes you own for an occasion.', params: [p.enumOf('occasion', 'occasion', ['daily', 'work', 'formal', 'outdoor', 'ceremony', 'sleep']), p.enumOf('temperature', 'weather', ['hot', 'warm', 'mild', 'cold', 'freezing'], { default: 'mild' })], requires: 'oneblock', source: 'zmf', run: (c, a) => dressFor(c, a.occasion, a.temperature) },
  { name: 'tailorGarment', cat: 'wardrobe', desc: 'Tailor a garment from the wardrobe catalog at a crafting table (needs its age unlocked).', params: [p.text('garment', 'garment id, e.g. regency.tailcoat.blue', 60)], requires: 'oneblock', source: 'zmf', run: (c, a) => tailorGarment(c, a.garment) },
  { name: 'mintCoins', cat: 'economy', desc: 'Mint coins from metal nuggets and the currency stamp at a crafting table.', params: [p.enumOf('currency', 'currency', loadCurrencies().currencies.filter(x => x.stamp).map(x => x.id)), p.text('unit', 'coin unit id', 24), p.int('times', 'how many', 1, 16, { default: 1 })], requires: 'oneblock', source: 'zmf', run: (c, a) => mintCoins(c, a.currency, a.unit, a.times) },
  { name: 'claimJob', cat: 'cooperation', desc: 'Take a job from the job board.', params: [p.text('job', 'job id', 16)], requires: 'oneblock', source: 'zmf', run: (c, a) => claimJob(c, a.job) },
  { name: 'finishJob', cat: 'cooperation', desc: 'Report a claimed job as done (checked against your inventory or the world).', params: [p.text('job', 'job id', 16)], requires: 'oneblock', source: 'zmf', run: (c, a) => finishJob(c, a.job) },
  { name: 'castVote', cat: 'cooperation', desc: 'Vote in the open election.', params: [p.player('candidate', 'candidate'), p.text('reason', 'why', 100)], requires: 'oneblock', source: 'zmf', run: (c, a) => castVote(c, a.candidate, a.reason) },
  { name: 'answerHousehold', cat: 'family', desc: 'Accept or decline a proposal to live together as a household.', params: [p.text('proposal', 'proposal id', 16), p.enumOf('answer', 'answer', ['accept', 'decline'])], requires: 'oneblock', source: 'zmf', run: (c, a) => answerHousehold(c, a.proposal, a.answer === 'accept') },
  { name: 'setGoal', cat: 'planning', desc: 'Set your long-term goal.', params: [p.text('goal', 'goal', 120)], run: (c, a) => c.setGoal(a.goal) },
  { name: 'idle', cat: 'planning', desc: 'Do nothing for now.', params: [], run: async () => true }
]

export const ACTIONS_BY_NAME = Object.fromEntries(ACTIONS.map(a => [a.name, a]))

// Names MindCraft uses that ZMF intentionally does not register.
export const DISABLED_MINDCRAFT_COMMANDS = {
  newAction: 'AI-generated JavaScript execution is disabled in ZMF MindCraft.',
  setMode: 'Reflex settings are controlled by the user, not the model.',
  'cheat-mode': 'No operator commands (/tp, /give, /setblock) are ever used.'
}

export class ValidationError extends Error {}

function nameExists (registry, kind, value) {
  if (!registry) return true // offline validation (no live registry): syntax only
  if (kind === 'item') return !!registry.itemsByName[value]
  if (kind === 'block') return !!registry.blocksByName[value]
  if (kind === 'entity') return !!registry.entitiesByName[value]
  return true
}

// Validate and normalise a model-proposed action. Throws ValidationError with a model-readable message.
export function validateAction (proposal, { registry, permissions = {} } = {}) {
  if (!proposal || typeof proposal !== 'object') throw new ValidationError('action must be an object')
  const def = ACTIONS_BY_NAME[proposal.name]
  if (!def) {
    if (DISABLED_MINDCRAFT_COMMANDS[proposal.name]) throw new ValidationError(DISABLED_MINDCRAFT_COMMANDS[proposal.name])
    throw new ValidationError(`unknown action "${proposal.name}"`)
  }
  if (def.requires === 'pvp' && !permissions.pvp) throw new ValidationError(`${def.name} is not allowed: PvP is off for this server/season`)
  if (def.requires && def.requires !== 'pvp' && !permissions[def.requires]) throw new ValidationError(`${def.name} is only available in a ${def.requires} season`)
  const input = proposal.args && typeof proposal.args === 'object' ? proposal.args : {}
  const out = {}
  for (const prm of def.params) {
    let v = input[prm.name]
    if (v === undefined || v === null || v === '') {
      if (prm.default !== undefined) { out[prm.name] = prm.default; continue }
      if (prm.optional) continue
      throw new ValidationError(`${def.name}: missing ${prm.name}`)
    }
    switch (prm.type) {
      case 'int':
      case 'number': {
        v = Number(v)
        if (!Number.isFinite(v)) throw new ValidationError(`${def.name}: ${prm.name} must be a number`)
        if (prm.type === 'int') v = Math.round(v)
        v = Math.max(prm.min, Math.min(prm.max, v))
        break
      }
      case 'item': case 'block': case 'entity': {
        v = String(v).toLowerCase().replace(/^minecraft:/, '').replace(/\s+/g, '_')
        if (!NAME_RE.test(v)) throw new ValidationError(`${def.name}: bad ${prm.type} name`)
        if (!nameExists(registry, prm.type, v)) throw new ValidationError(`${def.name}: "${v}" is not a ${prm.type} in this Minecraft version`)
        break
      }
      case 'player':
        v = String(v)
        if (!PLAYER_RE.test(v)) throw new ValidationError(`${def.name}: bad player name`)
        break
      case 'enum':
        v = String(v)
        if (!prm.values.includes(v)) throw new ValidationError(`${def.name}: ${prm.name} must be one of ${prm.values.join(', ')}`)
        break
      case 'text':
        v = String(v).replace(/[\r\n§]/g, ' ').slice(0, prm.maxLen)
        break
      default:
        throw new ValidationError('bad schema')
    }
    out[prm.name] = v
  }
  return { def, args: out }
}

export function describeActionsForPrompt (filter = () => true) {
  return ACTIONS.filter(filter).map(a => {
    const args = a.params.map(x => `${x.name}:${x.type === 'enum' ? x.values.join('|') : x.type}${x.default !== undefined ? '=' + x.default : ''}${x.optional ? '?' : ''}`).join(', ')
    return `- ${a.name}(${args}): ${a.desc}`
  }).join('\n')
}

export { world }
