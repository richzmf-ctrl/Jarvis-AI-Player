// Microsoft Account Manager.
//
// * Sign-in uses the OAuth 2.0 device authorization grant through prismarine-auth: the app shows a
//   code, the user signs in on Microsoft's own page (microsoft.com/link) in Safari. The app never sees
//   or stores a Microsoft password.
// * Every token prismarine-auth caches (MSA, Xbox Live, Minecraft services) is stored in the iOS
//   Keychain through the host bridge (keychain.get / keychain.set / keychain.delete). Nothing secret is
//   written to the engine's JSON store, and nothing is bundled in the IPA.
// * Java Edition ownership is verified from the Minecraft services entitlement and profile endpoints.
//   An account without a Java profile is rejected; fake or cracked accounts are not supported.
import { createRequire } from 'node:module'
import { newId } from './util/ids.js'
import { logger } from './util/log.js'
const require = createRequire(import.meta.url)
const { Authflow, Titles } = require('prismarine-auth')

const log = logger('accounts')
const CACHE_NAMES = ['msal', 'live', 'sisu', 'xbl', 'mca']

// Auth modes the user can choose in Settings → Microsoft sign-in.
//  azure : the user's own Azure App Registration client ID, approved by Microsoft/Mojang for the
//          Minecraft services API. This is the registration Microsoft documents for third-party apps.
//  live  : the client registration prismarine-auth/mineflayer/MindCraft use by default. Offered so the
//          app behaves like upstream MindCraft; the user must decide whether it is acceptable for them.
export function authOptionsFor (config = {}) {
  if (config.mode === 'live') {
    return { flow: 'live', authTitle: Titles.MinecraftNintendoSwitch, deviceType: 'Nintendo' }
  }
  const clientId = String(config.azureClientId || '').trim()
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(clientId)) {
    const e = new Error('Set your Azure App Registration client ID in Settings → Microsoft sign-in (or choose the upstream MindCraft sign-in mode).')
    e.code = 'EAUTHCONFIG'
    throw e
  }
  return { flow: 'msal', authTitle: clientId }
}

// prismarine-auth cache backed by the iOS Keychain. One Keychain item per account and cache name.
export class KeychainCache {
  constructor (keychain, key) { this.keychain = keychain; this.key = key; this.cache = undefined }
  async getCached () {
    if (this.cache === undefined) {
      const raw = await this.keychain.get(this.key)
      try { this.cache = raw ? JSON.parse(raw) : {} } catch { this.cache = {} }
    }
    return this.cache
  }
  async setCached (value) { this.cache = value; await this.keychain.set(this.key, JSON.stringify(value)) }
  async setCachedPartial (value) { await this.setCached({ ...(await this.getCached()), ...value }) }
  async reset () { this.cache = {}; await this.keychain.delete(this.key); return {} }
}

// Keychain access through the bridge, or an in-memory map (tests, desktop development).
export function bridgeKeychain (bridge) {
  return {
    get: key => bridge.request('keychain.get', { key }).then(r => r?.value ?? null),
    set: (key, value) => bridge.request('keychain.set', { key, value }),
    delete: key => bridge.request('keychain.delete', { key })
  }
}
export function memoryKeychain () {
  const m = new Map()
  return { get: async k => m.get(k) ?? null, set: async (k, v) => { m.set(k, v) }, delete: async k => { m.delete(k) }, _map: m }
}

export class AccountManager {
  constructor ({ store, keychain, events, getAuthConfig, AuthflowImpl = Authflow }) {
    this.store = store
    this.keychain = keychain
    this.events = events // (name, data) => void
    this.getAuthConfig = getAuthConfig
    this.Authflow = AuthflowImpl
    this.accounts = store.read('accounts', [])
    this.pendingSignIns = new Map()
  }

  save () { this.store.write('accounts', this.accounts) }
  list () { return this.accounts.map(a => ({ ...a })) }
  get (id) { return this.accounts.find(a => a.id === id) || null }

  cacheFactory (accountId) {
    return ({ cacheName }) => new KeychainCache(this.keychain, `zmf.auth.${accountId}.${cacheName}`)
  }

  // Options handed to mineflayer/node-minecraft-protocol when this account connects.
  connectionAuthOptions (accountId, { onMsaCode } = {}) {
    const acct = this.get(accountId)
    if (!acct) throw new Error('unknown account ' + accountId)
    if (acct.status !== 'active') throw new Error(`account ${acct.name || acct.id} is ${acct.status}; re-authenticate it in Microsoft Accounts`)
    return {
      auth: 'microsoft',
      username: accountId, // cache key only; the Minecraft name comes from the verified profile
      profilesFolder: this.cacheFactory(accountId),
      onMsaCode: onMsaCode || (() => { throw new Error('session expired: re-authenticate this account') }),
      ...authOptionsFor({ ...this.getAuthConfig(), mode: acct.authMode })
    }
  }

  _authflow (accountId, mode, codeCallback) {
    const opts = authOptionsFor({ ...this.getAuthConfig(), mode })
    return new this.Authflow(accountId, this.cacheFactory(accountId), opts, codeCallback)
  }

