// TailorCraft: turns a clothing prompt into a garment design that an AI tailor can sew with
// ordinary survival crafting on the server:
//   1. craft a vanilla leather garment (helmet / tunic / trousers / boots),
//   2. dye it in one or two vanilla dye crafts,
//   3. sew it (ZMF datapack recipe: garment + thread), which keeps the colour, removes the armour
//      value and marks it as a ZMF custom garment.
// The colour a dye craft produces is computed with the same formula the 26.4 server uses
// (checked against server results in engine/test/tailor.test.js), so the design states the exact
// colour the tailor will get, not an approximation.
//
// A prompt is read by the local model when one is loaded (grammar-constrained JSON, then
// validated here) or by a deterministic keyword reader otherwise. Either way the output is only a
// design: what is made is decided by the server.
import { readJSON } from '../content/index.js'

let cfg = null
export const tailoring = () => (cfg ||= readJSON('wardrobe/tailoring.json'))

// Dye colours as the 26.4 server applies them (measured with single-dye crafts on a real server).
export const DYES = {
  white: 0xF9FFFE, orange: 0xF9801D, magenta: 0xC74EBD, light_blue: 0x3AB3DA, yellow: 0xFED83D, lime: 0x80C71F,
  pink: 0xF38BAA, gray: 0x474F52, light_gray: 0x9D9D97, cyan: 0x169C9C, purple: 0x8932B8, blue: 0x3C44AA,
  brown: 0x835432, green: 0x5E7C16, red: 0xB02E26, black: 0x1D1D21
}
const rgbOf = c => [(c >> 16) & 255, (c >> 8) & 255, c & 255]
const toInt = ([r, g, b]) => (r << 16) | (g << 8) | b
export const hex = c => '#' + c.toString(16).padStart(6, '0').toUpperCase()

// Vanilla armour dyeing: average the colours (integer division), then rescale so the brightest
// channel matches the average of each colour's brightest channel.
export function mixDyes (base, dyes) {
  const cols = [...(base == null ? [] : [rgbOf(base)]), ...dyes.map(d => { if (DYES[d] == null) throw new Error(`unknown dye ${d}`); return rgbOf(DYES[d]) })]
  if (!dyes.length) return base
  const n = cols.length
  let r = 0; let g = 0; let b = 0; let m = 0
  for (const c of cols) { r += c[0]; g += c[1]; b += c[2]; m += Math.max(...c) }
  const ar = Math.trunc(r / n); const ag = Math.trunc(g / n); const ab = Math.trunc(b / n)
  const f = m / n; const f1 = Math.max(ar, ag, ab)
  return toInt([ar, ag, ab].map(x => Math.trunc(x * f / f1)))
}

// CIE Lab distance (D65), used to pick the closest reachable colour.
function lab (c) {
  const [r, g, b] = rgbOf(c).map(v => { v /= 255; return v > 0.04045 ? ((v + 0.055) / 1.055) ** 2.4 : v / 12.92 })
  const x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047; const y = r * 0.2126 + g * 0.7152 + b * 0.0722; const z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883
  const f = t => t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16 / 116
  return [116 * f(y) - 16, 500 * (f(x) - f(y)), 200 * (f(y) - f(z))]
}
const labCache = new Map()
const labOf = c => { let v = labCache.get(c); if (!v) { v = lab(c); if (labCache.size > 50000) labCache.clear(); labCache.set(c, v) } return v }
export function colorDistance (a, b) { const p = labOf(a); const q = labOf(b); return Math.hypot(p[0] - q[0], p[1] - q[1], p[2] - q[2]) }

function * multisets (items, k, start = 0, acc = []) {
  if (acc.length) yield acc
  if (acc.length === k) return
  for (let i = start; i < items.length; i++) yield * multisets(items, k, i, [...acc, items[i]])
}

// Finds dye crafts (each a list of dyes) that bring an undyed garment closest to `target`.
export function planDyes (target, { palette = Object.keys(DYES), maxDyesPerCraft = 3, maxDyeCrafts = 1, keep = 12 } = {}) {
  let best = [{ crafts: [], rgb: null, d: Infinity }]
  let frontier = [{ crafts: [], rgb: null }]
  for (let step = 0; step < maxDyeCrafts; step++) {
    const next = []
    for (const s of frontier) {
      for (const dyes of multisets(palette, maxDyesPerCraft)) {
        const rgb = mixDyes(s.rgb, dyes)
        next.push({ crafts: [...s.crafts, [...dyes]], rgb, d: colorDistance(rgb, target) })
      }
    }
    next.sort((a, b) => a.d - b.d || a.crafts.flat().length - b.crafts.flat().length)
    frontier = next.slice(0, keep)
    best = [...best, ...frontier].sort((a, b) => a.d - b.d || a.crafts.flat().length - b.crafts.flat().length)
  }
  const top = best[0]
  return { crafts: top.crafts, rgb: top.rgb, distance: Math.round(top.d * 10) / 10 }
}

