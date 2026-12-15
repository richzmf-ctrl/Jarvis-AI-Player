// Loads the shared ZMF content packs (ages, wardrobe, currencies, One Block phases, farms...).
// The same JSON files drive the server datapack builder and the engine, so the AI never
// assumes content the server does not have. In the iOS bundle the folder is copied next to
// main.js as ./content; in the repository it lives at ../content.
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const CANDIDATES = [
  process.env.ZMF_CONTENT_DIR,
  path.resolve(here, '../../content'),
  path.resolve(here, '../../../content')
].filter(Boolean)

export function contentDir () {
  for (const c of CANDIDATES) if (fs.existsSync(path.join(c, 'ages', 'tracks.json'))) return c
  throw new Error('ZMF content folder not found (looked in ' + CANDIDATES.join(', ') + ')')
}

const cache = new Map()
export function readJSON (rel) {
  const p = path.join(contentDir(), rel)
  if (!cache.has(p)) cache.set(p, JSON.parse(fs.readFileSync(p, 'utf8')))
  return cache.get(p)
}

export const AGE_PACKS = ['prehistory', 'civilizations', 'medieval', 'early_modern', 'regency', 'modern', 'biblical', 'future']

export function loadAges () {
  const packs = []
  for (const name of AGE_PACKS) {
    const p = path.join(contentDir(), 'ages', name + '.json')
    if (fs.existsSync(p)) packs.push(readJSON(`ages/${name}.json`))
  }
  const ages = new Map()
  for (const pack of packs) {
    for (const a of pack.ages) {
      if (ages.has(a.id)) throw new Error(`duplicate age id ${a.id}`)
      ages.set(a.id, { ...a, pack: pack.pack, layer: pack.layer })
    }
  }
  const { tracks, alternateHistory } = readJSON('ages/tracks.json')
  for (const t of tracks) {
    for (const id of t.ages) if (!ages.has(id)) throw new Error(`track ${t.id} names unknown age ${id}`)
    for (const b of t.branches || []) for (const id of [b.age, b.from, b.rejoin]) if (!ages.has(id)) throw new Error(`track ${t.id} branch names unknown age ${id}`)
  }
  return { packs, ages, tracks, alternateHistory }
}

export const VANILLA_SLOT = {
  headwear: 'head', hair_accessories: 'head', eyewear: 'head',
  undershirt: 'chest', shirt: 'chest', vest: 'chest', jacket: 'chest', coat: 'chest', dress: 'chest',
  trousers: 'legs', skirt: 'legs',
  socks: 'feet', shoes: 'feet'
}
export const SLOT_BASE_ITEM = { head: 'minecraft:leather_helmet', chest: 'minecraft:leather_chestplate', legs: 'minecraft:leather_leggings', feet: 'minecraft:leather_boots' }
export const DYE_RGB = {
  white: 0xF9FFFE, orange: 0xF9801D, magenta: 0xC74EBD, light_blue: 0x3AB3DA, yellow: 0xFED83D, lime: 0x80C71F,
  pink: 0xF38BAA, gray: 0x474F52, light_gray: 0x9D9D97, cyan: 0x169C9C, purple: 0x8932B8, blue: 0x3C44AA,
  brown: 0x835432, green: 0x5E7C16, red: 0xB02E26, black: 0x1D1D21
}
const RECIPE_SHAPES = {
  head: [['AMA', 'A A'], ['AAA', 'AMA']],
  chest: [['A A', 'AMA', 'AAA'], ['AMA', 'A A', 'AAA'], ['A A', 'AAA', 'AMA']],
  legs: [['AMA', 'A A', 'A A'], ['AAA', 'AMA', 'A A'], ['AAA', 'A A', 'AMA']],
  feet: [['A A', 'AMA'], ['M M', 'A A']]
}
export const slug = s => s.toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/[^a-z0-9]+/g, '_').replace(/^_|_$/g, '')

// Expands every garment design into one definition per colour, each with a crafting recipe whose
// ingredient grid is unique among all ZMF garments (checked here) and, by the datapack builder,
// against every vanilla recipe.
export function loadGarments () {
  const { collections } = readJSON('wardrobe/collections.json')
  const garments = []
  const used = new Set()
  for (const c of collections) {
    for (const d of c.garments) {
      const vslot = VANILLA_SLOT[d.slot]
      if (!vslot) throw new Error(`garment ${d.name}: slot ${d.slot} has no vanilla-compatible equivalent`)
      for (const color of d.colors) {
        const main = d.main || `minecraft:${color}_wool`
        const rgb = d.dye ?? DYE_RGB[color]
        if (rgb === undefined) throw new Error(`garment ${d.name}: unknown colour ${color}`)
        let shape = null
        for (const s of RECIPE_SHAPES[vslot]) {
          const sig = s.join('/') + '|' + main + '|' + c.marker
          if (!used.has(sig)) { used.add(sig); shape = s; break }
        }
        if (!shape) throw new Error(`garment ${c.id}/${d.name}/${color}: no free recipe shape left`)
        const colorLabel = d.main ? '' : color.replace('_', ' ')
        garments.push({
          id: `${c.id}.${slug(d.name)}${d.main ? '' : '.' + color}`,
          collection: c.id,
          collectionName: c.name,
          design: slug(d.name),
          name: d.main ? d.name : `${d.name} (${colorLabel})`,
          slot: d.slot,
          vanillaSlot: vslot,
          baseItem: SLOT_BASE_ITEM[vslot],
          color: d.main ? null : color,
          rgb,
          occasions: d.occasions,
          warmth: d.warmth,
          formality: d.formality,
          profession: d.profession || null,
          eras: c.eras,
          certainty: c.certainty,
          recipe: { shape, key: { A: main, M: c.marker } }
        })
      }
    }
  }
  return { collections, garments }
}

export function loadCurrencies () {
  const d = readJSON('economy/currencies.json')
  const byId = new Map(d.currencies.map(c => [c.id, c]))
  const stamps = new Set()
  for (const c of d.currencies) {
    if (c.units.some(u => u.coin)) {
      if (!c.stamp) throw new Error(`currency ${c.id}: coins need a stamp item`)
      if (stamps.has(c.stamp)) throw new Error(`currency ${c.id}: stamp ${c.stamp} is already used by another currency`)
      stamps.add(c.stamp)
    }
    const perNugget = new Map()
    for (const u of c.units) {
      if (!Number.isInteger(u.value) || u.value <= 0) throw new Error(`currency ${c.id}.${u.id}: value must be a positive integer of ${c.minor}`)
      if (!u.coin) continue
      const metal = u.backing || u.item
      const v = u.value / u.nuggets
      if (!Number.isInteger(v)) throw new Error(`currency ${c.id}.${u.id}: value is not a whole number per nugget`)
      if (perNugget.has(metal) && perNugget.get(metal) !== v) throw new Error(`currency ${c.id}: ${metal} is worth ${perNugget.get(metal)} in one coin and ${v} in another`)
      perNugget.set(metal, v)
      if (!d.mintShapes.byCount[String(u.nuggets)]) throw new Error(`currency ${c.id}.${u.id}: no mint shape for ${u.nuggets} nuggets`)
    }
  }
  return { ...d, byId }
}

export function loadPhases () { return readJSON('oneblock/phases.json') }
