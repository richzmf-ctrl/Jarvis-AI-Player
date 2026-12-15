// InfiniteHarvest: the resource dependency graph of a One Block world.
//
// Facts come from content/harvest/data-<version>.json (crafting, smelting, stonecutting and smithing
// recipes; block and mob loot with their tool conditions, extracted from the official server's data
// generator by engine/scripts/build-harvest-data.mjs), content/harvest/processes.json (fluids, plant
// growth, animals, bartering) and the One Block phase table (content/oneblock/phases.json).
//
// The graph answers: which items can players actually obtain, from which phase on, by which chain of
// steps; which items are unreachable in this preset; and whether any recipe cycle is closed (items
// that can only be made from each other, a deadlock). It plans and explains; it never creates items.
import { createRequire } from 'node:module'
import { readJSON, loadPhases } from '../content/index.js'
const require = createRequire(import.meta.url)

const bare = s => String(s).replace(/^minecraft:/, '')
// Items that exist only for creative mode, operators or world generation. They are reported as
// "creative-only" instead of being counted as gaps in the preset.
const CREATIVE_ONLY = /(^|_)spawn_egg$|^command_block|^chain_command_block|^repeating_command_block|^structure_(block|void)$|^jigsaw$|^barrier$|^light$|^debug_stick$|^bedrock$|^knowledge_book$|^test_(block|instance_block)$|^petrified_oak_slab$|^reinforced_deepslate$|^end_portal_frame$|^budding_amethyst$|^(trial_)?spawner$|^vault$|^farmland$|^dirt_path$|^frogspawn$|^infested_|^chorus_plant$|^air$|^player_head$|^dragon_head$|^bundle_|_banner_pattern$|^ominous_trial_key$|^trial_key$|^heavy_core$|^sniffer_egg$|^dragon_egg$|^elytra$|^enchanted_golden_apple$|_smithing_template$|^music_disc_|^disc_fragment_5$|^heart_of_the_sea$|^nautilus_shell$|^echo_shard$|^recovery_compass$|^totem_of_undying$|^trident$|^mace$|^wind_charge$|^breeze_rod$|^ominous_bottle$|^suspicious_(sand|gravel)$|^creaking_heart$|^resin_clump$/
// Fuel the furnace-family stations can burn; any one reachable item is enough.
const FUELS = ['oak_log', 'oak_planks', 'spruce_planks', 'birch_planks', 'stick', 'coal', 'charcoal', 'coal_block', 'lava_bucket', 'dried_kelp_block', 'bamboo', 'blaze_rod']
const STATION_ITEM = { furnace: ['furnace'], blast_furnace: ['blast_furnace'], smoker: ['smoker'], campfire: ['campfire', 'soul_campfire'], stonecutter: ['stonecutter'], smithing_table: ['smithing_table'] }
const TOOL_COND = { shears: ['shears'], silk_touch: ['enchanting_table', 'lapis_lazuli', 'book'] }

export class InfiniteHarvest {
  constructor ({ version = '26.4', data, processes, phases } = {}) {
    this.version = version
    this.data = data || readJSON(`harvest/data-${version}.json`)
    this.processes = (processes || readJSON('harvest/processes.json')).processes
    this.phases = phases || loadPhases()
    this.mc = require('minecraft-data')(version)
    this._index()
  }