export function paletteFor (tech) {
  const p = tailoring().palettes.filter(x => x.minTech <= tech).at(-1)
  return p || tailoring().palettes[0]
}

// Which sewing tiers the civilization has unlocked (the server gates the tool recipes by age).
export function tiersFor (tech) {
  const t = tailoring()
  return Object.entries(t.tiers).filter(([, tier]) => (t.tools[tier.tool]?.unlock.minTech ?? 0) <= tech).map(([id]) => id)
}

// --- reading a prompt ---------------------------------------------------------------------
const NAMED = {
  black: 0x1D1D21, white: 0xF9FFFE, ivory: 0xFFFFF0, cream: 0xF3E5C0, red: 0xB02E26, crimson: 0x9E1B32, scarlet: 0xFF2400, maroon: 0x800000,
  burgundy: 0x800020, wine: 0x722F37, pink: 0xF38BAA, rose: 0xE8A0B4, orange: 0xF9801D, rust: 0xB7410E, amber: 0xFFBF00, gold: 0xD4AF37,
  golden: 0xD4AF37, yellow: 0xFED83D, mustard: 0xE1AD01, olive: 0x708238, green: 0x5E7C16, emerald: 0x50C878, lime: 0x80C71F, forest: 0x228B22,
  sage: 0x9CAF88, teal: 0x008080, turquoise: 0x40E0D0, cyan: 0x169C9C, blue: 0x3C44AA, navy: 0x1F2A55, royal: 0x4169E1, sky: 0x87CEEB,
  azure: 0x3AB3DA, indigo: 0x3F2A7A, purple: 0x8932B8, violet: 0x7F3FBF, lavender: 0xB57EDC, mauve: 0x915F9A, magenta: 0xC74EBD,
  plum: 0x8E4585, brown: 0x835432, chocolate: 0x5C3317, tan: 0xC8A27A, beige: 0xD8C8A8, khaki: 0xBDB76B, camel: 0xC19A6B, gray: 0x808080,
  grey: 0x808080, charcoal: 0x36454F, silver: 0xC0C0C0, slate: 0x5A6878, ochre: 0xCC7722, sand: 0xD2B48C
}
const SLOT_WORDS = {
  head: ['hat', 'hood', 'cap', 'bonnet', 'helmet', 'crown', 'headscarf', 'turban', 'veil', 'beret', 'top hat', 'tricorne', 'bowler', 'headband', 'cowl'],
  chest: ['coat', 'tunic', 'shirt', 'dress', 'gown', 'jacket', 'robe', 'cloak', 'vest', 'waistcoat', 'doublet', 'tailcoat', 'blouse', 'toga', 'frock', 'sweater', 'hoodie', 'cardigan', 'kimono', 'sari', 'poncho', 'uniform', 't-shirt', 'tshirt', 'tee', 'blazer', 'suit', 'chiton', 'tabard', 'spacesuit', 'space suit'],
  legs: ['trousers', 'pants', 'skirt', 'breeches', 'leggings', 'kilt', 'jeans', 'shorts', 'hose', 'loincloth', 'petticoat', 'slacks', 'crinoline', 'hoop skirt'],
  feet: ['boots', 'shoes', 'sandals', 'slippers', 'moccasins', 'clogs', 'sneakers', 'trainers', 'heels', 'loafers']
}
const has = (text, w) => new RegExp(`(^|[^a-z])${w.replace(/[-\s]/g, '[-\\s]?')}([^a-z]|$)`).test(text)

