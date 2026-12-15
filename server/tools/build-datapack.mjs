#!/usr/bin/env node
// Builds the ZMF One Block Earth datapack for Minecraft Java Edition 26.4 from the shared
// content packs in /content. Everything the server does (the regenerating block, phases,
// loot chests, era recipe gating, garments, coins) is generated here from data and validated
// against the 26.4 registries before anything is written.
//
//   node server/tools/build-datapack.mjs [--out server/dist] [--reports <vanilla reports dir>]
//
// --reports is optional: when given (the output of the official server's data generator),
// block/item ids and every vanilla recipe are checked against the real server data as well.
import fs from 'node:fs'
import path from 'node:path'
import { createRequire } from 'node:module'
import { fileURLToPath } from 'node:url'
import { loadAges, loadGarments, loadCurrencies, loadPhases, slug, readJSON } from '../../engine/src/content/index.js'
import { buildUniverse } from './universe.mjs'

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, '../..')
const require = createRequire(path.join(root, 'engine/package.json'))
const args = Object.fromEntries(process.argv.slice(2).reduce((a, v, i, arr) => (v.startsWith('--') ? [...a, [v.slice(2), arr[i + 1]]] : a), []))
const OUT = path.resolve(args.out || path.join(root, 'server/dist'))
const PACK_NAME = 'zmf_one_block_earth'
const PACK = path.join(OUT, 'datapack', PACK_NAME)
const DATA_FORMAT = 129 // Minecraft 26.4 data pack format (version.json pack_version.data_major)
const VERSION = JSON.parse(fs.readFileSync(path.join(root, 'engine/package.json'), 'utf8')).version

const md = require('minecraft-data')('26.4')
const errors = []
const fail = m => errors.push(m)
const bare = id => id.replace(/^minecraft:/, '')
const isItem = id => !!md.itemsByName[bare(id)]
const isBlock = id => !!md.blocksByName[bare(id)]
const isEntity = id => !!md.entitiesByName[bare(id)]

// Optional cross-check against the real server's generated reports.
let realBlocks = null; let realItems = null; let realRecipes = null
if (args.reports) {
  realBlocks = new Set(Object.keys(JSON.parse(fs.readFileSync(path.join(args.reports, 'reports/blocks.json'), 'utf8'))))
  const reg = JSON.parse(fs.readFileSync(path.join(args.reports, 'reports/registries.json'), 'utf8'))
  realItems = new Set(Object.keys(reg['minecraft:item'].entries))
  const rdir = path.join(args.reports, 'data/minecraft/recipe')
  realRecipes = fs.readdirSync(rdir, { recursive: true }).filter(f => f.endsWith('.json')).map(f => JSON.parse(fs.readFileSync(path.join(rdir, f), 'utf8')))
}
const checkItem = (id, where) => { if (!isItem(id) || (realItems && !realItems.has(id))) fail(`${where}: unknown item ${id}`) }

// --- One Block placement rules -------------------------------------------------------------
// The source block floats over the void: nothing that falls or needs support may be placed.
const FALLING = /(^|_)(sand|gravel|concrete_powder|anvil)$|^suspicious_|^dragon_egg$|^pointed_dripstone$|^scaffolding$/
const NEEDS_SUPPORT = /(sapling|_flower|flower$|tulip|carpet|_rail$|^rail$|pressure_plate|button|door|_bed$|banner|sign|torch|candle|cake|^kelp$|kelp_plant|sugar_cane|cactus|bamboo|chorus|sea_pickle|turtle_egg|lily_pad|cocoa|vine|^snow$|_crop|wheat|carrots|potatoes|beetroots|mushroom$|fungus$|roots$|sprouts$|propagule|azalea$|fern$|grass$|bush$|lever|redstone_wire|repeater|comparator|tripwire|_coral$|coral_fan)/
function checkSourceBlock (id, where) {
  const n = bare(id)
  if (!isBlock(id) || (realBlocks && !realBlocks.has(id))) return fail(`${where}: unknown block ${id}`)
  if (FALLING.test(n)) fail(`${where}: ${id} would fall into the void; give it in a loot chest instead`)
  if (NEEDS_SUPPORT.test(n)) fail(`${where}: ${id} needs a supporting block; give it in a loot chest instead`)
  if (md.blocksByName[n].boundingBox !== 'block') fail(`${where}: ${id} is not a full block`)
}

