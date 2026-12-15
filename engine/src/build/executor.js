// Executes a construction plan with a real mineflayer bot in survival mode. Every action uses an
// item from the bot's own inventory and is confirmed by the server's block update; nothing is
// assumed. Stops (and reports why) when a material is missing, so ResourceIQ can schedule
// gathering instead of the builder inventing blocks.
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const { Vec3 } = require('vec3')

const bare = s => String(s).replace(/^minecraft:/, '')
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
const FACES = [new Vec3(0, -1, 0), new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1), new Vec3(0, 1, 0)]
const isSolid = b => b && b.boundingBox === 'block' && !/water|lava/.test(b.name)
// Right-clicking these opens a screen or toggles them instead of placing against them; vanilla
// players sneak to place a block on their side, so the builder does the same.
const INTERACTIVE = /crafting_table|chest|barrel|furnace|smoker|_door|_trapdoor|_button|lever|anvil|enchanting_table|_bed$|shulker_box|fence_gate|loom|cartography_table|smithing_table|grindstone|stonecutter|brewing_stand|hopper|dispenser|dropper|note_block|repeater|comparator|beacon|bell|lectern|cake|_sign$|crafter|decorated_pot|jukebox|chiseled_bookshelf|daylight_detector/
const CROP_SEEDS = /^(wheat_seeds|beetroot_seeds|carrot|potato|melon_seeds|pumpkin_seeds|torchflower_seeds|pitcher_pod)$/
export const needsSneak = b => !!b && INTERACTIVE.test(b.name)

async function waitFor (fn, ms = 3000) { const t = Date.now(); while (Date.now() - t < ms) { const v = fn(); if (v) return v; await sleep(50) } return null }

// Pathfinding for builders: walk only on what exists, never dig, never spend blocks on scaffolding.
export function builderMovements (bot) {
  const { Movements } = require('mineflayer-pathfinder')
  const m = new Movements(bot)
  m.canDig = false
  m.scafoldingBlocks = []
  m.allow1by1towers = false
  m.allowParkour = false
  m.maxDropDown = 2
  return m
}

export class PlanExecutor {
  // pace(): milliseconds to wait after each block placed so a build can be watched, or null while
  // construction is paused (0×). Read before every action so speed changes apply mid-build.
  constructor (bot, { reach = 4.2, log = () => {}, pace = () => 0 } = {}) {
    this.bot = bot; this.reach = reach; this.log = log; this.pace = pace
    this.stats = { placed: 0, poured: 0, tilled: 0, planted: 0, consumed: {} }
    if (bot.pathfinder) bot.pathfinder.setMovements(builderMovements(bot))
  }

  countItem (name) { const it = this.bot.registry.itemsByName[bare(name)]; return it ? this.bot.inventory.count(it.id) : 0 }
  findItem (pred) { return this.bot.inventory.items().find(pred) }

  // Body cells (feet and head) of a standing position.
  static bodyKeys (p) { const x = Math.floor(p.x); const y = Math.floor(p.y); const z = Math.floor(p.z); return [`${x},${y},${z}`, `${x},${y + 1},${z}`] }

  // Moves within reach of pos without standing in any cell of `avoid` (the cell being filled, or a
  // fluid channel): the server refuses to place a block inside the player.
  async approach (pos, avoid = []) {
    const bot = this.bot
    const blocked = new Set([`${pos.x},${pos.y},${pos.z}`, ...avoid.map(c => `${c.x},${c.y},${c.z}`)])
    const clear = p => !PlanExecutor.bodyKeys(p).some(k => blocked.has(k))
    // The goal is tested at block centres; the bot may stop off-centre, so the final check allows
    // half a block of slack (the server's own limit is 4.5 blocks plus a margin).
    const inReach = (p, slack = 0) => p.offset(0, 1.62, 0).distanceTo(pos.offset(0.5, 0.5, 0.5)) <= this.reach + slack
    if (inReach(bot.entity.position) && clear(bot.entity.position)) return true
    if (!bot.pathfinder) return false
    const { goals } = require('mineflayer-pathfinder')
    class GoalReachClear extends goals.Goal {
      heuristic (n) { return Math.abs(n.x - pos.x) + Math.abs(n.y - pos.y) + Math.abs(n.z - pos.z) }
      isEnd (n) { const c = new Vec3(n.x + 0.5, n.y, n.z + 0.5); return inReach(c, -0.5) && clear(c) }
    }
    for (let attempt = 0; attempt < 2; attempt++) {
      try { await bot.pathfinder.goto(new GoalReachClear()) } catch (e) { this.lastPathError = e.message; await sleep(500); continue }
      await sleep(150)
      if (inReach(bot.entity.position, 0.6) && clear(bot.entity.position)) return true
    }
    return false
  }

  async equip (name) {
    const it = typeof name === 'function' ? this.findItem(name) : this.findItem(i => i.name === bare(name))
    if (!it) return false
    await this.bot.equip(it, 'hand')
    return true
  }

  unreachable () { return `unreachable@${PlanExecutor.bodyKeys(this.bot.entity.position)[0]}${this.lastPathError ? ' (' + this.lastPathError + ')' : ''}` }

  consumed (item) { this.stats.consumed[item] = (this.stats.consumed[item] || 0) + 1 }

