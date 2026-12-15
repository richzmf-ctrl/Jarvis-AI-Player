// V0.3.0: migration from a V0.2.0 save (One Block Earth season kept, founders registered in
// LifeDNA), and backup/restore that needs explicit approval and can itself be undone.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { Engine } from '../src/engine.js'
import { tmpDir } from './helpers.js'

function v02DataDir () {
  const dir = tmpDir('zmf-v02-')
  const st = path.join(dir, 'state'); fs.mkdirSync(st, { recursive: true })
  const w = (n, v) => fs.writeFileSync(path.join(st, n + '.json'), JSON.stringify(v))
  w('schema', { version: 2, engine: '0.2.0', history: [] })
  w('settings', { maxClients: 5, humans: ['Zachary'], povProfile: 'BALANCED' })
  w('players', [{ id: 'ply_a', characterName: 'Asher', personality: 'edited by me', traits: { buildingSkill: 9 } }])
  w('seasons', [{ id: 'season_e', name: 'ONE BLOCK EARTH — SEASON 1', preset: 'oneblock-earth-s1', roster: ['ply_a'], humans: ['Zachary'], status: 'running' }])
  w('earth', { placement: 'atlas', ledger: { placed: [['1,2,3', { region: 'gibraltar', block: 'stone', by: 'Asher' }]] } })
  return dir
}

test('V0.2.0 save: backed up, migrated to schema 3, nothing lost, founders registered', () => {
  const dir = v02DataDir()
  const seasonsBefore = fs.readFileSync(path.join(dir, 'state', 'seasons.json'), 'utf8')
  const e = new Engine({ dataDir: dir })
  assert.equal(e.migration.from, 2); assert.equal(e.migration.to, 3)
  assert.ok(fs.existsSync(path.join(e.migration.backup, 'state', 'seasons.json')))
  assert.equal(fs.readFileSync(path.join(dir, 'state', 'seasons.json'), 'utf8'), seasonsBefore)
  assert.equal(e.buildLedger.placed.size, 1)
  assert.equal(e.players[0].personality, 'edited by me')
  assert.equal(e.life.person('Asher').kind, 'founder'); assert.equal(e.life.person('Asher').dna.buildingSkill, 9)
  assert.equal(e.life.person('Zachary').kind, 'human')
  const universe = e.rpc()['season.createOneBlockUniverseS1']({})
  assert.equal(universe.preset, 'oneblock-universe-s1')
  assert.equal(e.seasons.length, 2, 'the Earth season is kept next to the new Universe season')
})

test('backup restore requires explicit approval, backs up the current save first, and reloads', async () => {
  const dir = v02DataDir()
  let reloaded = null
  const e = new Engine({ dataDir: dir, onRestart: async () => { reloaded = new Engine({ dataDir: dir }) } })
  const rpc = e.rpc()
  const b = rpc['backup.create']({ label: 'before-moon' })
  rpc['players.save']({ id: 'ply_a', characterName: 'Asher', personality: 'changed after the backup' })
  let disconnects = 0
  const realDisconnect = e.clients.disconnectAll.bind(e.clients)
  e.clients.disconnectAll = async (...a) => { disconnects++; return realDisconnect(...a) }
  await assert.rejects(rpc['backup.restore']({ name: b.name }), /Approve it explicitly/)
  await assert.rejects(rpc['backup.restore']({ name: 'nope', approve: true, confirmName: 'nope' }), /unknown backup/)
  await assert.rejects(rpc['backup.restore']({ name: b.name, approve: true, confirmName: 'other' }), /confirm the backup name/)
  assert.equal(e.players[0].personality, 'changed after the backup')
  assert.equal(disconnects, 0, 'a refused restore must not disconnect anyone')
  const r = await rpc['backup.restore']({ name: b.name, approve: true, confirmName: b.name })
  assert.equal(r.reloaded, true)
  assert.equal(reloaded.players[0].personality, 'edited by me')
  // The old engine can no longer write over the restored files.
  e.savePlayers()
  assert.equal(new Engine({ dataDir: dir }).players[0].personality, 'edited by me')
  // The pre-restore state is itself a backup.
  const names = rpc['backup.list']().map(x => x.name)
  assert.ok(names.includes(r.safetyBackup))
  assert.ok(rpc['backup.list']().find(x => x.name === r.safetyBackup).parts.includes('state'))
})