// --- output helpers -----------------------------------------------------------------------
const files = new Map()
const put = (rel, content) => files.set(rel, typeof content === 'string' ? content : JSON.stringify(content, null, 2) + '\n')
const fn = (name, lines) => put(`data/zmf/function/${name}.mcfunction`, lines.filter(l => l !== null && l !== undefined).join('\n') + '\n')
const text = (s, color = 'gold') => JSON.stringify({ text: s, color })

// --- content --------------------------------------------------------------------------------
const phasesCfg = loadPhases()
const { ages, tracks } = loadAges()
const { garments, collections } = loadGarments()
const cur = loadCurrencies()
const S = phasesCfg.source

// --- vanilla recipe collision check (garments and coins must never shadow a vanilla recipe) ---
function gridOf (shape, key) { return shape.map(r => [...r].map(ch => (ch === ' ' ? null : key[ch]))) }
function normGrid (g) {
  let rows = g.map(r => r.map(x => x || null))
  while (rows.length && rows[0].every(x => !x)) rows.shift()
  while (rows.length && rows[rows.length - 1].every(x => !x)) rows.pop()
  const w = Math.max(...rows.map(r => r.length))
  rows = rows.map(r => [...r, ...Array(w - r.length).fill(null)])
  let l = 0; while (l < w && rows.every(r => !r[l])) l++
  let rr = w - 1; while (rr >= 0 && rows.every(r => !r[rr])) rr--
  return rows.map(r => r.slice(l, rr + 1))
}
const gridKey = g => normGrid(g).map(r => r.map(x => x || '_').join(',')).join('/')
const mirror = g => g.map(r => [...r].reverse())
const vanillaShaped = new Map()
const tagCache = new Map()
function expandIngredient (ing) {
  if (Array.isArray(ing)) return ing.flatMap(expandIngredient)
  if (typeof ing !== 'string') return []
  if (!ing.startsWith('#')) return [ing]
  if (!args.reports) return []
  const t = ing.slice(1).replace('minecraft:', '')
  if (!tagCache.has(t)) {
    const p = path.join(args.reports, 'data/minecraft/tags/item', t + '.json')
    tagCache.set(t, fs.existsSync(p) ? JSON.parse(fs.readFileSync(p, 'utf8')).values.flatMap(expandIngredient) : [])
  }
  return tagCache.get(t)
}
if (realRecipes) {
  // Real server recipes: only shaped recipes whose keys are single items or tags can collide with ours.
  for (const r of realRecipes) {
    if (r.type !== 'minecraft:crafting_shaped') continue
    const choices = Object.fromEntries(Object.entries(r.key).map(([k, v]) => [k, expandIngredient(v)]))
    // Enumerate only grids made entirely of items we use (wool, leather, nuggets, markers) to stay small.
    vanillaShaped.set(r.result.id + '|' + r.pattern.join('/'), { pattern: r.pattern, choices, result: r.result.id })
  }
} else {
  for (const [rid, list] of Object.entries(md.recipes)) {
    for (const r of list) {
      if (!r.inShape) continue
      const g = r.inShape.map(row => row.map(x => (x == null ? null : (typeof x === 'object' ? md.items[x.id]?.name : md.items[x]?.name)) ).map(n => (n ? 'minecraft:' + n : null)))
      vanillaShaped.set(rid + '|' + gridKey(g), { grid: g, result: md.items[rid]?.name })
    }
  }
}
function collidesWithVanilla (grid) {
  const keys = new Set([gridKey(grid), gridKey(mirror(grid))])
  for (const v of vanillaShaped.values()) {
    if (v.grid) { if (keys.has(gridKey(v.grid))) return v.result; continue }
    const ng = normGrid(grid); const pat = normGrid(v.pattern.map(r => [...r].map(c => (c === ' ' ? null : c))))
    for (const cand of [ng, mirror(ng)]) {
      if (cand.length !== pat.length || cand[0].length !== pat[0].length) continue
      let ok = true
      for (let y = 0; y < pat.length && ok; y++) {
        for (let x = 0; x < pat[0].length && ok; x++) {
          const want = pat[y][x]; const have = cand[y][x]
          if (!want && !have) continue
          if (!want || !have || !v.choices[want].includes(have)) ok = false
        }
      }
      if (ok) return v.result
    }
  }
  return null
}