export function readPromptRules (prompt) {
  const text = String(prompt || '').toLowerCase()
  let slot = null; let style = null
  for (const [s, words] of Object.entries(SLOT_WORDS)) for (const w of words) if (!slot && has(text, w)) { slot = s; style = w }
  const colours = Object.keys(NAMED).filter(c => has(text, c))
  const hexMatch = text.match(/#([0-9a-f]{6})\b/)
  // "dark"/"light" shift the named colour.
  let color = hexMatch ? parseInt(hexMatch[1], 16) : (colours.length ? NAMED[colours[0]] : null)
  if (color != null && /\bdark\b|\bdeep\b/.test(text)) color = toInt(rgbOf(color).map(v => Math.round(v * 0.6)))
  if (color != null && /\blight\b|\bpale\b|\bpastel\b/.test(text)) color = toInt(rgbOf(color).map(v => Math.round(v + (255 - v) * 0.45)))
  return { slot, style, color, colourWords: colours, reader: 'rules' }
}

// Grammar for the local model: a JSON object with exactly these fields.
export const DESIGN_GRAMMAR = String.raw`root ::= "{" ws "\"name\":" ws str "," ws "\"slot\":" ws slot "," ws "\"style\":" ws str "," ws "\"color\":" ws hexstr ws "}"
slot ::= "\"head\"" | "\"chest\"" | "\"legs\"" | "\"feet\""
hexstr ::= "\"#" hx hx hx hx hx hx "\""
hx ::= [0-9A-Fa-f]
str ::= "\"" [A-Za-z0-9 ,.'-]{1,40} "\""
ws ::= [ ]?`

export function designMessages (prompt, { ageName, palette }) {
  return [
    { role: 'system', content: `You are a tailor in the ${ageName}. Turn the customer's request into one garment. Reply with JSON only: name (a short garment name), slot (head, chest, legs or feet), style (the garment type), color (hex). Period dyes available: ${palette.join(', ')}.` },
    { role: 'user', content: String(prompt).slice(0, 300) }
  ]
}

export function parseModelDesign (text) {
  let o
  try { o = JSON.parse(text) } catch { throw new Error('the model did not return a design') }
  if (!['head', 'chest', 'legs', 'feet'].includes(o.slot)) throw new Error('invalid slot')
  if (!/^#[0-9A-Fa-f]{6}$/.test(o.color)) throw new Error('invalid colour')
  const clean = s => String(s || '').replace(/[^A-Za-z0-9 ,.'-]/g, '').slice(0, 40).trim()
  return { name: clean(o.name), slot: o.slot, style: clean(o.style), color: parseInt(o.color.slice(1), 16), reader: 'model' }
}

export function anachronismsFor (prompt, year) {
  const text = String(prompt || '').toLowerCase()
  if (year == null) return []
  return tailoring().anachronisms.filter(a => a.year > year && a.words.some(w => has(text, w))).map(a => ({ words: a.words, from: a.year, note: a.note }))
}

const title = s => s.replace(/\b\w/g, c => c.toUpperCase())
function colourName (c) {
  let best = null; let d = Infinity
  for (const [n, v] of Object.entries(NAMED)) { const x = colorDistance(c, v); if (x < d) { d = x; best = n } }
  return best
}

// Builds a validated design. `read` is the result of readPromptRules or parseModelDesign.
// age: { id, name, tech, year } of the civilization's current age.
export function makeDesign ({ prompt, read, age, tier = null, alternateHistory = false, id }) {
  const t = tailoring()
  const unlocked = tiersFor(age.tech)
  if (!unlocked.length) throw new Error('sewing is not available in this age yet')
  const useTier = tier && unlocked.includes(tier) ? tier : unlocked.at(-1)
  if (tier && !unlocked.includes(tier)) throw new Error(`${t.tiers[tier].name} is not available until ${t.tools[t.tiers[tier].tool].name} is invented`)
  const slot = read.slot || 'chest'
  const anach = anachronismsFor(prompt, age.year)
  if (anach.length && !alternateHistory) {
    const e = new Error(`${anach.map(a => a.words[0]).join(', ')} did not exist yet in the ${age.name} (${anach[0].note})`)
    e.code = 'EANACHRONISM'; e.anachronisms = anach; throw e
  }
  const tierCfg = t.tiers[useTier]
  const palette = paletteFor(age.tech)
  const target = read.color ?? DYES.brown
  const plan = planDyes(target, { palette: palette.dyes, maxDyesPerCraft: tierCfg.maxDyesPerCraft, maxDyeCrafts: tierCfg.maxDyeCrafts })
  const base = t.bases[slot]
  const dyeCount = {}
  for (const c of plan.crafts) for (const d of c) dyeCount[d + '_dye'] = (dyeCount[d + '_dye'] || 0) + 1
  const style = read.style || { head: 'hood', chest: 'tunic', legs: 'trousers', feet: 'boots' }[slot]
  const name = (read.name && read.name.length > 2) ? read.name : title(`${colourName(plan.rgb)} ${style}`)
  return {
    id: id || `d${Date.now().toString(36)}`,
    name,
    prompt: String(prompt || '').slice(0, 300),
    reader: read.reader,
    slot,
    style,
    baseItem: base.item,
    age: { id: age.id, name: age.name },
    tier: useTier,
    tierName: tierCfg.name,
    tool: t.tools[tierCfg.tool].name,
    target: hex(target),
    rgb: plan.rgb,
    color: hex(plan.rgb),
    distance: plan.distance,
    dyeCrafts: plan.crafts,
    palette: { dyes: palette.dyes, note: palette.note, certainty: palette.certainty },
    materials: { leather: base.leather, string: 1, ...dyeCount },
    steps: [
      { kind: 'craft', what: base.item, note: `${base.leather} leather at a crafting table` },
      ...plan.crafts.map((dyes, i) => ({ kind: 'dye', dyes, expect: hex(mixDyes(i === 0 ? null : plan.crafts.slice(0, i).reduce((c, d) => mixDyes(c, d), null), dyes)) })),
      { kind: 'sew', what: 'garment + string', note: `${tierCfg.name} (${t.tools[tierCfg.tool].name})` }
    ],
    secondsPerStep: tierCfg.secondsPerStep,
    anachronisms: anach,
    note: plan.distance > 12 ? `Closest colour the period dyes allow (ΔE ${plan.distance}).` : ''
  }
}

// Does a server item match a design? Custom garments carry zmf.garment = "custom", the slot, and
// the dyed colour the server applied.
export function itemMatchesDesign (zmf, dyedColor, design) {
  return zmf?.garment === 'custom' && zmf.slot === design.slot && dyedColor === design.rgb
}
