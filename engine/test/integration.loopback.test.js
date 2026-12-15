// End-to-end engine test against the in-process 26.4 protocol server (test/fixtures/loopbackServer.js).
// Test doubles, clearly separated from production code:
//  * accounts: a fake prismarine-auth Authflow (no Microsoft sign-in is possible in CI);
//  * connection: the loopback server runs offline-mode, so the test bot factory connects offline;
//  * LLM: a scripted backend returning fixed JSON decisions (the real model runs in the iOS host).
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { Engine } from '../src/engine.js'
import { startLoopbackServer, loopbackCreateBot } from './fixtures/loopbackServer.js'
import { tmpDir, wait, until } from './helpers.js'

const CLIENT_ID = '11111111-2222-3333-4444-555555555555'

function fakeAuthflow () {
  let n = 0
  return class {
    constructor (user, cacheFactory, opts, codeCb) { this.cache = cacheFactory({ cacheName: 'mca', username: user }); this.codeCb = codeCb }
    async getMinecraftJavaToken () {
      const c = await this.cache.getCached()
      if (!c.profile) { await this.codeCb({ user_code: 'TEST-CODE', verification_uri: 'https://www.microsoft.com/link' }); n++; await this.cache.setCached({ profile: { id: `00000000-0000-0000-0000-00000000000${n}`, name: `Founder${n}` } }) }
      const d = await this.cache.getCached()
      return { token: 'x', profile: d.profile, entitlements: { items: [{ name: 'game_minecraft' }] } }
    }
  }
}