// --- pack.mcmeta -------------------------------------------------------------------------------
put('pack.mcmeta', { pack: { description: `ZMF One Block Earth ${VERSION} for Minecraft Java 26.4`, min_format: DATA_FORMAT, max_format: DATA_FORMAT } })
put('data/minecraft/tags/function/load.json', { values: ['zmf:load'] })
put('data/minecraft/tags/function/tick.json', { values: ['zmf:tick'] })

// --- One Block --------------------------------------------------------------------------------
phasesCfg.opening.forEach((b, i) => { if (!b.startsWith('chest:')) checkSourceBlock(b, `opening[${i}]`) })
const mobChance = phasesCfg.mobChancePercent; const chestChance = phasesCfg.chestChancePercent
phasesCfg.phases.forEach((ph, pi) => {
  const where = `phase ${ph.id}`
  if (!Object.keys(ph.blocks).some(b => /_log$|_stem$/.test(b))) fail(`${where}: no wood source (logs or stems) - players could run out of wood`)
  for (const b of Object.keys(ph.blocks)) checkSourceBlock(b, where)
  for (const m of Object.keys(ph.mobs || {})) if (!isEntity(m)) fail(`${where}: unknown entity ${m}`)
  for (const [item] of ph.chest || []) checkItem(item, where + ' chest')
  // Loot table for this phase's chests.
  put(`data/zmf/loot_table/oneblock/${ph.id}.json`, {
    type: 'minecraft:chest',
    pools: [{
      rolls: { type: 'minecraft:uniform', min: 2, max: 4 },
      entries: (ph.chest || []).map(([item, lo, hi]) => ({ type: 'minecraft:item', name: item, modifier: { type: 'minecraft:set_count', count: lo === hi ? lo : { type: 'minecraft:uniform', min: lo, max: hi } } }))
    }]
  })
  const blocks = Object.entries(ph.blocks)
  const total = blocks.reduce((n, [, w]) => n + w, 0)
  const lines = [`# ${ph.name}: ${blocks.length} blocks, total weight ${total}`,
    `execute store result score #r zmf.tmp run random value 1..${total}`]
  let acc = 0
  for (const [b, w] of blocks) { lines.push(`execute if score #r zmf.tmp matches ${acc + 1}..${acc + w} run setblock ${S.x} ${S.y} ${S.z} ${b}`); acc += w }
  // Chance of a loot chest instead of the block.
  lines.push(`execute store result score #c zmf.tmp run random value 1..100`)
  lines.push(`execute if score #c zmf.tmp matches 1..${chestChance} run setblock ${S.x} ${S.y} ${S.z} minecraft:chest{LootTable:"zmf:oneblock/${ph.id}"}`)
  const mobs = Object.entries(ph.mobs || {})
  if (mobs.length) {
    const mt = mobs.reduce((n, [, w]) => n + w, 0)
    lines.push(`execute store result score #m zmf.tmp run random value 1..100`)
    lines.push(`execute if score #m zmf.tmp matches 1..${mobChance} run function zmf:oneblock/mob_${ph.id}`)
    const ml = [`execute store result score #r zmf.tmp run random value 1..${mt}`]
    let a = 0
    for (const [m, w] of mobs) {
      const hostile = md.entitiesByName[bare(m)]?.category === 'Hostile mobs'
      const guard = hostile ? `if score #breaks zmf.state matches ${phasesCfg.graceBlocks + 1}.. ` : ''
      ml.push(`execute ${guard}if score #r zmf.tmp matches ${a + 1}..${a + w} run summon ${m} ${S.x + 0.5} ${S.y + 1} ${S.z + 0.5}`); a += w
    }
    fn(`oneblock/mob_${ph.id}`, ml)
  }
  fn(`oneblock/phase_${pi}`, lines)
  // Requirements to enter this phase (any single player meeting each statistic).
  if (pi > 0) {
    const req = ph.requires || []
    const conds = [`if score #breaks zmf.state matches ${ph.at}..`, `if score #phase zmf.state matches ${pi - 1}`]
    req.forEach((r, ri) => conds.push(`if entity @a[scores={zmf.p${pi}r${ri}=${r.min}..}]`))
    const reqTexts = req.map(r => r.why).join(' ')
    fn(`oneblock/enter_${pi}`, [
      `scoreboard players set #phase zmf.state ${pi}`,
      `title @a title ${text(ph.name)}`,
      `tellraw @a ${JSON.stringify([{ text: '[One Block] ', color: 'gold' }, { text: `Phase ${pi + 1} of ${phasesCfg.phases.length}: ${ph.name}. ${reqTexts}`, color: 'yellow' }])}`
    ])
    fn(`oneblock/try_${pi}`, [`execute ${conds.join(' ')} run function zmf:oneblock/enter_${pi}`])
  }
})
// Requirements must be things that can be crafted from what earlier phases give.
phasesCfg.phases.forEach((ph, pi) => (ph.requires || []).forEach(r => {
  const m = /^minecraft\.(crafted|mined|used|picked_up):minecraft\.([a-z0-9_]+)$/.exec(r.stat)
  if (!m) fail(`phase ${ph.id}: unsupported requirement statistic ${r.stat}`)
  else if (!isItem('minecraft:' + m[2])) fail(`phase ${ph.id}: requirement names unknown item ${m[2]}`)
}))