  async place (a) {
    const bot = this.bot
    const target = new Vec3(a.x, a.y, a.z)
    const cur = bot.blockAt(target)
    if (cur && cur.name === bare(a.block)) return 'present'
    if (!(await this.equip(a.item))) return 'missing:' + a.item
    if (!(await this.approach(target))) return this.unreachable()
    for (const f of FACES) {
      const ref = bot.blockAt(target.plus(f))
      if (!isSolid(ref)) continue
      const before = this.countItem(a.item)
      const sneak = needsSneak(ref)
      if (sneak) { bot.setControlState('sneak', true); await sleep(150) }
      try { await bot.placeBlock(ref, f.scaled(-1)) } catch { /* the server's block update decides */ }
      const ok = await waitFor(() => bot.blockAt(target)?.name === bare(a.block), 2500)
      if (sneak) bot.setControlState('sneak', false)
      if (bot.currentWindow) bot.closeWindow(bot.currentWindow)
      if (ok) { if (this.countItem(a.item) < before) this.consumed(a.item); this.stats.placed++; return 'ok' }
    }
    return 'rejected@' + PlanExecutor.bodyKeys(bot.entity.position)[0]
  }

  async pour (a) {
    const bot = this.bot
    const target = new Vec3(a.x, a.y, a.z)
    if (bot.blockAt(target)?.name === a.fluid) return 'present'
    if (!(await this.equip(a.item))) return 'missing:' + a.item
    if (!(await this.approach(target, this.keepClear))) return this.unreachable()
    const below = bot.blockAt(target.offset(0, -1, 0))
    if (!isSolid(below)) return 'no-floor'
    await bot.lookAt(target.offset(0.5, 0.05, 0.5), true)
    bot.activateItem()
    await sleep(100); bot.deactivateItem()
    const ok = await waitFor(() => bot.blockAt(target)?.name === a.fluid, 2500)
    if (ok) { this.consumed(a.item); this.stats.poured++; return 'ok' }
    return 'rejected'
  }

  async till (a) {
    const bot = this.bot
    const target = new Vec3(a.x, a.y, a.z)
    if (bot.blockAt(target)?.name === 'farmland') return 'present'
    if (!(await this.equip(i => /_hoe$/.test(i.name)))) return 'missing:hoe'
    if (!(await this.approach(target))) return this.unreachable()
    await bot.activateBlock(bot.blockAt(target), new Vec3(0, 1, 0))
    const ok = await waitFor(() => bot.blockAt(target)?.name === 'farmland', 2500)
    if (ok) { this.stats.tilled++; return 'ok' }
    return 'rejected'
  }

  async plant (a) {
    const bot = this.bot
    const target = new Vec3(a.x, a.y, a.z)
    if (bot.blockAt(target)?.name !== 'air') return 'present'
    if (!(await this.equip(a.item))) return 'missing:' + a.item
    if (!(await this.approach(target))) return this.unreachable()
    for (let attempt = 0; attempt < 2; attempt++) {
      // Farmland that was trampled back to dirt is tilled again before sowing crops.
      const soilPos = target.offset(0, -1, 0)
      if (CROP_SEEDS.test(bare(a.item)) && bot.blockAt(soilPos)?.name !== 'farmland') {
        const t = await this.till({ x: soilPos.x, y: soilPos.y, z: soilPos.z })
        if (!['ok', 'present'].includes(t)) return 'soil:' + t
        if (!(await this.equip(a.item))) return 'missing:' + a.item
      }
      const before = this.countItem(a.item)
      await bot.activateBlock(bot.blockAt(soilPos), new Vec3(0, 1, 0)).catch(() => {})
      const ok = await waitFor(() => bot.blockAt(target)?.name !== 'air', 2500)
      if (ok) { if (this.countItem(a.item) < before) this.consumed(a.item); this.stats.planted++; return 'ok' }
    }
    return 'rejected@' + PlanExecutor.bodyKeys(bot.entity.position)[0] + ' soil=' + bot.blockAt(target.offset(0, -1, 0))?.name
  }

  // Runs the plan. Returns { done, results, stopReason }.
  async run (plan, { stopOnMissing = true, onProgress = () => {} } = {}) {
    const results = []
    this.keepClear = plan.keepClear || []
    for (let i = 0; i < plan.actions.length; i++) {
      const a = plan.actions[i]
      while (this.pace() === null) await sleep(500)
      const r = await this[a.kind](a)
      const wait = r === 'ok' ? this.pace() : 0
      if (wait) await sleep(wait)
      results.push({ ...a, result: r })
      onProgress({ index: i + 1, total: plan.actions.length, action: a, result: r })
      if (r.startsWith('missing:') && stopOnMissing) return { done: false, results, stopReason: r, stats: this.stats }
    }
    const failed = results.filter(r => !['ok', 'present'].includes(r.result))
    return { done: failed.length === 0, results, failed, stats: this.stats }
  }
}

// Watches a farm's output cell(s) and reports whether it actually produced something. A farm is
// only marked operational after the server shows real output.
export async function verifyProduction (bot, { cell, block, timeoutMs = 15000 }) {
  const p = new Vec3(cell.x, cell.y, cell.z)
  const got = await waitFor(() => bot.blockAt(p)?.name === bare(block), timeoutMs)
  return { operational: !!got, observed: bot.blockAt(p)?.name || 'unknown', at: cell }
}