test('Lifesteal Season 1 on a 26.4 protocol server: launch, five clients, agents, lifesteal, map, POV, kicks', { timeout: 180000 }, async () => {
  const srv = await startLoopbackServer()
  const prompts = []
  let engine
  engine = new Engine({
    dataDir: tmpDir('zmf-e2e-'),
    createBot: loopbackCreateBot(o => engine.accounts.get(o.username).name),
    inferenceBackend: async (req) => {
      prompts.push(req)
      // Only the human-chat prompt gets a chat reply, so the test proves the reply came from that path.
      const isChat = /said in chat: .*are you there/.test(req.messages[req.messages.length - 1].content)
      return { text: JSON.stringify({ thought: 'reply', say: isChat ? 'Hi Zachary, I am here!' : '', action: { name: 'idle', args: {} } }), tokens: 20, ms: 50 }
    }
  })
  try {
    engine.settings.auth = { mode: 'azure', azureClientId: CLIENT_ID }
    engine.settings.loginSpacingMs = 150
    engine.clients.loginSpacingMs = 150
    engine.accounts.Authflow = fakeAuthflow()
    const rpc = engine.rpc()

    // Server Manager: profile, permission, status probe.
    const prof = await rpc['servers.save']({ name: 'Lifesteal SMP S1', address: '127.0.0.1', port: srv.port, permission: { ownerApproved: true, hostAllowsBots: true, pvpAllowed: true } })
    const status = await rpc['servers.probe']({ id: prof.id })
    assert.equal(status.online, true)
    assert.equal(status.protocol, 778)
    assert.equal(status.compat.level, 'primary')
    assert.equal(status.players.max, 10)

    // Roster + five accounts (device-code flow through the fake Authflow).
    const season = await rpc['season.createLifestealS1']({ serverId: prof.id })
    assert.equal(season.roster.length, 5)
    const codes = []
    engine.bridge = { emitEvent: (n, d) => { if (n === 'account.deviceCode') codes.push(d) } }
    for (const playerId of season.roster) {
      const acct = await rpc['accounts.add']({})
      await rpc['accounts.assign']({ accountId: acct.id, playerId })
    }
    assert.equal(codes.length, 5)
    engine.bridge = null

    // Launch Season.
    const launch = await rpc['season.launch']({ seasonId: season.id })
    assert.equal(launch.ok, true, JSON.stringify(launch.steps))
    assert.deepEqual(launch.steps.map(s => s.id), ['permission', 'online', 'version', 'accounts', 'capacity', 'login', 'agents'])
    assert.equal(engine.clients.online().length, 5)
    const names = engine.clients.online().map(c => c.bot.username).sort()
    assert.deepEqual(names, ['Founder1', 'Founder2', 'Founder3', 'Founder4', 'Founder5'])
    assert.equal(engine.agents.size, 5)

    // Independent objectives and positions.
    await rpc['agents.pauseAll']()
    const targets = [[6, 65, 6], [-6, 65, 6], [6, 65, -6], [-6, 65, -6], [12, 65, 0]]
    const runs = season.roster.map((id, i) => rpc['agents.runAction']({ playerId: id, action: { name: 'goToCoordinates', args: { x: targets[i][0], y: targets[i][1], z: targets[i][2], closeness: 1 } } }))
    const results = await Promise.all(runs)
    assert.ok(results.every(r => r.ok), JSON.stringify(results.map(r => r.output || r.error)))
    const snaps = season.roster.map(id => engine.clients.get(id).snapshot())
    for (let i = 0; i < 5; i++) {
      assert.ok(Math.hypot(snaps[i].position.x - targets[i][0], snaps[i].position.z - targets[i][2]) <= 2.5, `player ${i} reached its own target: ${JSON.stringify(snaps[i].position)}`)
    }
    assert.equal(new Set(snaps.map(s => `${Math.round(s.position.x)},${Math.round(s.position.z)}`)).size, 5)
    for (const s of snaps) assert.equal(s.loadedChunks, 9)

    // Conversation: a human speaks, the addressed AI replies through J.A.R.V.I.S. (scripted backend).
    await rpc['model.status']({ ready: true, name: 'scripted-test-backend' })
    const asherId = season.roster[0]
    const asherName = engine.clients.get(asherId).bot.username
    engine.player(asherId).characterName = asherName // address it by in-game name
    await rpc['agents.resume']({ playerId: asherId })
    srv.chatFromHuman('Zachary', `${asherName}, are you there?`)
    await until(() => srv.packetsFrom(asherName, 'chat_message').some(p => /Hi Zachary/.test(p.data.message)), { what: 'AI chat reply', timeout: 15000 })
    assert.ok(prompts.some(p => p.priority === 1 && /are you there/.test(p.messages[1].content)), 'human chat gets priority 1')
    assert.ok(prompts[0].grammar.startsWith('root ::='), 'decisions are grammar-constrained')
    const mem = await rpc['memory.get']({ playerId: asherId })
    assert.ok(mem.conversations.some(c => c.from === 'Zachary'))
    await rpc['agents.pauseAll']()

    // Lifesteal: hearts from the server attribute, kills from the vanilla death message.
    srv.setMaxHealth('Founder1', 22)
    await until(() => engine.lifesteal.p('Founder1').hearts === 11, { what: 'heart attribute' })
    srv.broadcastTranslate('death.attack.player', ['Founder2', 'Founder1'])
    await until(() => engine.lifesteal.p('Founder1').kills === 1, { what: 'kill from death message' })
    assert.equal(engine.lifesteal.p('Founder2').deaths, 1)
    const journal = await rpc['season.journal']({ seasonId: season.id })
    for (const t of ['seasonLaunch', 'playerJoined', 'openingEvent', 'heartGained', 'kill']) assert.ok(journal.some(e => e.type === t), t)
    assert.equal(journal.filter(e => e.type === 'kill').length, 1, 'heard by five clients, recorded once')
    const recap = await rpc['season.recap']({ seasonId: season.id })
    assert.match(recap.text, /1 player kills/)

    // World map from received chunks; POV mesh and camera from the selected client.
    await wait(1200)
    assert.ok(engine.map.tiles.size >= 9)
    const mesh = await rpc['pov.mesh']({ playerId: asherId, radius: 12 })
    assert.ok(mesh.count > 100)
    assert.ok(mesh.palette.some(p => p.name === 'grass_block'))
    const frame = await rpc['pov.frame']({ playerId: asherId })
    assert.ok(Math.abs(frame.camera.y - (engine.clients.get(asherId).bot.entity.position.y + 1.62)) < 0.01)

    // A ban is honoured: no automatic reconnect.
    const kaiId = season.roster[1]
    const kaiName = engine.clients.get(kaiId).bot.username
    srv.kick(kaiName, 'You are banned from this server.')
    await until(() => engine.clients.get(kaiId).state === 'banned', { what: 'banned state' })
    await wait(500)
    assert.equal(engine.clients.get(kaiId).wantConnected, false)

    // Emergency stop tears everything down.
    await rpc['clients.emergencyStop']()
    await until(() => engine.clients.online().length === 0, { what: 'all disconnected' })
    await assert.rejects(rpc['clients.connect']({ playerId: asherId }), /emergency stop/)
  } finally {
    engine.stopFeeds()
    for (const id of [...engine.agents.keys()]) engine.stopAgent(id)
    await engine.clients.disconnectAll().catch(() => {})
    await srv.close()
  }
})
