#!/usr/bin/env node
// Builds content/harvest/data-<version>.json, the fact table InfiniteHarvest reasons over, from the
// data generator output of the official Minecraft server jar:
//   java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --server --reports --output gen
//   node engine/scripts/build-harvest-data.mjs --reports gen [--version 26.4]
// Only facts are extracted (which recipe turns which items into which item, which block or mob drops
// which items, under which tool condition). No game code, textures or other Mojang assets are copied.
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const arg = (n, d) => { const i = process.argv.indexOf(n); return i > 0 ? process.argv[i + 1] : d }
const gen = arg('--reports')
const version = arg('--version', '26.4')
if (!gen) { console.error('usage: build-harvest-data.mjs --reports <data generator output> [--version 26.4]'); process.exit(2) }
const root = path.join(gen, 'data', 'minecraft')
const bare = s => String(s).replace(/^minecraft:/, '')

function walk (dir) {
  const out = []
  for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name)
    if (e.isDirectory()) out.push(...walk(p)); else if (e.name.endsWith('.json')) out.push(p)
  }
  return out
}

// Item tags, fully expanded.
const rawTags = {}
const tagDir = path.join(root, 'tags', 'item')
for (const f of walk(tagDir)) rawTags[path.relative(tagDir, f).replace(/\.json$/, '').split(path.sep).join('/')] = JSON.parse(fs.readFileSync(f, 'utf8')).values
const tagCache = {}
function expandTag (t, seen = new Set()) {
  t = bare(t.replace(/^#/, ''))
  if (tagCache[t]) return tagCache[t]
  if (seen.has(t)) return []
  seen.add(t)
  const out = new Set()
  for (const v of rawTags[t] || []) {
    const id = typeof v === 'string' ? v : v.id
    if (id.startsWith('#')) for (const x of expandTag(id, seen)) out.add(x); else out.add(bare(id))
  }
  return (tagCache[t] = [...out])
}
const usedTags = new Set()
function ingredient (ing) {
  if (ing == null) return null
  if (Array.isArray(ing)) return [...new Set(ing.flatMap(i => ingredient(i)))]
  if (typeof ing === 'object') return ingredient(ing.item || ing.tag && '#' + ing.tag)
  if (ing.startsWith('#')) { usedTags.add(bare(ing.slice(1))); return expandTag(ing) }
  return [bare(ing)]
}

const STATION = { crafting_shaped: 'crafting', crafting_shapeless: 'crafting', crafting_transmute: 'crafting', smelting: 'furnace', blasting: 'blast_furnace', smoking: 'smoker', campfire_cooking: 'campfire', stonecutting: 'stonecutter', smithing_transform: 'smithing_table' }
const recipes = []
const skipped = {}
for (const f of walk(path.join(root, 'recipe'))) {
  const r = JSON.parse(fs.readFileSync(f, 'utf8'))
  const type = bare(r.type)
  const station = STATION[type]
  if (!station) { skipped[type] = (skipped[type] || 0) + 1; continue }
  let inputs = []
  let grid
  if (type === 'crafting_shaped') {
    grid = Math.max(r.pattern.length, ...r.pattern.map(row => row.length))
    const counts = {}
    for (const row of r.pattern) for (const ch of row) if (ch !== ' ') counts[ch] = (counts[ch] || 0) + 1
    inputs = Object.entries(counts).map(([ch, n]) => ({ any: ingredient(r.key[ch]), n }))
  } else if (type === 'crafting_shapeless') {
    const m = new Map()
    for (const ing of r.ingredients) { const k = JSON.stringify(ing); m.set(k, { any: ingredient(ing), n: (m.get(k)?.n || 0) + 1 }) }
    inputs = [...m.values()]
    grid = r.ingredients.length <= 4 ? 2 : 3
  } else if (type === 'crafting_transmute') {
    grid = 2
    inputs = [{ any: ingredient(r.input), n: 1 }, { any: ingredient(r.material), n: 1 }]
  } else if (type === 'smithing_transform') {
    inputs = [{ any: ingredient(r.template), n: 1 }, { any: ingredient(r.base), n: 1 }, { any: ingredient(r.addition), n: 1 }]
  } else {
    inputs = [{ any: ingredient(r.ingredient), n: 1 }]
  }
  const res = r.result
  const out = bare(typeof res === 'string' ? res : res.id)
  recipes.push({ id: path.basename(f, '.json'), station, out, count: (typeof res === 'object' && res.count) || 1, ...(grid ? { grid } : {}), in: inputs.filter(i => i.any?.length) })
}

// Loot tables: which items an entry can yield and under what tool condition.
// Tool condition of a loot entry: 'silk_touch', 'shears', 'shears|silk_touch' or null (any way).
const predicateCache = {}
function condOne (c) {
  if (Array.isArray(c)) return c.map(condOne).find(Boolean) || null
  if (typeof c === 'string') { // a reference to a predicate file, e.g. minecraft:tool/can_silk_touch
    const ref = bare(c)
    if (!(ref in predicateCache)) {
      const f = path.join(root, 'predicate', ref + '.json')
      predicateCache[ref] = null
      predicateCache[ref] = fs.existsSync(f) ? condOne(JSON.parse(fs.readFileSync(f, 'utf8'))) : null
    }
    return predicateCache[ref]
  }
  if (!c || typeof c !== 'object') return null
  const t = bare(c.condition || c.type || '')
  if (t === 'inverted') return null
  if (t === 'match_tool') {
    const s = JSON.stringify(c.predicate || {})
    if (/silk_touch/.test(s)) return 'silk_touch'
    if (/shears/.test(s)) return 'shears'
    return null
  }
  if (t === 'any_of' || t === 'alternative') {
    const parts = (c.terms || []).map(condOne)
    return parts.some(x => x === null) ? null : [...new Set(parts)].sort().join('|')
  }
  if (t === 'all_of') return (c.terms || []).map(condOne).find(Boolean) || null
  return null
}
function condOf (node) {
  return condOne([...(node.conditions || []), ...(node.condition ? [node.condition] : [])])
}
function lootItems (node, cond, out) {
  if (!node || typeof node !== 'object') return
  const c = condOf(node) || cond
  if (node.type && bare(node.type) === 'item') out.push({ item: bare(node.name), cond: c })
  else if (node.type && bare(node.type) === 'tag') for (const it of expandTag(node.name || node.items)) out.push({ item: it, cond: c })
  for (const k of ['pools', 'entries', 'children']) for (const ch of node[k] || []) lootItems(ch, c, out)
}
function readLoot (sub) {
  const dir = path.join(root, 'loot_table', sub)
  const res = {}
  for (const f of walk(dir)) {
    const name = path.relative(dir, f).replace(/\.json$/, '').split(path.sep).join('/')
    const items = []
    lootItems(JSON.parse(fs.readFileSync(f, 'utf8')), null, items)
    const uniq = new Map()
    for (const i of items) { const k = i.item + '|' + i.cond; if (!uniq.has(k)) uniq.set(k, i) }
    if (uniq.size) res[name] = [...uniq.values()]
  }
  return res
}

const data = {
  version,
  generatedFrom: 'official server data generator (facts only)',
  recipes,
  blockDrops: readLoot('blocks'),
  entityDrops: readLoot('entities'),
  gameplay: readLoot('gameplay'),
  skippedRecipeTypes: skipped
}
const outFile = path.join(here, '..', '..', 'content', 'harvest', `data-${version}.json`)
fs.writeFileSync(outFile, JSON.stringify(data))
console.log(JSON.stringify({ out: path.relative(process.cwd(), outFile), recipes: recipes.length, blockDrops: Object.keys(data.blockDrops).length, entityDrops: Object.keys(data.entityDrops).length, gameplay: Object.keys(data.gameplay).length, skipped }))
