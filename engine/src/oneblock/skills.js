// One Block Earth skills for AI players. Every step is an ordinary client action (dig, place, click,
// equip, chat) that the server validates. Shared services (job board, farms registry, civilization)
// are reached through c.services, which the engine provides.
import { createRequire } from 'node:module'
import { skills } from '../mindcraftBridge.js'
import { loadPhases, readJSON, loadCurrencies } from '../content/index.js'
import { craftCustom, garmentsFromItems, zmfData } from './items.js'
import { makePlan } from '../build/planner.js'
import { PlanExecutor, verifyProduction } from '../build/executor.js'
import { chooseOutfit, garmentCatalog } from '../wardrobe/wardrobe.js'
const require = createRequire(import.meta.url)
const { Vec3 } = require('vec3')

const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const source = () => { const s = loadPhases().source; return new Vec3(s.x, s.y, s.z) }
const SLOT_DEST = { head: 'head', chest: 'torso', legs: 'legs', feet: 'feet' }

async function waitFor (fn, ms) { const t = Date.now(); while (Date.now() - t < ms) { const v = fn(); if (v) return v; await sleep(100) } return null }

// Breaks the regenerating block `times` times. Chests are emptied instead of broken. Stops when hurt,
// hungry or interrupted.
export async function mineOneBlock (c, times, signal) {
  const bot = c.bot
  const S = source()
  if (bot.entity.position.distanceTo(S.offset(0.5, 1, 0.5)) > 4.5) {
    const ok = await skills.goToPosition(bot, S.x, S.y + 1, S.z, 1)
    if (!ok) { skills.log(bot, 'I cannot reach the One Block.'); return false }
  }
  let broken = 0
  for (let i = 0; i < times; i++) {
    if (signal?.aborted) break
    if (bot.health < 8 || bot.food < 6) { skills.log(bot, 'Stopping: I need to heal or eat first.'); break }
    const blk = bot.blockAt(S)
    if (!blk || blk.name === 'air') { await sleep(500); continue }
    if (blk.name === 'chest') {
      const box = await bot.openContainer(blk)
      for (const it of box.containerItems()) { try { await box.withdraw(it.type, null, it.count, it.nbt) } catch {} }
      box.close()
      skills.log(bot, 'Emptied a One Block chest.')
    }
    const tool = bot.pathfinder?.bestHarvestTool?.(bot.blockAt(S))
    if (tool) await bot.equip(tool, 'hand').catch(() => {})
    try { await bot.dig(bot.blockAt(S), true) } catch (e) { skills.log(bot, `Could not break the block: ${e.message}`); break }
    broken++
    await waitFor(() => { const b = bot.blockAt(S); return b && b.name !== 'air' }, 3000)
    await sleep(400) // drops land on top (the server's drop catcher returns falling items)
  }
  skills.log(bot, `Broke the One Block ${broken} times.`)
  return broken > 0
}

function farmDesign (id) {
  const f = readJSON('farms/farms.json').farms.find(x => x.id === id)
  if (!f) throw new Error(`unknown farm design ${id}`)
  return f
}

// Builds a farm design at x y z from the bot's own inventory, then checks its output.
export async function buildFarm (c, design, x, y, z, signal) {
  const bot = c.bot
  const farm = farmDesign(design)
  const origin = { x, y, z }
  const solidAt = (bx, by, bz) => { const b = bot.blockAt(new Vec3(bx, by, bz)); return !!b && b.boundingBox === 'block' }
  const existing = (bx, by, bz) => bot.blockAt(new Vec3(bx, by, bz))?.name
  const plan = makePlan(farm.layout, origin, { isSolidAt: solidAt, existing })
  if (plan.unsupported.length) { skills.log(bot, `${farm.name}: ${plan.unsupported.length} blocks would float here; pick a spot next to existing blocks.`); return false }
  const missing = Object.entries(plan.materials).filter(([it, n]) => bot.inventory.count(bot.registry.itemsByName[it.replace('minecraft:', '')].id) < n)
  if (missing.length) {
    const text = missing.map(([it, n]) => `${n} ${it.replace('minecraft:', '')}`).join(', ')
    skills.log(bot, `${farm.name}: I need ${text} first.`)
    c.services?.resourcesMissing?.(c.name, Object.fromEntries(missing))
    return false
  }
  const ex = new PlanExecutor(bot, { pace: () => c.services?.buildPace?.() ?? 0 })
  const res = await ex.run(plan)
  const record = c.services?.farms?.record?.({ id: `${design}@${x},${y},${z}`, design, origin, builtBy: c.name, done: res.done, stats: res.stats })
  if (!res.done) { skills.log(bot, `${farm.name}: build stopped (${res.stopReason || res.failed?.[0]?.result}).`); return false }
  if (farm.output?.cell) {
    const cell = { x: x + farm.output.cell[0], y: y + farm.output.cell[1], z: z + farm.output.cell[2] }
    const v = await verifyProduction(bot, { cell, block: farm.output.block, timeoutMs: 15000 })
    c.services?.farms?.verified?.(record?.id, v)
    skills.log(bot, v.operational ? `${farm.name} built and producing.` : `${farm.name} built but no output yet (${v.observed}).`)
    return v.operational
  }
  skills.log(bot, `${farm.name} built. It counts as operational once its first harvest is observed.`)
  return true
}