  async _fetchJavaIdentity (flow) {
    const res = await flow.getMinecraftJavaToken({ fetchProfile: true, fetchEntitlements: true })
    const profile = res?.profile
    if (!profile || profile.error || !profile.id || !profile.name) {
      const e = new Error('This Microsoft account has no Minecraft: Java Edition profile. Buy Java Edition and set a profile name first.')
      e.code = 'ENOJAVA'; throw e
    }
    const items = (res?.entitlements?.items || []).map(i => i.name)
    const owns = items.length === 0 ? null : items.some(n => /^(game_minecraft|product_minecraft)$/.test(n))
    if (owns === false) {
      const e = new Error('Minecraft services report no Java Edition entitlement for this account.')
      e.code = 'ENOJAVA'; throw e
    }
    const skin = (profile.skins || []).find(s => s.state === 'ACTIVE') || profile.skins?.[0]
    const cape = (profile.capes || []).find(c => c.state === 'ACTIVE')
    return {
      uuid: profile.id,
      name: profile.name,
      skinUrl: skin?.url || null,
      skinVariant: skin?.variant || null,
      capeUrl: cape?.url || null,
      entitlements: items,
      entitlementVerified: owns === true
    }
  }

  async _purgeTokens (accountId) {
    for (const n of CACHE_NAMES) await this.keychain.delete(`zmf.auth.${accountId}.${n}`).catch(() => {})
  }

  // Interactive sign-in. Emits account.deviceCode for the UI, resolves with the verified account.
  async add ({ label, mode } = {}) {
    if (this.accounts.length >= 16) throw new Error('account limit reached')
    const id = newId('acct_')
    const authMode = mode === 'live' ? 'live' : 'azure'
    const flow = this._authflow(id, authMode, code => {
      this.events('account.deviceCode', {
        accountId: id,
        userCode: code.user_code || code.userCode,
        verificationUri: code.verification_uri || code.verificationUri,
        expiresIn: code.expires_in || code.expiresIn,
        message: code.message
      })
    })
    this.pendingSignIns.set(id, true)
    this.events('account.signInStarted', { accountId: id })
    try {
      const identity = await this._fetchJavaIdentity(flow)
      const dup = this.accounts.find(a => a.uuid === identity.uuid)
      if (dup) {
        await this._purgeTokens(id)
        const e = new Error(`${identity.name} is already added (${dup.label || dup.name}). Each AI player needs a different Minecraft account.`)
        e.code = 'EDUPLICATE'; throw e
      }
      const acct = { id, label: label || identity.name, authMode, status: 'active', addedAt: Date.now(), lastVerifiedAt: Date.now(), assignedPlayerId: null, ...identity }
      this.accounts.push(acct)
      this.save()
      log.info(`added account ${acct.name} (${acct.uuid})`)
      this.events('account.added', acct)
      return acct
    } catch (e) {
      if (e.code !== 'EDUPLICATE') await this._purgeTokens(id)
      this.events('account.signInFailed', { accountId: id, error: e.message })
      throw e
    } finally {
      this.pendingSignIns.delete(id)
    }
  }

  // Non-interactive check: refreshes tokens if possible, never prompts. Marks expired sessions.
  async verify (id) {
    const acct = this.get(id)
    if (!acct) throw new Error('unknown account')
    let needsCode = false
    const flow = this._authflow(id, acct.authMode, () => { needsCode = true; throw new Error('interactive sign-in required') })
    try {
      const identity = await this._fetchJavaIdentity(flow)
      if (identity.uuid !== acct.uuid) throw new Error('the cached session belongs to a different Minecraft profile')
      Object.assign(acct, identity, { status: 'active', lastVerifiedAt: Date.now(), lastError: null })
    } catch (e) {
      acct.status = needsCode ? 'expired' : 'error'
      acct.lastError = e.message
    }
    this.save()
    this.events('account.updated', acct)
    return { ...acct }
  }

  // Interactive re-authentication of an existing account (same profile required).
  async reauthenticate (id) {
    const acct = this.get(id)
    if (!acct) throw new Error('unknown account')
    await this._purgeTokens(id)
    const flow = this._authflow(id, acct.authMode, code => this.events('account.deviceCode', {
      accountId: id, userCode: code.user_code, verificationUri: code.verification_uri, expiresIn: code.expires_in, message: code.message
    }))
    const identity = await this._fetchJavaIdentity(flow)
    if (identity.uuid !== acct.uuid) {
      await this._purgeTokens(id)
      throw new Error(`Signed in as ${identity.name}, but this slot belongs to ${acct.name}. Add it as a new account instead.`)
    }
    Object.assign(acct, identity, { status: 'active', lastVerifiedAt: Date.now(), lastError: null })
    this.save(); this.events('account.updated', acct)
    return { ...acct }
  }

  async remove (id) {
    const i = this.accounts.findIndex(a => a.id === id)
    if (i < 0) return false
    await this._purgeTokens(id)
    const [acct] = this.accounts.splice(i, 1)
    this.save(); this.events('account.removed', { id })
    log.info(`removed account ${acct.name}`)
    return true
  }

  assign (accountId, playerId) {
    for (const a of this.accounts) if (a.assignedPlayerId === playerId) a.assignedPlayerId = null
    const acct = this.get(accountId)
    if (acct) acct.assignedPlayerId = playerId
    this.save()
    return acct
  }
}
