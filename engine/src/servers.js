// Server Manager: profiles for existing Minecraft servers plus live status probing.
// The engine never controls the hosting provider: it does not start, restart or keep alive
// Aternos/exaroton servers, and it refuses to connect until the user has confirmed that the
// server owner and the host permit autonomous players.
import dns from 'node:dns/promises'
import net from 'node:net'
import { createRequire } from 'node:module'
import { assess } from './compat.js'
import { newId } from './util/ids.js'
const require = createRequire(import.meta.url)
const mc = require('minecraft-protocol')

export const HOSTING_NOTES = {
  aternos: 'Aternos: start the server from the Aternos panel yourself. ZMF never starts it and never generates activity to stop it shutting down. Aternos restricts automated players; check its rules before connecting.',
  exaroton: 'exaroton: start the server from the exaroton panel. ZMF does not use the exaroton API.',
  self: 'Self-hosted: make sure online-mode=true so players authenticate with Microsoft.',
  dedicated: 'Dedicated/private host: confirm the host allows several connections from one network address.',
  other: 'Check the hosting provider\'s rules on automated players.'
}

export function guessHosting (address) {
  const a = String(address || '').toLowerCase()
  if (a.endsWith('.aternos.me') || a.endsWith('.aternos.org')) return 'aternos'
  if (a.endsWith('.exaroton.me')) return 'exaroton'
  if (net.isIP(a) || a === 'localhost') return 'self'
  return 'other'
}

export function defaultServerProfile (input = {}) {
  return {
    id: input.id || newId('srv_'),
    name: input.name || 'Minecraft Server',
    address: String(input.address || '').trim(),
    port: input.port ? Number(input.port) : null, // null = SRV lookup, then 25565
    edition: 'java',
    expectedVersion: input.expectedVersion || '26.4',
    serverType: input.serverType || 'paper',
    hosting: input.hosting || guessHosting(input.address),
    rules: input.rules || '',
    modNotes: input.modNotes || '',
    roster: Array.isArray(input.roster) ? input.roster : [],
    seasonId: input.seasonId || null,
    permission: {
      ownerApproved: !!input.permission?.ownerApproved,
      hostAllowsBots: !!input.permission?.hostAllowsBots,
      pvpAllowed: !!input.permission?.pvpAllowed,
      confirmedAt: input.permission?.confirmedAt || null
    },
    // RCON is optional and only for servers the user administers. The password lives in the keychain
    // under rconKeyFor(id), never in this profile.
    rcon: {
      enabled: !!input.rcon?.enabled,
      host: input.rcon?.host ? String(input.rcon.host).trim() : null, // null = the server address
      port: input.rcon?.port ? Number(input.rcon.port) : 25575,
      administrator: !!input.rcon?.administrator // the user confirms they administer this server
    },
    lastStatus: input.lastStatus || null,
    createdAt: input.createdAt || Date.now()
  }
}

export const rconKeyFor = serverId => `zmf.auth.rcon.${serverId}` // the iOS Keychain bridge only accepts zmf.auth.* keys

export function permissionProblem (profile) {
  if (!profile.permission?.ownerApproved) return 'Confirm that the server owner allows autonomous AI players.'
  if (!profile.permission?.hostAllowsBots) return 'Confirm that the hosting provider\'s rules allow automated players.'
  return null
}

export async function resolveEndpoint (address, port) {
  const out = { host: address, port: port || 25565, srv: null }
  if (port || net.isIP(address) || address === 'localhost') return out
  try {
    const records = await dns.resolveSrv('_minecraft._tcp.' + address)
    if (records?.length) {
      records.sort((a, b) => a.priority - b.priority || b.weight - a.weight)
      out.host = records[0].name; out.port = records[0].port; out.srv = records[0]
    }
  } catch { /* no SRV record: use the name directly */ }
  return out
}

function textOf (desc) {
  if (desc == null) return ''
  if (typeof desc === 'string') return desc
  let s = desc.text || ''
  if (Array.isArray(desc.extra)) s += desc.extra.map(textOf).join('')
  return s
}

export function detectSoftware (versionName = '') {
  const n = versionName.toLowerCase()
  for (const k of ['paper', 'purpur', 'folia', 'spigot', 'bukkit', 'fabric', 'neoforge', 'forge', 'velocity', 'bungeecord', 'waterfall']) if (n.includes(k)) return k
  return 'vanilla-or-unknown'
}

// Status ping: returns everything the Servers screen and Launch Season pre-flight need.
export async function probeServer (profile, { timeoutMs = 8000 } = {}) {
  const started = Date.now()
  const endpoint = await resolveEndpoint(profile.address, profile.port)
  try {
    const res = await mc.ping({ host: endpoint.host, port: endpoint.port, closeTimeout: timeoutMs, noPongTimeout: 3000 })
    const protocol = res?.version?.protocol
    const versionName = res?.version?.name
    const motd = textOf(res?.description)
    const looksOffline = protocol < 0 || /offline|sleeping|starting/i.test(versionName || '') ||
      (profile.hosting === 'aternos' && /offline/i.test(motd))
    const compat = looksOffline ? assess({ protocol: -1, versionName }) : assess({ protocol, versionName })
    return {
      t: Date.now(),
      online: !looksOffline,
      endpoint,
      latencyMs: res.latency ?? (Date.now() - started),
      versionName,
      protocol,
      software: detectSoftware(versionName),
      motd,
      players: { online: res?.players?.online ?? null, max: res?.players?.max ?? null, sample: (res?.players?.sample || []).map(p => p.name) },
      enforcesSecureChat: res?.enforcesSecureChat ?? null,
      modded: !!(res?.forgeData || res?.modinfo),
      compat
    }
  } catch (e) {
    return { t: Date.now(), online: false, endpoint, error: e.message, compat: assess({ protocol: -1 }) }
  }
}