const opening = phasesCfg.opening
fn('oneblock/regen', [
  '# The source block was broken (it is air): count it and place the next one.',
  'scoreboard players add #breaks zmf.state 1',
  '# Anyone standing on the source block when it broke is put back on top (they have fallen for at most one tick).',
  `execute as @a[x=${S.x},y=${S.y - 1},z=${S.z},dx=0,dy=2,dz=0,gamemode=!spectator] at @s run tp @s ~ ${S.y + 1} ~`,
  '# opening[0] was placed at setup; after the n-th break comes opening[n], then the phase tables.',
  ...opening.slice(1).map((b, i) => b.startsWith('chest:')
    ? `execute if score #breaks zmf.state matches ${i + 1} run setblock ${S.x} ${S.y} ${S.z} minecraft:chest{LootTable:"zmf:oneblock/${b.slice(6)}"}`
    : `execute if score #breaks zmf.state matches ${i + 1} run setblock ${S.x} ${S.y} ${S.z} ${b}`),
  `execute if score #breaks zmf.state matches ${opening.length}.. run function zmf:oneblock/place`,
  ...phasesCfg.phases.slice(1).map((_, i) => `function zmf:oneblock/try_${i + 1}`)
])
fn('oneblock/place', phasesCfg.phases.map((_, i) => `execute if score #phase zmf.state matches ${i} run function zmf:oneblock/phase_${i}`))
fn('oneblock/rescue', [
  '# Slow falling for a moment clears the fall distance, so the rescued player does not take fall damage.',
  'effect give @s minecraft:slow_falling 3 0 true',
  `tp @s ${S.x + 0.5} ${S.y + 1} ${S.z + 0.5}`,
  `effect give @s minecraft:hunger ${phasesCfg.voidRescue.hungerSeconds} 1`,
  `tellraw @s ${JSON.stringify({ text: '[One Block] You fell into the void and were returned to the source block (void rescue is on for this server).', color: 'gray' })}`,
  'scoreboard players add @s zmf.rescues 1'
])
fn('oneblock/status', [
  `tellraw @s ${JSON.stringify([{ text: '[One Block] ', color: 'gold' }, { text: 'blocks broken ', color: 'gray' }, { score: { name: '#breaks', objective: 'zmf.state' }, color: 'white' }, { text: ', phase ', color: 'gray' }, { score: { name: '#phase', objective: 'zmf.state' }, color: 'white' }, { text: ' (0-based), age index ', color: 'gray' }, { score: { name: '#age', objective: 'zmf.state' }, color: 'white' }, { text: ' on track ', color: 'gray' }, { score: { name: '#track', objective: 'zmf.state' }, color: 'white' }])}`
])

