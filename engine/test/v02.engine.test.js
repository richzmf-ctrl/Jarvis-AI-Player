// Engine-level tests for V0.2.0: save migration from V0.1.0 and the One Block Earth RPC surface.
// No Minecraft server is involved here (see server/test/oneblock.real.test.mjs for the real one).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { Engine, ENGINE_VERSION } from '../src/engine.js'
import { validateAction } from '../src/agent/skillRegistry.js'
import { tmpDir } from './helpers.js'

function v01DataDir () {
  const dir = tmpDir('zmf-v01-')
  const st = path.join(dir, 'state'); fs.mkdirSync(st, { recursive: true })
  const w = (n, v) => fs.writeFileSync(path.join(st, n + '.json'), JSON.stringify(v))
  w('settings', { maxClients: 5, activeServerId: 'srv_1', humans: ['Zachary'] })
  w('servers', [{ id: 'srv_1', name: 'My SMP', address: 'example.invalid', port: 25565, permission: { ownerApproved: true, hostAllowsBots: true } }])
  w('players', [{ id: 'ply_a', characterName: 'Asher', personality: 'my own edits', accountId: 'acc_1' }])
  w('seasons', [{ id: 'season_1', name: 'LIFESTEAL SMP — SEASON 1', roster: ['ply_a'], status: 'ended' }])
  w('lifesteal', { players: { Asher: { hearts: 12 } } })
  fs.mkdirSync(path.join(dir, 'journals'), { recursive: true })
  fs.writeFileSync(path.join(dir, 'journals', 'season_1.jsonl'), '{"type":"kill"}\n')
  return dir
}

test('V0.1.0 saves are backed up and migrated without losing SMP data', () => {
  const dir = v01DataDir()
  const before = fs.readFileSync(path.join(dir, 'state', 'players.json'), 'utf8')
  const e = new Engine({ dataDir: dir })
  assert.equal(ENGINE_VERSION, '0.2.0')
  assert.equal(e.migration.from, 1)
  assert.equal(e.migration.to, 2)
  assert.ok(fs.existsSync(path.join(e.migration.backup, 'state', 'players.json')))
  assert.equal(fs.readFileSync(path.join(e.migration.backup, 'state', 'players.json'), 'utf8'), before)
  assert.ok(fs.existsSync(path.join(e.migration.backup, 'journals', 'season_1.jsonl')))
  assert.equal(e.player('ply_a').personality, 'my own edits')
  assert.equal(e.servers[0].name, 'My SMP')
  assert.equal(e.seasons[0].preset, 'lifesteal-s1')
  assert.equal(e.settings.povProfile, 'BALANCED')
  // Running again does not migrate or back up twice.
  const again = new Engine({ dataDir: dir })
  assert.equal(again.migration.backup, null)
  assert.equal(fs.readdirSync(path.join(dir, 'backups')).length, 1)
})

test('One Block Earth season preset keeps edited profiles and sets roles and citizens', () => {
  const dir = v01DataDir()
  const e = new Engine({ dataDir: dir })
  const rpc = e.rpc()
  const s = rpc['season.createOneBlockEarthS1']({ serverId: 'srv_1' })
  assert.equal(s.preset, 'oneblock-earth-s1')
  assert.equal(s.roster.length, 5)
  assert.deepEqual(s.humans, ['Zachary'])
  assert.equal(e.player('ply_a').personality, 'my own edits', 'existing Asher profile kept')
  assert.equal(s.roles.Rowan.profession, 'farmer')
  assert.equal(rpc['society.view']().citizens.length, 6)
  // One Block actions are offered only in One Block seasons.
  e.settings.activeSeasonId = s.id
  const perms = e._agentCtx().permissions('ply_a')
  assert.equal(perms.oneblock, true)
  assert.ok(validateAction({ name: 'mineOneBlock', args: { times: 4 } }, { permissions: perms }))
  assert.throws(() => validateAction({ name: 'mineOneBlock', args: {} }, { permissions: { pvp: true } }), /only available/)
  const pop = rpc['population.plan']()
  assert.equal(pop.phases.at(-1).players, 29)
})

test('server broadcasts drive the One Block state and the Chronicle; duplicates are ignored', () => {
  const e = new Engine({ dataDir: tmpDir('zmf-ob-') })
  const s = e.createOneBlockEarthSeason1({})
  e.settings.activeSeasonId = s.id
  s.status = 'running'
  e._onServerText('[One Block] Phase 2 of 14: Woodland. ')
  e._onServerText('[One Block] Phase 2 of 14: Woodland. ') // heard by a second client
  e._onServerText('[Chronos Ages] Civilization has entered: Neolithic Revolution')
  const st = e.rpc()['oneblock.state']()
  assert.equal(st.state.phaseId, 'woodland')
  assert.equal(st.state.age, 'neolithic')
  const entries = e.rpc()['chronicle.list']({})
  assert.equal(entries.length, 2)
  assert.ok(entries.every(x => x.source === 'server message'))
  assert.match(e._seasonContext(s.roster[0]), /ONE BLOCK EARTH/)
})

