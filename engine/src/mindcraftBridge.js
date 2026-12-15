// Adapter between the ZMF engine and the vendored MindCraft skill library (engine/mindcraft, MIT,
// mindcraft-bots/mindcraft @ a678dd2). MindCraft's skills.js / world.js / mcdata.js / mobs.js / tick.js
// are loaded unmodified; this module supplies what MindCraft's Agent normally attaches to the bot.
//
// prepareBot() reproduces the bot setup of MindCraft's mcdata.initBot() (packet throttle for Paper,
// PartialReadError suppression, plugin loading, float hitbox, tick phases) for a bot that the ZMF
// VirtualClient created with its own Microsoft-authenticated options.
import { createRequire } from 'node:module'
import settingsObj, { setSettings } from '../mindcraft/src/agent/settings.js'
import * as mcdata from '../mindcraft/src/utils/mcdata.js'
import * as skills from '../mindcraft/src/agent/library/skills.js'
import * as world from '../mindcraft/src/agent/library/world.js'
import { startTickPhase } from '../mindcraft/src/utils/tick.js'
import { installRecipeVariants } from './harvest/recipeVariants.js'
const require = createRequire(import.meta.url)
const { pathfinder } = require('mineflayer-pathfinder')
const { plugin: pvp } = require('mineflayer-pvp')
const { plugin: collectblock } = require('mineflayer-collectblock')
const armorManager = require('mineflayer-armor-manager')

export { skills, world, mcdata }

export function configureMindcraft (overrides = {}) {
  setSettings({
    minecraft_version: 'auto',
    auth: 'microsoft',
    block_place_delay: 0,
    bot_view_distance: 6,
    allow_insecure_coding: false, // ZMF: AI-generated code is never executed
    ...overrides
  })
  return settingsObj
}

// MindCraft "modes" are its reflex toggles. ZMF owns reflexes (src/agent/reflexes.js) but skills.js
// consults modes; 'cheat' (commands such as /tp and /setblock) is permanently off.
export class ModesShim {
  constructor () { this.on = new Set(['item_collecting', 'torch_placing']); this.paused = new Set() }
  isOn (name) { if (name === 'cheat') return false; return this.on.has(name) && !this.paused.has(name) }
  pause (name) { this.paused.add(name) }
  unpause (name) { this.paused.delete(name) }
  set (name, value) { if (name === 'cheat') return; if (value) this.on.add(name); else this.on.delete(name) }
}

export function prepareBot (bot, { throttleMs = 50 } = {}) {
  bot.modes = new ModesShim()
  bot.output = ''
  bot.interrupt_code = false

  startTickPhase(bot, 'early')

  // Paper rate-limits movement packets; keep the last one, never drop it (from MindCraft initBot).
  let last = 0; let pending = null
  const originalWrite = bot._client.write.bind(bot._client)
  bot._client.write = function (name, data) {
    if (name === 'position' || name === 'position_look' || name === 'look') {
      const now = Date.now()
      if (now - last < throttleMs) {
        if (!pending) {
          pending = setTimeout(() => { pending = null; last = Date.now(); originalWrite(name, data) }, throttleMs - (now - last))
        }
        return
      }
      last = now
      if (pending) { clearTimeout(pending); pending = null }
    }
    return originalWrite(name, data)
  }

  // A packet the protocol library cannot fully parse must not take the bot down (from MindCraft initBot).
  const originalEmit = bot._client.emit.bind(bot._client)
  bot._client.emit = function (event, ...args) {
    if (event === 'error' && args[0] && String(args[0]?.message || args[0]).includes('PartialReadError')) {
      bot.emit('zmf:parseWarning', String(args[0]?.message || args[0]).slice(0, 160))
      return true
    }
    return originalEmit(event, ...args)
  }

  bot.loadPlugin(pathfinder)
  bot.loadPlugin(pvp)
  bot.loadPlugin(collectblock)
  bot.loadPlugin(armorManager)
  installRecipeVariants(bot) // minecraft-data lacks some tag combinations (see harvest/recipeVariants.js)
  startTickPhase(bot, 'late')

  const matchServerHitbox = () => {
    if (!bot.physics) return
    bot.physics.playerHalfWidth = Math.fround(0.6) / 2
    bot.physics.playerHeight = Math.fround(1.8)
  }
  bot.once('login', matchServerHitbox)
  bot.once('spawn', matchServerHitbox)
  bot.once('login', () => mcdata.useVersion(bot.version))
  return bot
}

// Run a MindCraft skill with MindCraft's interrupt semantics and collect what it logged.
export async function runSkill (bot, fn, args, { signal } = {}) {
  bot.output = ''
  bot.interrupt_code = false
  const onAbort = () => { bot.interrupt_code = true; try { bot.pathfinder?.stop() } catch {} try { bot.pvp?.stop() } catch {} try { bot.stopDigging?.() } catch {} bot.clearControlStates?.() }
  signal?.addEventListener('abort', onAbort, { once: true })
  try {
    const result = await fn(bot, ...args)
    return { ok: result !== false, result, output: bot.output.trim(), interrupted: !!bot.interrupt_code }
  } catch (e) {
    return { ok: false, error: e.message, output: bot.output.trim(), interrupted: !!bot.interrupt_code }
  } finally {
    signal?.removeEventListener('abort', onAbort)
    bot.interrupt_code = false
  }
}