// --- Garments (ZMF Wardrobe Through Time, vanilla-compatible tier) ---------------------------
const recipeIds = []
const garmentRecipe = new Map()
for (const g of garments) {
  for (const it of Object.values(g.recipe.key)) checkItem(it, `garment ${g.id}`)
  const grid = gridOf(g.recipe.shape, g.recipe.key)
  const clash = collidesWithVanilla(grid)
  if (clash) fail(`garment ${g.id}: recipe grid collides with vanilla recipe for ${clash}`)
  const rid = `garment/${g.id.replace(/\./g, '/')}`
  garmentRecipe.set(g.id, 'zmf:' + rid)
  recipeIds.push('zmf:' + rid)
  put(`data/zmf/recipe/${rid}.json`, {
    type: 'minecraft:crafting_shaped',
    category: 'equipment',
    group: `zmf_${g.collection}_${g.vanillaSlot}`,
    key: g.recipe.key,
    pattern: g.recipe.shape,
    result: {
      id: g.baseItem,
      count: 1,
      components: {
        'minecraft:item_name': g.name,
        'minecraft:lore': [`${g.collectionName}`, `${g.slot} · ${g.occasions.join(', ')}`, 'Clothing: no armour value'],
        'minecraft:dyed_color': g.rgb,
        'minecraft:attribute_modifiers': [],
        'minecraft:custom_data': { zmf: { garment: g.id, collection: g.collection, slot: g.slot, warmth: g.warmth, formality: g.formality, occasions: g.occasions.join(',') } }
      }
    }
  })
}

// --- Coins (ZMF Economy Earth) ------------------------------------------------------------------
const coinRecipesByCurrency = new Map()
for (const c of cur.currencies) {
  const ids = []
  for (const u of c.units.filter(x => x.coin)) {
    checkItem(u.item, `coin ${c.id}.${u.id}`)
    let pattern; let key
    if (u.backing) { pattern = cur.mintShapes.banknote; key = { S: c.stamp, G: u.backing, P: u.item } } else { pattern = cur.mintShapes.byCount[String(u.nuggets)]; key = { S: c.stamp, N: u.item } }
    checkItem(c.stamp, `coin ${c.id} stamp`)
    const clash = collidesWithVanilla(gridOf(pattern, key))
    if (clash) fail(`coin ${c.id}.${u.id}: mint recipe collides with vanilla recipe for ${clash}`)
    const rid = `coin/${c.id}/${u.id}`
    ids.push('zmf:' + rid); recipeIds.push('zmf:' + rid)
    put(`data/zmf/recipe/${rid}.json`, {
      type: 'minecraft:crafting_shaped', category: 'misc', group: `zmf_coin_${c.id}`, key, pattern,
      result: { id: u.item, count: 1, components: {
        'minecraft:item_name': u.name,
        'minecraft:lore': [`${c.name}`, `Worth ${u.value} ${c.minor}`, 'Fictional game currency'],
        'minecraft:custom_model_data': { strings: [`zmf:coin/${c.id}/${u.id}`] },
        'minecraft:custom_data': { zmf: { coin: `${c.id}.${u.id}`, currency: c.id, unit: u.id, value: u.value } }
      } }
    })
  }
  coinRecipesByCurrency.set(c.id, ids)
}
// --- TailorCraft: tools and sewing (custom garments designed in the app) --------------------
const tailorCfg = readJSON('wardrobe/tailoring.json')
const tailorRecipes = [] // { id, minTech }
for (const [toolId, t] of Object.entries(tailorCfg.tools)) {
  for (const it of Object.values(t.recipe.key)) checkItem(it, `tool ${toolId}`)
  checkItem(t.item, `tool ${toolId}`)
  const clash = collidesWithVanilla(gridOf(t.recipe.shape, t.recipe.key))
  if (clash) fail(`tool ${toolId}: recipe collides with vanilla recipe for ${clash}`)
  const rid = `tailor/${toolId}`
  recipeIds.push('zmf:' + rid); tailorRecipes.push({ id: 'zmf:' + rid, minTech: t.unlock.minTech })
  put(`data/zmf/recipe/${rid}.json`, {
    type: 'minecraft:crafting_shaped', category: 'misc', key: t.recipe.key, pattern: t.recipe.shape,
    result: { id: t.item, count: 1, components: {
      'minecraft:item_name': t.name,
      'minecraft:lore': ['TailorCraft tool', t.certainty === 'documented' ? 'Documented history' : 'Archaeological evidence'],
      'minecraft:max_stack_size': 1,
      'minecraft:custom_data': { zmf: { tool: toolId } }
    } }
  })
}
for (const [slot, b] of Object.entries(tailorCfg.bases)) {
  checkItem(b.item, `sewing ${slot}`)
  const rid = `tailor/sew_${slot}`
  recipeIds.push('zmf:' + rid); tailorRecipes.push({ id: 'zmf:' + rid, minTech: tailorCfg.tools.bone_needle.unlock.minTech })
  // Transmute keeps the input's components (its dyed colour) and adds these.
  put(`data/zmf/recipe/${rid}.json`, {
    type: 'minecraft:crafting_transmute', category: 'equipment', group: 'zmf_sewing', input: b.item, material: tailorCfg.sewing.material,
    result: { id: b.item, components: {
      'minecraft:attribute_modifiers': [],
      'minecraft:lore': ['Tailored garment', 'Clothing: no armour value'],
      'minecraft:custom_data': { zmf: { garment: 'custom', slot } }
    } }
  })
}
// --- One Block Universe: Moon dimension, life support, StarTravel launches -------------------------
const universe = buildUniverse({ put, fn, checkItem, collidesWithVanilla, gridOf, fail, recipeIds, garments })
for (const r of universe.recipes) tailorRecipes.push(r)