// Wears the best owned garments for the occasion.
export async function dressFor (c, occasion, temperature) {
  const bot = c.bot
  const items = bot.inventory.slots.filter(Boolean)
  const owned = garmentsFromItems(items)
  if (!Object.keys(owned).length) { skills.log(bot, 'I have no clothes to change into.'); return false }
  const era = c.services?.era?.() || null
  const { outfit } = chooseOutfit(owned, { occasion, temperature, era })
  let n = 0
  for (const [slot, g] of Object.entries(outfit)) {
    const it = bot.inventory.slots.find(i => i && zmfData(i)?.garment === g.id)
    if (!it || !SLOT_DEST[slot]) continue
    try { await bot.equip(it, SLOT_DEST[slot]); n++ } catch {}
  }
  skills.log(bot, `Dressed for ${occasion}: ${Object.values(outfit).map(g => g.name).join(', ')}.`)
  return n > 0
}

async function nearTable (c) {
  const bot = c.bot
  const t = bot.findBlock({ matching: bot.registry.blocksByName.crafting_table.id, maxDistance: 32 })
  if (!t) { skills.log(bot, 'I need a crafting table nearby.'); return null }
  if (bot.entity.position.distanceTo(t.position) > 4) await skills.goToPosition(bot, t.position.x, t.position.y, t.position.z, 2)
  return bot.blockAt(t.position)
}

// Tailors a garment from the catalog. The server refuses it if its age is still locked.
export async function tailorGarment (c, garmentId) {
  const g = garmentCatalog().garments.find(x => x.id === garmentId)
  if (!g) { skills.log(c.bot, `There is no garment called ${garmentId}.`); return false }
  const table = await nearTable(c); if (!table) return false
  try {
    const made = await craftCustom(c.bot, g.recipe, table)
    skills.log(c.bot, `Tailored ${g.name}.`)
    return !!made
  } catch (e) { skills.log(c.bot, `Could not tailor ${g.name}: ${e.message}.`); return false }
}

// Mints coins from metal nuggets and the currency's stamp. The server only allows currencies of
// ages the civilization has reached.
export async function mintCoins (c, currencyId, unitId, times) {
  const cur = loadCurrencies()
  const currency = cur.byId.get(currencyId)
  const unit = currency?.units.find(u => u.id === unitId)
  if (!unit?.coin && !unit?.nuggets) { skills.log(c.bot, `${currencyId} ${unitId} is not a coin that can be minted.`); return false }
  const table = await nearTable(c); if (!table) return false
  const shape = cur.mintShapes.byCount[String(unit.nuggets)]
  let made = 0
  for (let i = 0; i < times; i++) {
    try { await craftCustom(c.bot, { shape, key: { S: currency.stamp, N: unit.item } }, table); made++ } catch (e) { skills.log(c.bot, `Minting stopped: ${e.message}.`); break }
  }
  if (made) c.services?.minted?.(c.name, currencyId, unit.value * made)
  skills.log(c.bot, `Minted ${made} ${unit.name}.`)
  return made > 0
}

export async function claimJob (c, jobId) {
  const jb = c.services?.jobs
  if (!jb) return false
  try { const j = jb.claim(jobId, c.name); skills.log(c.bot, `Claimed job: ${j.title}.`); return true } catch (e) { skills.log(c.bot, `Cannot claim ${jobId}: ${e.message}`); return false }
}

export async function finishJob (c, jobId) {
  const jb = c.services?.jobs
  if (!jb) return false
  const j = jb.get(jobId)
  const evidence = {}
  if (j.verify.type === 'inventory' && j.item) evidence.inventoryCount = c.bot.inventory.count(c.bot.registry.itemsByName[j.item.replace('minecraft:', '')]?.id)
  if (j.verify.type === 'block' && j.verify.at) evidence.blockAt = c.bot.blockAt(new Vec3(j.verify.at.x, j.verify.at.y, j.verify.at.z))?.name
  if (j.verify.type === 'farm') evidence.farmOperational = !!c.services?.farms?.isOperational?.(j.verify.farm)
  const r = jb.complete(jobId, c.name, evidence)
  skills.log(c.bot, r.ok ? `Job done: ${j.title}.` : `Not done yet: ${r.reason}.`)
  if (r.ok) c.services?.jobDone?.(c.name, j)
  return r.ok
}

export async function castVote (c, candidate, reason) {
  const civ = c.services?.civ
  const e = civ?.elections.find(x => x.status === 'open')
  if (!e) { skills.log(c.bot, 'There is no open election.'); return false }
  try { civ.vote(e.id, c.name, candidate, reason); skills.log(c.bot, `Voted for ${candidate}.`); return true } catch (err) { skills.log(c.bot, err.message); return false }
}

export async function answerHousehold (c, proposalId, accept) {
  const life = c.services?.life
  if (!life) { skills.log(c.bot, 'Households are not available.'); return false }
  try { const pr = life.answer(proposalId, c.name, accept); skills.log(c.bot, accept ? (pr.status === 'formed' ? `We are now ${pr.name || 'a household'}.` : 'I accepted the household proposal.') : 'I declined the household proposal.'); return true } catch (err) { skills.log(c.bot, err.message); return false }
}

export function farmDesignIds () { return readJSON('farms/farms.json').farms.map(f => f.id) }