test('RPC surface: harvest, earth, wardrobe, ages, economy, farms, POV profiles', () => {
  const e = new Engine({ dataDir: tmpDir('zmf-rpc-') })
  const rpc = e.rpc()
  const h = rpc['harvest.summary']()
  assert.equal(h.counts.total, h.counts.obtainable + h.counts.creativeOnly + h.counts.unreachable)
  assert.deepEqual(h.progression, [])
  assert.ok(rpc['harvest.items']({ status: 'unreachable', limit: 5 }).length <= 5)
  assert.equal(rpc['harvest.entry']({ item: 'bread' }).status, 'obtainable')
  const er = rpc['earth.regions']()
  assert.equal(er.regions.length, 10)
  assert.ok(er.regions.every(r => r.blueprint && r.status === 'planned'))
  assert.equal(er.modes.engineering.available, false)
  const bp = rpc['earth.blueprint']({ id: 'paris_ile_de_la_cite', step: 8 })
  assert.equal(bp.samples.length, 2 * (128 / 8) ** 2)
  const tile = rpc['earth.planTile']({ id: 'paris_ile_de_la_cite', tx: 0, tz: 0 })
  assert.ok(tile.blocks >= 256 && Object.keys(tile.shortages).length > 0)
  assert.equal(rpc['earth.milestones']().filter(m => m.reached).length, 0)
  assert.equal(rpc['wardrobe.catalog']().garmentDefinitions, 356)
  assert.ok(rpc['wardrobe.tailorOptions']().length > 0)
  const ages = rpc['ages.timeline']()
  assert.equal(ages.ages.length, 60) // 50 historical + 10 fictional future ages
  assert.equal(rpc['economy.view']().currencies.length, 18)
  assert.equal(rpc['farms.designs']().farms.filter(f => f.status === 'verified-26.4').length, 3)
  const plan = rpc['farms.plan']({ design: 'cobblestone_generator', x: 3, y: 101, z: 0 })
  assert.match(plan.checkedAgainst, /no player online/)
  assert.deepEqual(Object.keys(rpc['pov.profiles']().profiles), ['ECO', 'BALANCED', 'QUALITY', 'CINEMATIC'])
  const job = rpc['jobs.post']({ title: 'Bring 8 cobblestone', kind: 'gather', item: 'cobblestone', count: 8, verify: { type: 'inventory', count: 8 } })
  assert.equal(job.postedBy, 'Zachary')
  assert.equal(rpc['resources.resolve']({ item: 'cobblestone', count: 8, requester: 'Theo' }).steps[0].found, 0)
  assert.equal(rpc['engine.migration']().to, 2)
})

test('POV profile sets the POV rate; Earth placement is locked once blocks are placed', () => {
  const e = new Engine({ dataDir: tmpDir('zmf-pov-') })
  const rpc = e.rpc()
  rpc['settings.set']({ povProfile: 'ECO' })
  assert.equal(e.settings.povHz, 4)
  rpc['settings.set']({ povProfile: 'QUALITY', povHz: 6 })
  assert.equal(e.settings.povHz, 6, 'an explicit rate wins')
  assert.throws(() => rpc['settings.set']({ povProfile: 'ULTRA' }), /unknown POV profile/)
  rpc['settings.set']({ earthPlacement: 'true' })
  assert.equal(e.settings.earthPlacement, 'true')
  e.buildLedger.recordResults('nyc_lower_manhattan', [{ kind: 'place', result: 'ok', x: 1, y: 64, z: 1, block: 'minecraft:dirt' }], 'Asher')
  assert.throws(() => rpc['settings.set']({ earthPlacement: 'atlas' }), /cannot change/)
})

test('One Block Earth state survives an engine restart (ledger, jobs, society, resources, economy, farms)', () => {
  const dir = tmpDir('zmf-persist-')
  const e = new Engine({ dataDir: dir })
  const rpc = e.rpc()
  rpc['season.createOneBlockEarthS1']({})
  e.buildLedger.recordResults('nyc_lower_manhattan', [{ kind: 'place', result: 'ok', x: 1, y: 64, z: 1, block: 'minecraft:dirt' }], 'Theo')
  rpc['earth.survey']({ id: 'nyc_lower_manhattan' })
  const job = rpc['jobs.post']({ title: 'Mine dirt', kind: 'gather', item: 'dirt', count: 3, verify: { type: 'inventory', item: 'dirt', count: 3 } })
  const el = rpc['society.callElection']({ office: 'leader', candidates: ['Asher', 'Kai'] })
  rpc['society.vote']({ electionId: el.id, choice: 'Kai' })
  e.resources.observePlayer('Asher', [{ name: 'dirt', count: 5 }])
  e.farms.push({ id: 'tree_farm@0,0,0', design: 'tree_farm', status: 'operational', operational: true })
  e.saveAll() // what the app does when iOS suspends it
  const again = new Engine({ dataDir: dir })
  assert.equal(again.buildLedger.placed.size, 1)
  assert.ok(again.buildLedger.surveyed.has('nyc_lower_manhattan'))
  assert.equal(again.jobs.get(job.id).title, 'Mine dirt')
  assert.equal(again.civ.elections.find(x => x.id === el.id).ballots.Zachary.ranking[0], 'Kai')
  assert.equal(again.resources.totals().dirt, 5)
  assert.equal(again.farms[0].operational, true)
})