  _index () {
    // Harvest tools per block (from minecraft-data): a block with harvest tools drops nothing by hand.
    this.harvestTools = {}
    for (const b of this.mc.blocksArray) {
      if (b.harvestTools) this.harvestTools[b.name] = Object.keys(b.harvestTools).map(id => this.mc.items[id]?.name).filter(Boolean)
    }
    this.blockItem = new Set(this.mc.blocksArray.map(b => b.name).filter(n => this.mc.itemsByName[n]))
    // Interactions that follow a naming pattern across many items: stripping logs with an axe, copper
    // oxidising over time, concrete powder hardening in water.
    const names = new Set(this.mc.itemsArray.map(i => i.name))
    const synth = []
    for (const n of names) {
      let m
      if ((m = /^stripped_(.+)$/.exec(n)) && names.has(m[1])) synth.push({ id: 'strip_' + m[1], kind: 'process', out: [n], in: [[m[1]]], requires: ['wooden_axe'], renewable: true, note: 'Use an axe on the placed block.' })
      if ((m = /^(exposed|weathered|oxidized)_(.+)$/.exec(n))) {
        const prev = { exposed: '', weathered: 'exposed_', oxidized: 'weathered_' }[m[1]]
        const base = prev + m[2]
        const from = names.has(base) ? base : names.has(prev + m[2].replace(/^copper$/, 'copper_block')) ? prev + m[2].replace(/^copper$/, 'copper_block') : null
        if (from) synth.push({ id: 'oxidise_' + n, kind: 'process', out: [n], in: [[from]], requires: [], renewable: true, note: 'Copper oxidises over time when placed.' })
      }
      if ((m = /^(.+)_concrete_powder$/.exec(n)) && names.has(m[1] + '_concrete')) synth.push({ id: 'harden_' + m[1], kind: 'process', out: [m[1] + '_concrete'], in: [[n]], requires: ['water_bucket'], renewable: true, note: 'Concrete powder touching water hardens.' })
    }
    this.processes = this.processes.concat(synth)
    this.recipesFor = new Map()
    this.usesOf = new Map()
    for (const r of this.data.recipes) {
      if (!this.recipesFor.has(r.out)) this.recipesFor.set(r.out, [])
      this.recipesFor.get(r.out).push(r)
      for (const i of r.in) for (const a of i.any) { if (!this.usesOf.has(a)) this.usesOf.set(a, new Set()); this.usesOf.get(a).add(r.out) }
    }
  }

  // Blocks and chest/mob sources of the opening and phases 0..k (cumulative).
  sources (k = this.phases.phases.length - 1) {
    const blocks = new Set(this.phases.opening.filter(b => !b.startsWith('chest:')).map(bare))
    const chest = new Set(); const mobs = new Set()
    for (let i = 0; i <= k; i++) {
      const ph = this.phases.phases[i]
      for (const b of Object.keys(ph.blocks)) blocks.add(bare(b))
      for (const m of Object.keys(ph.mobs || {})) mobs.add(bare(m))
      for (const [it] of ph.chest || []) chest.add(bare(it))
    }
    return { blocks, chest, mobs }
  }

  // Least-fixpoint reachability. Returns Map(item → { step, via }) where via explains the first way
  // the item became obtainable. `start` lets phases build on each other.
  reach (k = this.phases.phases.length - 1, start = null) {
    const have = new Map(start ? [...start] : [])
    let step = 0
    const add = (item, via) => { if (!have.has(item) && this.mc.itemsByName[item]) { have.set(item, { step, via }); return true } return false }
    const has = i => have.has(i)
    const anyOf = list => list.some(has)
    const { blocks, chest, mobs } = this.sources(k)
    const toolOk = (block, cond) => {
      const tools = this.harvestTools[block]
      if (tools && !anyOf(tools)) return false
      if (cond) return cond.split('|').some(c => (TOOL_COND[c] || []).every(has))
      return true
    }
    const fuel = () => anyOf(FUELS)
    for (const it of chest) add(it, { kind: 'oneblock-chest' })
    let changed = true
    while (changed) {
      changed = false; step++
      // Breaking blocks: the One Block's own blocks, and any block item a player can place and mine again.
      const minable = new Set([...blocks, ...[...have.keys()].filter(i => this.blockItem.has(i))])
      for (const b of minable) {
        for (const d of this.data.blockDrops[b] || []) {
          if (!has(d.item) && toolOk(b, d.cond) && add(d.item, { kind: blocks.has(b) ? 'oneblock-block' : 'mine', block: b, cond: d.cond, tools: this.harvestTools[b] || null })) changed = true
        }
      }
      for (const m of mobs) for (const d of this.data.entityDrops[m] || []) if (!has(d.item) && add(d.item, { kind: 'mob', mob: m })) changed = true
      for (const [out, list] of this.recipesFor) {
        if (has(out)) continue
        for (const r of list) {
          if (!r.in.every(i => anyOf(i.any))) continue
          if (r.station === 'crafting' && (r.grid || 3) > 2 && !has('crafting_table')) continue
          if (STATION_ITEM[r.station] && !anyOf(STATION_ITEM[r.station])) continue
          if (['furnace', 'blast_furnace', 'smoker'].includes(r.station) && !fuel()) continue
          if (add(out, { kind: 'recipe', recipe: r.id, station: r.station, inputs: r.in.map(i => i.any.find(has)) })) { changed = true; break }
        }
      }
      for (const p of this.processes) {
        if (!p.in.every(alt => anyOf(alt.map(bare))) || !p.requires.every(r => has(bare(r)) || this._isMob(r, mobs))) continue
        for (const o of p.out) if (add(bare(o), { kind: p.kind, process: p.id })) changed = true
      }
      // Gameplay loot: piglin bartering and chickens laying are covered by processes; fishing needs a rod.
      if (has('fishing_rod')) for (const t of ['fishing/fish', 'fishing/junk']) for (const d of this.data.gameplay[t] || []) if (add(d.item, { kind: 'fishing', table: t })) changed = true
    }
    return have
  }

