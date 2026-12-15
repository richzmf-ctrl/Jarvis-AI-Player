// Wardrobe RPCs: designs from prompts, sewing, saved outfits, syncing outfits to AI and human
// players, and the clothing shop. Results are what the server reports; nothing is marked worn,
// sewn, delivered or paid for until the server shows it.
import { loadAges, loadCurrencies } from '../content/index.js'
import { garmentCatalog } from './wardrobe.js'
import { readPromptRules, parseModelDesign, makeDesign, designMessages, DESIGN_GRAMMAR, paletteFor, tiersFor, tailoring } from './tailor.js'
import { sewDesign, wearKeys, wornBy, handTo, garmentKey } from './skills.js'
import { garmentsFromItems, walletFromInventory, zmfData } from '../oneblock/items.js'
import { SLOTS } from './book.js'

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))

export function ageInfo (e) {
  const ages = loadAges()
  const a = ages.ages.get(e.oneblock.state.age || 'paleolithic') || ages.ages.get('paleolithic')
  return { id: a.id, name: a.name, tech: a.tech ?? 0, year: a.dates?.end ?? null, currency: a.currency || null, fictional: !!a.labels?.includes?.('fictional') }
}

// Price of a preset garment in the smallest coin of the current currency (ZMF game balance).
export function priceFor (g, currency) {
  const p = tailoring().pricing
  if (!currency || !(currency.units || []).some(u => u.coin)) return null
  const ingredients = g.recipe ? g.recipe.shape.join('').replace(/ /g, '').length : 6
  return p.labour + ingredients * p.perIngredient + (g.formality || 0) * p.perFormality
}

// Picks coins from an inventory that add up to exactly `minor` (largest first; no change given).
export function coinsFor (items, currencyId, minor) {
  const coins = items.map(it => ({ it, d: zmfData(it) })).filter(x => x.d?.coin && x.d.currency === currencyId).sort((a, b) => b.d.value - a.d.value)
  let rest = minor; const pick = []
  for (const { it, d } of coins) {
    const n = Math.min(it.count, Math.floor(rest / d.value))
    if (n > 0) { pick.push({ item: it, count: n, value: d.value }); rest -= n * d.value }
  }
  return rest === 0 ? pick : null
}