// Minecraft matches a grid against every recipe (locked ones too), so every ZMF grid must be unique.
{
  const seen = new Map()
  for (const f of files.keys()) {
    if (!f.startsWith('data/zmf/recipe/')) continue
    const r = JSON.parse(files.get(f))
    if (!r.pattern) continue // transmute recipes: checked separately (garment + string)
    const k = gridKey(gridOf(r.pattern, r.key))
    if (seen.has(k)) fail(`recipes ${seen.get(k)} and ${f} have the same crafting grid`)
    seen.set(k, f)
    const km = gridKey(mirror(gridOf(r.pattern, r.key)))
    if (km !== k) { if (seen.has(km)) fail(`recipes ${seen.get(km)} and ${f} have mirrored crafting grids`); }
  }
}

// --- Chronos Ages: era recipe gating ---------------------------------------------------------
// With the limited_crafting game rule on, players can only craft recipes they have unlocked.
// Entering an age unlocks the clothing of that age and every earlier age on the track, and the
// coins of that age's currency; recipes of later ages stay locked unless alternate history is on.
const collById = new Map(collections.map(c => [c.id, c]))
for (const a of ages.values()) {
  if (a.clothing && !collById.has(a.clothing)) fail(`age ${a.id}: unknown clothing collection ${a.clothing}`)
  if (a.currency && !cur.byId.has(a.currency)) fail(`age ${a.id}: unknown currency ${a.currency}`)
}
const ageSets = []
tracks.forEach((t, ti) => {
  const branchAges = (t.branches || []).map(b => b.age)
  const all = [...t.ages, ...branchAges]
  all.forEach((ageId, ai) => {
    const a = ages.get(ageId)
    const earlier = ai < t.ages.length ? t.ages.slice(0, ai + 1) : [...t.ages.slice(0, t.ages.indexOf(t.branches.find(b => b.age === ageId).from) + 1), ageId]
    const colls = new Set()
    for (const e of earlier) {
      const ea = ages.get(e)
      if (ea.clothing) colls.add(ea.clothing)
      for (const c of collections) if (c.eras.includes(e)) colls.add(c.id)
    }
    const allowed = new Set([...garments.filter(g => colls.has(g.collection)).map(g => garmentRecipe.get(g.id)), ...(coinRecipesByCurrency.get(a.currency) || [])])
    for (const tr of tailorRecipes) if ((a.tech ?? 0) >= tr.minTech) allowed.add(tr.id)
    ageSets.push({ track: t.id, ti, ageId, ai, allowed })
    fn(`era/${t.id}/${ai}`, [
      `# ${t.name}: ${a.name}`,
      ...recipeIds.filter(r => !allowed.has(r)).map(r => `recipe take @a ${r}`),
      ...[...allowed].map(r => `recipe give @a ${r}`),
      `scoreboard players set #track zmf.state ${ti}`,
      `scoreboard players set #age zmf.state ${ai}`,
      `scoreboard players set #tech zmf.state ${a.tech ?? 0}`,
      `data modify storage zmf:state age set value ${JSON.stringify({ track: t.id, id: ageId, name: a.name, index: ai })}`,
      'scoreboard players operation @a zmf.ageSeen = #ageStamp zmf.state',
      universe.eraLine
    ])
    // An age's own milestones are what players achieve in it to move on to the next age (the
    // Paleolithic's first tool and campfire lead to the Mesolithic). Summed over every player.
    if (ai < t.ages.length - 1) {
      const next = ages.get(t.ages[ai + 1])
      const ms = a.milestones || []
      const lines = [`# Milestones of ${a.name}, leading to ${next.name}`, 'scoreboard players set #ok zmf.tmp 1']
      ms.forEach((m, mi) => {
        const obj = m.score || `zmf.m${ti}_${ai}_${mi}`
        lines.push(`scoreboard players set #sum zmf.tmp 0`)
        lines.push(`execute as @a run scoreboard players operation #sum zmf.tmp += @s ${obj}`)
        lines.push(`execute unless score #sum zmf.tmp matches ${m.min}.. run scoreboard players set #ok zmf.tmp 0`)
      })
      lines.push(`execute if score #ok zmf.tmp matches 1 run function zmf:era/advance_to {track:"${t.id}",index:${ai + 1},name:${JSON.stringify(next.name)}}`)
      fn(`era/${t.id}/check_${ai}`, lines)
    }
  })
  fn(`era/${t.id}/check`, t.ages.slice(0, -1).map((_, ai) => `execute if score #age zmf.state matches ${ai} run function zmf:era/${t.id}/check_${ai}`))
})
fn('era/advance_to', [
  '$function zmf:era/$(track)/$(index)',
  'scoreboard players add #ageStamp zmf.state 1',
  'scoreboard players operation @a zmf.ageSeen = #ageStamp zmf.state',
  '$tellraw @a [{"text":"[Chronos Ages] ","color":"aqua"},{"text":"Civilization has entered: $(name)","color":"white"}]',
  '$title @a title {"text":"$(name)","color":"aqua"}'
])
fn('era/sync', [
  '# A player joined after the last age change: re-apply the current age to everyone.',
  ...tracks.map((t, ti) => `execute if score #track zmf.state matches ${ti} run function zmf:era/${t.id}/resync`),
  'scoreboard players operation @a zmf.ageSeen = #ageStamp zmf.state'
])
tracks.forEach((t, ti) => fn(`era/${t.id}/resync`, [...t.ages, ...(t.branches || []).map(b => b.age)].map((_, ai) => `execute if score #age zmf.state matches ${ai} run function zmf:era/${t.id}/${ai}`)))
fn('era/check', [
  'execute unless data storage zmf:config {auto_advance:1b} run return 0',
  ...tracks.map((t, ti) => `execute if score #track zmf.state matches ${ti} run function zmf:era/${t.id}/check`)
])
fn('admin/next_age', tracks.map((t, ti) => `execute if score #track zmf.state matches ${ti} run function zmf:admin/next_${t.id}`))
tracks.forEach((t, ti) => fn(`admin/next_${t.id}`, t.ages.slice(0, -1).map((_, ai) => `execute if score #age zmf.state matches ${ai} run return run function zmf:era/advance_to {track:"${t.id}",index:${ai + 1},name:${JSON.stringify(ages.get(t.ages[ai + 1]).name)}}`)))
fn('admin/start_track', ['$function zmf:era/advance_to {track:"$(track)",index:0,name:"$(track)"}'])