  _isMob (name, mobs) { return mobs.has(bare(name)) }

  // Per phase: what becomes obtainable, cumulative.
  byPhase () {
    const out = []
    let prev = null
    for (let k = 0; k < this.phases.phases.length; k++) {
      const have = this.reach(k, prev)
      const added = [...have.keys()].filter(i => !prev?.has(i))
      out.push({ phase: this.phases.phases[k].id, total: have.size, added })
      prev = have
    }
    return out
  }

  // Classification of every item in the registry.
  classify () {
    const have = this.reach()
    const firstPhase = new Map()
    for (const p of this.byPhase()) for (const i of p.added) firstPhase.set(i, p.phase)
    const items = this.mc.itemsArray.map(i => {
      const r = have.get(i.name)
      const status = r ? 'obtainable' : CREATIVE_ONLY.test(i.name) ? 'creative-only' : 'unreachable'
      return { id: i.name, name: i.displayName, status, firstPhase: firstPhase.get(i.name) || null, via: r?.via || null, renewable: r ? this.isRenewable(i.name, have) : false }
    })
    const count = s => items.filter(x => x.status === s).length
    return { version: this.version, items, counts: { obtainable: count('obtainable'), creativeOnly: count('creative-only'), unreachable: count('unreachable'), total: items.length } }
  }

  // An item is renewable in this preset when its first source is renewable: the One Block regenerates
  // forever, mobs respawn from it, plants grow, and recipes from renewable inputs stay renewable.
  isRenewable (item, have = this.reach(), seen = new Set()) {
    const r = have.get(item)
    if (!r) return false
    if (seen.has(item)) return false
    seen.add(item)
    const v = r.via
    if (['oneblock-block', 'oneblock-chest', 'mob', 'growth', 'animal', 'barter', 'trade', 'fishing'].includes(v.kind)) return true
    if (v.kind === 'process') return this.processes.find(p => p.id === v.process)?.renewable !== false
    if (v.kind === 'mine') return this.isRenewable(v.block, have, seen)
    if (v.kind === 'recipe') return v.inputs.every(i => this.isRenewable(i, have, seen))
    return false
  }

  // The chain of steps that first makes an item obtainable, as a tree (depth-limited).
  explain (item, have = this.reach(), depth = 0, seen = new Set()) {
    item = bare(item)
    const r = have.get(item)
    if (!r) return { item, obtainable: false }
    if (depth > 12 || seen.has(item)) return { item, obtainable: true, via: r.via, truncated: true }
    seen.add(item)
    const node = { item, obtainable: true, via: r.via }
    const deps = []
    if (r.via.kind === 'recipe') deps.push(...r.via.inputs)
    if (r.via.kind === 'mine' && r.via.block !== item) deps.push(r.via.block)
    if (r.via.tools) { const t = r.via.tools.find(x => have.has(x)); if (t) deps.push(t) }
    if (deps.length) node.needs = [...new Set(deps)].map(d => this.explain(d, have, depth + 1, new Set(seen)))
    return node
  }

