import { test } from 'node:test'
import assert from 'node:assert/strict'
import { AccountManager, memoryKeychain, authOptionsFor } from '../src/accounts.js'
import { JsonStore } from '../src/util/store.js'
import { tmpDir } from './helpers.js'

// Fake prismarine-auth Authflow: exercises the manager logic without contacting Microsoft.
function fakeAuthflow (profiles) {
  return class {
    constructor (user, cacheFactory, opts, codeCb) { this.user = user; this.cache = cacheFactory({ cacheName: 'mca', username: user }); this.codeCb = codeCb; this.opts = opts }
    async getMinecraftJavaToken () {
      const cached = await this.cache.getCached()
      if (!cached.token) {
        await this.codeCb({ user_code: 'ABCD-1234', verification_uri: 'https://www.microsoft.com/link', expires_in: 900 })
        await this.cache.setCached({ token: 'tok-' + this.user, profile: profiles.shift() })
      }
      const c = await this.cache.getCached()
      return { token: c.token, profile: c.profile, entitlements: { items: [{ name: 'product_minecraft' }, { name: 'game_minecraft' }] } }
    }
  }
}

const cfg = () => ({ mode: 'azure', azureClientId: '11111111-2222-3333-4444-555555555555' })

test('device-code sign-in, Keychain token storage, duplicate prevention', async () => {
  const keychain = memoryKeychain()
  const events = []
  const profiles = [{ id: 'uuid-1', name: 'AsherMC', skins: [{ state: 'ACTIVE', url: 'https://textures.minecraft.net/x' }] }, { id: 'uuid-1', name: 'AsherMC' }]
  const m = new AccountManager({ store: new JsonStore(tmpDir()), keychain, events: (n, d) => events.push([n, d]), getAuthConfig: cfg, AuthflowImpl: fakeAuthflow(profiles) })
  const a = await m.add({ label: 'Asher' })
  assert.equal(a.name, 'AsherMC'); assert.equal(a.uuid, 'uuid-1'); assert.equal(a.entitlementVerified, true)
  assert.ok(events.some(([n, d]) => n === 'account.deviceCode' && d.userCode === 'ABCD-1234'))
  assert.ok([...keychain._map.keys()].every(k => k.startsWith(`zmf.auth.${a.id}.`)), 'tokens live in the Keychain only')
  const stored = JSON.stringify(m.store.read('accounts', []))
  assert.ok(!stored.includes('tok-'), 'no token in the JSON store')
  await assert.rejects(m.add({}), /already added/)
  assert.equal(m.list().length, 1)
  assert.ok(![...keychain._map.keys()].some(k => !k.includes(a.id)), 'rejected duplicate leaves no tokens')
})

test('expired sessions are detected without prompting', async () => {
  const keychain = memoryKeychain()
  const m = new AccountManager({ store: new JsonStore(tmpDir()), keychain, events: () => {}, getAuthConfig: cfg, AuthflowImpl: fakeAuthflow([{ id: 'u2', name: 'Kai' }]) })
  const a = await m.add({})
  await keychain.delete(`zmf.auth.${a.id}.mca`)
  const v = await m.verify(a.id)
  assert.equal(v.status, 'expired')
  assert.throws(() => m.connectionAuthOptions(a.id), /expired/)
})

test('azure mode needs a client ID; the upstream mode is explicit', () => {
  assert.throws(() => authOptionsFor({ mode: 'azure', azureClientId: '' }), /client ID/)
  assert.deepEqual(authOptionsFor(cfg()), { flow: 'msal', authTitle: '11111111-2222-3333-4444-555555555555' })
  assert.equal(authOptionsFor({ mode: 'live' }).flow, 'live')
})