export function wardrobeRpc (e) {
  const book = e.wardrobe
  const save = () => e.store.writeSoon('wardrobe', () => book.toJSON())
  const humans = () => (e.season()?.humans || e.settings.humans || [])
  const onlineBots = () => e.clients.online().filter(c => c.bot?.entity)
  const botByName = name => onlineBots().find(c => c.bot.username === name || e.player(c.playerId)?.characterName === name)
  const anyBot = () => onlineBots()[0]?.bot || null
  const nameOf = c => e.player(c.playerId)?.characterName || c.bot.username
  const keysFor = outfit => Object.fromEntries(Object.entries(outfit.slots).map(([s, ref]) => [s, book.keyFor(ref)]))
  const holderOf = (key, except) => onlineBots().find(c => c.bot.username !== except && c.bot.inventory.items().some(it => garmentKey(it) === key))

  async function withPaused (c, fn) {
    e.agents.get(c.playerId)?.pause()
    try { return await fn() } finally { e.agents.get(c.playerId)?.resume() }
  }

  return {
    'wardrobe.tailoring': () => {
      const age = ageInfo(e)
      const t = tailoring()
      return {
        age, tiers: tiersFor(age.tech).map(id => ({ id, ...t.tiers[id], tool: t.tools[t.tiers[id].tool].name })),
        locked: Object.keys(t.tiers).filter(id => !tiersFor(age.tech).includes(id)).map(id => ({ id, name: t.tiers[id].name, tool: t.tools[t.tiers[id].tool].name, evidence: t.tools[t.tiers[id].tool].evidence })),
        palette: paletteFor(age.tech),
        modelReady: !!e.model?.ready,
        note: 'Age gating of the needle, sewing machine and sewing recipes is enforced by the server. Requiring the tool in the tailor\'s inventory, the dye limits per tier and the period palette are ZMF planner rules.'
      }
    },

    // Reads a prompt into a design. Uses the local model when one is loaded and useModel is not
    // false; otherwise (or if the model's answer fails validation) the keyword reader.
    'wardrobe.design': async ({ prompt, tier, useModel = true, alternateHistory = false }) => {
      if (!prompt || typeof prompt !== 'string') throw new Error('describe the garment')
      const age = ageInfo(e)
      let read = null; let modelNote = null
      if (useModel && e.model?.ready) {
        try {
          const res = await e.scheduler.submit({ agentId: 'tailor', kind: 'design', priority: 1, messages: designMessages(prompt, { ageName: age.name, palette: paletteFor(age.tech).dyes }), grammar: DESIGN_GRAMMAR, maxTokens: 96, temperature: 0.3 })
          read = parseModelDesign(res.text)
          // The keyword reader's colour wins when the prompt names one explicitly.
          const rules = readPromptRules(prompt)
          if (rules.color != null && rules.colourWords.length) read.color = rules.color
        } catch (err) { modelNote = `Local model answer not used (${err.message}); keyword reader used instead.` }
      }
      if (!read) read = readPromptRules(prompt)
      const d = makeDesign({ prompt, read, age, tier, alternateHistory: alternateHistory && !!e.settings.alternateHistory })
      const stored = book.addDesign(d)
      save()
      e.chronicle()?.add({ type: 'wardrobe', text: `Design created: ${stored.name} (${stored.color}, ${stored.tierName})`, source: 'user' })
      return { ...stored, modelNote }
    },
    'wardrobe.designs': () => book.designs,
    'wardrobe.deleteDesign': ({ id }) => { const ok = book.deleteDesign(id); save(); return ok },

    // Sews a design with an AI tailor. Runs in the background; progress arrives as
    // wardrobe.order events and the order record.
    'wardrobe.sew': ({ designId, playerId }) => {
      const d = book.design(designId); if (!d) throw new Error('unknown design')
      const c = playerId ? e.clients.get(playerId) : (botByName('Jasper') || onlineBots()[0])
      if (!c?.bot) throw new Error('no tailor online')
      const order = book.addOrder({ kind: 'sew', designId, tailor: nameOf(c), item: d.name })
      save()
      withPaused(c, () => sewDesign(c.bot, d, { paceMs: e.settings.buildPace === 'slow' ? 4000 : undefined, onStep: s => { book.update(order.id, 'in progress', `${s.kind}${s.color ? ' ' + s.color : ''}`); e.emit('wardrobe.order', book.order(order.id)) } }))
        .then(r => { book.update(order.id, 'done', `server shows ${d.name} ${d.color}`, { result: r }); e.chronicle()?.add({ type: 'wardrobe', text: `${order.tailor} sewed ${d.name}`, source: 'server data' }) })
        .catch(err => { book.update(order.id, 'failed', err.message) })
        .finally(() => { save(); e.emit('wardrobe.order', book.order(order.id)) })
      return order
    },

    'wardrobe.outfits': ({ owner } = {}) => book.outfits.filter(o => !owner || o.owner === owner || o.owner == null),
    'wardrobe.saveOutfit': (o) => { const r = book.saveOutfit(o); save(); return r },
    'wardrobe.deleteOutfit': ({ id }) => { const ok = book.deleteOutfit(id); save(); return ok },

    // What every visible player is wearing, read from the server's equipment data.
    'wardrobe.worn': () => {
      const bot = anyBot(); if (!bot) return { players: {}, note: 'No AI player online to observe equipment.' }
      const out = {}
      for (const c of onlineBots()) out[c.bot.username] = { ai: true, wearing: wornBy(c.bot, c.bot.entity) }
      for (const [name, p] of Object.entries(bot.players)) if (!out[name] && p.entity) out[name] = { ai: false, wearing: wornBy(bot, p.entity) }
      return { players: out, note: 'Humans are shown only while an AI player can see them.' }
    },

    // Applies an outfit to players. AI players put on what they own; garments they lack are handed
    // over by whichever online AI holds them, or become sewing/tailoring orders. Humans receive the
    // garments from an AI courier (vanilla item drop) and put them on themselves.
    'wardrobe.sync': async ({ outfitId, players }) => {
      const o = book.outfit(outfitId); if (!o) throw new Error('unknown outfit')
      const keys = keysFor(o)
      const report = {}
      for (const name of players || []) {
        const c = botByName(name)
        if (c) {
          report[name] = await withPaused(c, async () => {
            let r = await wearKeys(c.bot, keys)
            const handed = []
            for (const slot of [...r.missing]) {
              const h = holderOf(keys[slot], c.bot.username)
              if (!h) continue
              const ok = await withPaused(h, () => handTo(h.bot, c.bot.username, it => garmentKey(it) === keys[slot], 1, { receiver: c.bot }).catch(() => false))
              if (ok) handed.push(slot)
            }
            if (handed.length) { await sleep(500); r = await wearKeys(c.bot, keys) }
            const orders = r.missing.map(slot => {
              const ref = o.slots[slot]
              return book.addOrder(ref.type === 'custom' ? { kind: 'sew', designId: ref.designId, for: name, status: 'open', item: book.design(ref.designId)?.name } : { kind: 'tailor', garmentId: ref.id, for: name, status: 'open', item: ref.id })
            })
            return { ai: true, worn: r.worn, handedOver: handed, missing: r.missing, orders: orders.map(x => x.id), wearing: wornBy(c.bot, c.bot.entity) }
          })
          continue
        }
        // Human player.
        const seenBy = onlineBots().find(b => b.bot.players[name]?.entity)
        if (!seenBy) { report[name] = { ai: false, status: 'not in view', note: 'The human must be online and near an AI player.' }; continue }
        const wearing = wornBy(seenBy.bot, seenBy.bot.players[name].entity)
        const delivered = []; const missing = []; const already = []
        for (const [slot, key] of Object.entries(keys)) {
          if (wearing[slot]?.key === key) { already.push(slot); continue }
          const h = holderOf(key, null)
          if (!h) { missing.push(slot); continue }
          const ok = await withPaused(h, () => handTo(h.bot, name, it => garmentKey(it) === key).catch(() => false))
          ;(ok ? delivered : missing).push(slot)
        }
        report[name] = { ai: false, alreadyWearing: already, delivered, missing, note: delivered.length ? 'Delivered: the server reported the pickup. Put the garments on from your inventory.' : '' }
      }
      save()
      e.chronicle()?.add({ type: 'wardrobe', text: `Outfit "${o.name}" synced to ${(players || []).join(', ')}`, source: 'server data' })
      return report
    },

    // Preset garments of unlocked ages with prices in the current currency and who holds them.
    'wardrobe.shop': () => {
      const age = ageInfo(e)
      const ages = loadAges()
      const unlocked = new Set()
      const track = ages.tracks.find(t => t.id === (e.oneblock.state.trackId || 'history'))
      const idx = track ? track.ages.indexOf(age.id) : 0
      for (const a of (track ? track.ages.slice(0, idx + 1) : ['paleolithic'])) unlocked.add(a)
      const currency = loadCurrencies().byId.get(age.currency)
      const stock = {}
      for (const c of onlineBots()) for (const [k, g] of Object.entries(garmentsFromItems(c.bot.inventory.items()))) (stock[k] ||= []).push({ holder: c.bot.username, count: g.count })
      const items = garmentCatalog().garments.filter(g => g.eras.some(x => unlocked.has(x))).map(g => ({ id: g.id, name: g.name, collection: g.collectionName, slot: g.vanillaSlot, color: '#' + g.rgb.toString(16).padStart(6, '0'), price: priceFor(g, currency), stock: stock[g.id] || [] }))
      const custom = book.designs.map(d => ({ id: book.keyFor({ type: 'custom', designId: d.id }), designId: d.id, name: d.name, slot: d.slot, color: d.color, price: priceFor({ formality: 1 }, currency) == null ? null : priceFor({ formality: 1 }, currency) + d.dyeCrafts.flat().length, stock: stock[book.keyFor({ type: 'custom', designId: d.id })] || [] }))
      return { age, currency: currency ? { id: currency.id, name: currency.name, minor: currency.minor, units: currency.units } : null, items, custom, note: currency?.units?.some(u => u.coin) ? 'Prices are ZMF game balance in the smallest coin; payment is real coin items handed over in game.' : 'No coins exist in this age: trade by barter or gifts in game.' }
    },

    // Buys a garment: the buyer hands over coins, the seller hands over the garment; the trade is
    // recorded only after the server reports both pickups.
    'wardrobe.buy': async ({ key, seller, buyer, priceMinor }) => {
      const age = ageInfo(e)
      const currency = loadCurrencies().byId.get(age.currency)
      if (!currency?.units?.some(u => u.coin)) throw new Error('this age has no coins; trade in game by barter')
      if (!Number.isInteger(priceMinor) || priceMinor <= 0) throw new Error('price must be a positive whole number of minor units')
      const s = botByName(seller); if (!s) throw new Error(`${seller} is not an online AI player`)
      if (!s.bot.inventory.items().some(it => garmentKey(it) === key)) throw new Error(`${seller} does not have that garment`)
      const order = book.addOrder({ kind: 'buy', key, seller, buyer, priceMinor, currency: currency.id, status: 'awaiting payment' })
      save()
      const sellerWallet = () => walletFromInventory(s.bot.inventory.items())[currency.id]?.minor || 0
      const before = sellerWallet()
      const b = botByName(buyer)
      try {
        if (b) {
          const pick = coinsFor(b.bot.inventory.items(), currency.id, priceMinor)
          if (!pick) throw new Error(`${buyer} does not have exact coins for ${priceMinor} ${currency.minor}`)
          for (const p of pick) {
            const ok = await withPaused(b, () => handTo(b.bot, s.bot.username, it => zmfData(it)?.coin === zmfData(p.item)?.coin, p.count, { receiver: s.bot }))
            if (!ok) throw new Error('the seller did not pick up the payment')
          }
        } else {
          // Human buyer: they drop the coins near the seller themselves.
          e.emit('wardrobe.order', book.update(order.id, 'awaiting payment', `${buyer}: drop ${priceMinor} ${currency.minor} near ${seller}`))
        }
        const paid = await (async () => { const t = Date.now(); while (Date.now() - t < (b ? 10000 : 180000)) { if (sellerWallet() - before >= priceMinor) return true; await sleep(250) } return false })()
        if (!paid) throw new Error('payment not received')
        book.update(order.id, 'paid', `server shows ${seller}'s wallet +${sellerWallet() - before}`)
        const delivered = await withPaused(s, () => handTo(s.bot, b ? b.bot.username : buyer, it => garmentKey(it) === key, 1, { receiver: b?.bot }))
        if (!delivered) throw new Error('the buyer did not pick up the garment (coins stay with the seller; settle in game)')
        const trade = e.economy.recordTrade({ seller, buyer, item: key, count: 1, currency: currency.id, priceMinor, verified: true })
        book.update(order.id, 'done', 'both pickups reported by the server', { trade })
        e.store.writeSoon('economy', () => e.economy.toJSON())
        e.chronicle()?.add({ type: 'trade', text: `${buyer} bought ${key} from ${seller} for ${priceMinor} ${currency.minor}`, source: 'server data' })
      } catch (err) { book.update(order.id, 'failed', err.message) }
      save()
      return book.order(order.id)
    },

    'wardrobe.orders': () => book.orders.slice(-100)
  }
}

export { SLOTS }