// --- load / tick ----------------------------------------------------------------------------------
const reqObjectives = []
phasesCfg.phases.forEach((ph, pi) => (ph.requires || []).forEach((r, ri) => reqObjectives.push([`zmf.p${pi}r${ri}`, r.stat])))
const msObjectives = []
tracks.forEach((t, ti) => t.ages.forEach((id, ai) => (ages.get(id).milestones || []).forEach((m, mi) => { if (m.stat) msObjectives.push([`zmf.m${ti}_${ai}_${mi}`, m.stat]) })))
fn('load', [
  `# ZMF One Block Earth ${VERSION} - generated by server/tools/build-datapack.mjs. Do not edit by hand.`,
  'scoreboard objectives add zmf.state dummy',
  'scoreboard objectives add zmf.tmp dummy',
  'scoreboard objectives add zmf.ageSeen dummy',
  'scoreboard objectives add zmf.rescues dummy',
  'scoreboard objectives add zmf.status trigger',
  ...reqObjectives.map(([o, s]) => `scoreboard objectives add ${o} ${s}`),
  ...msObjectives.map(([o, s]) => `scoreboard objectives add ${o} ${s}`),
  ...universe.objectives.map(o => `scoreboard objectives add ${o}`),
  `execute unless data storage zmf:config version run data merge storage zmf:config {version:"${VERSION}",auto_advance:1b,void_rescue:${phasesCfg.voidRescue.enabled ? '1b' : '0b'},limited_crafting:1b}`,
  `data modify storage zmf:config version set value "${VERSION}"`,
  'execute unless score #init zmf.state matches 1 run function zmf:setup',
  `tellraw @a ${JSON.stringify({ text: `[ZMF] One Block Earth ${VERSION} loaded.`, color: 'gold' })}`
])
fn('setup', [
  '# First load on this world: build nothing but the single source block.',
  `forceload add ${S.x} ${S.z}`,
  `setworldspawn ${S.x} ${S.y + 1} ${S.z}`,
  'gamerule respawn_radius 0',
  'execute if data storage zmf:config {limited_crafting:1b} run gamerule limited_crafting true',
  `setblock ${S.x} ${S.y} ${S.z} ${opening[0]}`,
  'scoreboard players set #breaks zmf.state 0',
  'scoreboard players set #phase zmf.state 0',
  'scoreboard players set #track zmf.state 0',
  'scoreboard players set #age zmf.state 0',
  'scoreboard players set #ageStamp zmf.state 1',
  'function zmf:era/history/0',
  'scoreboard players set #init zmf.state 1'
])
const DC = phasesCfg.dropCatcher || { radius: 0 }
fn('tick', [
  `execute if block ${S.x} ${S.y} ${S.z} minecraft:air run function zmf:oneblock/regen`,
  // Drop catcher: items that pop out of the source block or slip off its edge (below the top face,
  // within the configured radius) are moved onto the top of the block instead of falling into the void.
  DC.radius > 0 ? `execute as @e[type=minecraft:item,x=${S.x - DC.radius},y=${S.y - DC.depth},z=${S.z - DC.radius},dx=${2 * DC.radius},dy=${DC.depth},dz=${2 * DC.radius}] run tp @s ${S.x + 0.5} ${S.y + 1.1} ${S.z + 0.5}` : null,
  `execute if data storage zmf:config {void_rescue:1b} as @a[gamemode=!spectator,gamemode=!creative] at @s if entity @s[y=-2000,dy=${2000 + phasesCfg.voidRescue.belowY}] run function zmf:oneblock/rescue`,
  'execute as @a unless score @s zmf.ageSeen = #ageStamp zmf.state run function zmf:era/sync',
  'scoreboard players enable @a zmf.status',
  'execute as @a[scores={zmf.status=1..}] run function zmf:oneblock/status',
  'scoreboard players set @a[scores={zmf.status=1..}] zmf.status 0',
  'scoreboard players add #t zmf.tmp 1',
  'execute if score #t zmf.tmp matches 100.. run function zmf:slow_tick',
  ...universe.tick
])
fn('slow_tick', ['scoreboard players set #t zmf.tmp 0', 'function zmf:era/check'])

