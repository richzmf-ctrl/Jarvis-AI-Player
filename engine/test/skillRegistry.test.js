import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { ACTIONS, validateAction, ValidationError, DISABLED_MINDCRAFT_COMMANDS } from '../src/agent/skillRegistry.js'
import { buildDecisionGrammar, parseDecision } from '../src/agent/grammar.js'
import { skills } from '../src/mindcraftBridge.js'
const require = createRequire(import.meta.url)
const registry = require('prismarine-registry')('26.4')

test('every MindCraft-backed action wraps a real skills.js export', () => {
  const src = ACTIONS.filter(a => !a.source).map(a => a.run.toString())
  const used = new Set(src.flatMap(s => [...s.matchAll(/skills\.([a-zA-Z]+)/g)].map(m => m[1])))
  for (const name of used) assert.equal(typeof skills[name], 'function', `skills.${name} missing`)
})

test('validates names against the live 26.4 registry', () => {
  const ok = validateAction({ name: 'collectBlocks', args: { type: 'minecraft:oak_log', num: '5' } }, { registry })
  assert.deepEqual(ok.args, { type: 'oak_log', num: 5 })
  assert.throws(() => validateAction({ name: 'collectBlocks', args: { type: 'unobtainium_ore', num: 1 } }, { registry }), ValidationError)
  assert.throws(() => validateAction({ name: 'craftRecipe', args: { item: 'x; rm -rf', num: 1 } }, { registry }), ValidationError)
})

test('clamps numbers and applies defaults', () => {
  const r = validateAction({ name: 'collectBlocks', args: { type: 'dirt', num: 9999 } }, { registry })
  assert.equal(r.args.num, 64)
  assert.equal(validateAction({ name: 'moveAway', args: {} }, { registry }).args.blocks, 16)
})

test('AI-generated code and cheats are not actions', () => {
  assert.ok(DISABLED_MINDCRAFT_COMMANDS.newAction)
  assert.throws(() => validateAction({ name: 'newAction', args: { prompt: 'x' } }), /disabled/)
  for (const banned of ['tp', 'teleport', 'give', 'setblock', 'gamemode', 'newAction', 'runCommand', 'command', 'cheat']) assert.ok(!ACTIONS.some(a => a.name.toLowerCase() === banned.toLowerCase()), banned)
  assert.ok(!ACTIONS.some(a => /runCommand/.test(a.run.toString())), 'no action runs server commands')
})

test('PvP needs explicit permission', () => {
  assert.throws(() => validateAction({ name: 'attackPlayer', args: { player: 'Kai' } }, { registry, permissions: { pvp: false } }), /PvP is off/)
  assert.equal(validateAction({ name: 'attackPlayer', args: { player: 'Kai' } }, { registry, permissions: { pvp: true } }).args.player, 'Kai')
})

test('decision grammar names every allowed action and excludes PvP when off', () => {
  const g = buildDecisionGrammar({ allow: a => a.requires !== 'pvp' })
  for (const a of ACTIONS.filter(x => x.requires !== 'pvp')) assert.ok(g.includes(`\\"${a.name}\\"`), a.name)
  assert.ok(!g.includes('attackPlayer'))
  assert.ok(g.startsWith('root ::='))
})

test('parseDecision extracts the first JSON object', () => {
  const d = parseDecision('sure! {"thought":"x {y}","say":"","action":{"name":"idle","args":{}}} trailing')
  assert.equal(d.action.name, 'idle')
})