  // Strongly connected components of the recipe graph (item → ingredient). Cycles are normal
  // (iron ingot ↔ iron block); a cycle is closed (a deadlock) when none of its items has any way in
  // from outside the cycle.
  cycles () {
    const edges = new Map()
    for (const [out, list] of this.recipesFor) for (const r of list) for (const i of r.in) for (const a of i.any) { if (!edges.has(out)) edges.set(out, new Set()); edges.get(out).add(a) }
    let idx = 0; const index = new Map(); const low = new Map(); const stack = []; const on = new Set(); const sccs = []
    const strong = (v) => {
      index.set(v, idx); low.set(v, idx); idx++; stack.push(v); on.add(v)
      for (const w of edges.get(v) || []) {
        if (!index.has(w)) { strong(w); low.set(v, Math.min(low.get(v), low.get(w))) } else if (on.has(w)) low.set(v, Math.min(low.get(v), index.get(w)))
      }
      if (low.get(v) === index.get(v)) { const c = []; let w; do { w = stack.pop(); on.delete(w); c.push(w) } while (w !== v); if (c.length > 1 || edges.get(v)?.has(v)) sccs.push(c) }
    }
    for (const v of edges.keys()) if (!index.has(v)) strong(v)
    const have = this.reach()
    return sccs.map(c => {
      const set = new Set(c)
      const entry = c.some(i => have.has(i))
      const external = c.some(i => (this.recipesFor.get(i) || []).some(r => r.in.every(x => x.any.some(a => !set.has(a)))) || this.data.blockDrops[i])
      return { items: c.sort(), reachable: entry, closed: !entry && !external }
    })
  }

  // Phase requirements must be satisfiable with what earlier phases provide; otherwise the world
  // would deadlock waiting for an item nobody can make.
  checkProgression () {
    const problems = []
    let prev = null
    for (let k = 0; k < this.phases.phases.length; k++) {
      const ph = this.phases.phases[k]
      for (const req of ph.requires || []) {
        const m = /minecraft\.crafted:minecraft\.([a-z0-9_]+)/.exec(req.stat)
        if (m && !(prev?.has(m[1]))) problems.push({ phase: ph.id, requires: m[1], problem: 'not obtainable before this phase' })
      }
      // Every phase needs wood and a way to stay fed.
      const have = this.reach(k, prev)
      if (![...have.keys()].some(i => /_log$|_stem$/.test(i))) problems.push({ phase: ph.id, problem: 'no wood' })
      if (!this.mc.foodsArray.some(f => have.has(f.name))) problems.push({ phase: ph.id, problem: 'no food' })
      prev = have
    }
    return problems
  }

  // Encyclopedia entry for one item.
  entry (item) {
    item = bare(item)
    const it = this.mc.itemsByName[item]
    if (!it) return null
    const have = this.reach()
    const cls = this.classifyOne(item, have)
    const sources = []
    for (const [b, drops] of Object.entries(this.data.blockDrops)) for (const d of drops) if (d.item === item) sources.push({ kind: 'block', block: b, cond: d.cond, tools: this.harvestTools[b] || null })
    for (const [m, drops] of Object.entries(this.data.entityDrops)) for (const d of drops) if (d.item === item) sources.push({ kind: 'mob', mob: m })
    for (const r of this.recipesFor.get(item) || []) sources.push({ kind: 'recipe', recipe: r.id, station: r.station, count: r.count, inputs: r.in.map(i => ({ n: i.n, any: i.any.slice(0, 6) })) })
    for (const p of this.processes) if (p.out.map(bare).includes(item)) sources.push({ kind: p.kind, process: p.id, note: p.note })
    const phaseSources = this.phases.phases.filter(ph => Object.keys(ph.blocks).map(bare).includes(item) || (ph.chest || []).some(([c]) => bare(c) === item)).map(ph => ph.id)
    return {
      id: item, name: it.displayName, stackSize: it.stackSize, isBlock: this.blockItem.has(item), food: !!this.mc.foodsByName?.[item],
      ...cls, oneBlockPhases: phaseSources, sources: sources.slice(0, 40), uses: [...(this.usesOf.get(item) || [])].slice(0, 60), howTo: this.explain(item, have)
    }
  }

  classifyOne (item, have = this.reach()) {
    const r = have.get(item)
    return { status: r ? 'obtainable' : CREATIVE_ONLY.test(item) ? 'creative-only' : 'unreachable', renewable: r ? this.isRenewable(item, have) : false, via: r?.via || null }
  }

  search (q, limit = 40) {
    q = String(q || '').toLowerCase()
    return this.mc.itemsArray.filter(i => i.name.includes(q) || i.displayName.toLowerCase().includes(q)).slice(0, limit).map(i => ({ id: i.name, name: i.displayName }))
  }
}

let shared = null
export function harvest () { return (shared ||= new InfiniteHarvest()) }