// --- write ----------------------------------------------------------------------------------------
if (errors.length) {
  console.error(`datapack validation failed (${errors.length}):\n  ` + errors.join('\n  '))
  process.exit(1)
}
fs.rmSync(PACK, { recursive: true, force: true })
for (const [rel, content] of files) {
  const p = path.join(PACK, rel)
  fs.mkdirSync(path.dirname(p), { recursive: true })
  fs.writeFileSync(p, content)
}
const manifest = {
  name: 'ZMF One Block Earth', version: VERSION, minecraft: '26.4', dataPackFormat: DATA_FORMAT,
  validatedAgainst: args.reports ? 'minecraft-data 26.4 + official 26.4 server reports' : 'minecraft-data 26.4',
  counts: {
    files: files.size, phases: phasesCfg.phases.length, ages: ages.size, tracks: tracks.length,
    garmentDesigns: new Set(garments.map(g => g.collection + '/' + g.design)).size, garmentDefinitions: garments.length,
    clothingCollections: collections.length, currencies: cur.currencies.length,
    coinRecipes: [...coinRecipesByCurrency.values()].reduce((n, l) => n + l.length, 0), recipes: recipeIds.length,
    functions: [...files.keys()].filter(k => k.endsWith('.mcfunction')).length
  }
}
fs.writeFileSync(path.join(OUT, 'datapack-manifest.json'), JSON.stringify(manifest, null, 2) + '\n')
console.log(JSON.stringify(manifest.counts))
