// ZMF Minecraft version compatibility layer.
//
// A server's version label is never treated as proof. Compatibility is decided from the protocol
// number the server reports in its status response and from the evidence recorded below, and it
// is upgraded to "live-verified" only after this app has actually logged in, completed the
// configuration state and spawned on that server (recordLiveResult).
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const mc = require('minecraft-protocol')
const minecraftData = require('minecraft-data')
const pins = require('../compat/pins.json')

export const PRIMARY_TARGET = { minecraftVersion: '26.4', protocol: 778 }

// Evidence for the primary target. Every entry names a test that runs in CI (see .github/workflows).
export const EVIDENCE_26_4 = [
  { id: 'nmp-java264-reference', suite: 'node-minecraft-protocol test/java264ReferenceTest.js', what: 'Decodes and re-encodes bytes produced by the vanilla 26.4 game codecs (61 packets, 123 item component types, 44 metadata serializers, 128 particles), compiled and interpreted' },
  { id: 'nmp-native264', suite: 'node-minecraft-protocol test/native264Test.js', what: '26.4 entity motion, login compression option, X25519 key exchange and session key derivation' },
  { id: 'nmp-packet-roundtrip', suite: 'node-minecraft-protocol test/packetTest.js (26.4)', what: 'Round-trip of every 26.4 packet definition' },
  { id: 'nmp-loopback-server', suite: 'node-minecraft-protocol test/serverTest.js (26.4)', what: 'Login, configuration and play states against an in-process 26.4 server' },
  { id: 'mineflayer-gameplay26', suite: 'mineflayer test/gameplay26Test.js', what: '26.4 movement, inventory, entity, sign, world clock and respawn handling' },
  { id: 'zmf-loopback-integration', suite: 'engine test/integration.loopback.test.js', what: 'ZMF VirtualClient login, configuration, spawn, chunk decoding, movement and chat against an in-process 26.4 protocol server' }
]

export function supportedVersions () { return mc.supportedVersions.slice() }

export function versionInfoForProtocol (protocol) {
  const list = minecraftData.postNettyVersionsByProtocolVersion?.pc?.[protocol]
  if (!list || list.length === 0) return null
  // Several versions can share one protocol number (1.21.9 / 1.21.10). Prefer one the bundled data
  // fully describes, then a release over a snapshot.
  return list.find(v => v.releaseType === 'release' && hasFullData(v.minecraftVersion)) ||
    list.find(v => hasFullData(v.minecraftVersion)) ||
    list.find(v => v.releaseType === 'release') || list[0]
}

function hasFullData (minecraftVersion) {
  try { return !!minecraftData(minecraftVersion)?.protocol } catch { return false }
}

// Returns { level, clientVersion, label, details[] }.
// level: 'primary'        – the 26.4 target with protocol test evidence (live verification tracked separately)
//        'upstream'       – supported by the Prismarine stack but not the ZMF primary target
//        'unsupported'    – no protocol definition; connecting would fail or corrupt state
//        'offline'        – the server reported itself offline / sleeping (e.g. Aternos)
export function assess ({ protocol, versionName } = {}) {
  const details = []
  if (protocol === undefined || protocol === null || protocol < 0) {
    return { level: 'offline', clientVersion: null, label: 'Server offline or not reporting a protocol', details: [`Reported version: ${versionName ?? 'none'}`] }
  }
  const info = versionInfoForProtocol(protocol)
  if (!info) {
    return { level: 'unsupported', clientVersion: null, label: `Unknown protocol ${protocol}`, details: ['The bundled minecraft-data does not know this protocol number. It is newer or older than anything the engine supports.', `Server label: ${versionName ?? 'none'}`] }
  }
  const v = info.minecraftVersion
  if (versionName && !String(versionName).includes(v)) details.push(`Server label "${versionName}" differs from the protocol's version ${v}; the protocol number is authoritative.`)
  if (!hasFullData(v)) {
    return { level: 'unsupported', clientVersion: null, label: `Minecraft ${v} (protocol ${protocol}) has no protocol definition`, details: details.concat(['minecraft-data lists this version but carries no packet definitions for it, so the client cannot speak it.']) }
  }
  if (protocol === PRIMARY_TARGET.protocol) {
    details.push(`Pinned compatibility stack: mineflayer ${pins.packages.mineflayer.sha.slice(0, 10)}, node-minecraft-protocol ${pins.packages['minecraft-protocol'].sha.slice(0, 10)}, minecraft-data ${pins.packages['minecraft-data'].sha.slice(0, 10)} (unmerged upstream 26.4 PRs).`)
    return { level: 'primary', clientVersion: v, label: `Minecraft ${v} — ZMF primary target`, details, evidence: EVIDENCE_26_4 }
  }
  const supported = mc.supportedVersions.find(s => {
    try { return minecraftData(s)?.version?.version === protocol } catch { return false }
  })
  if (supported) {
    details.push('Supported by the Prismarine stack; not part of the ZMF 26.4 test matrix.')
    return { level: 'upstream', clientVersion: supported, label: `Minecraft ${v} — upstream support`, details }
  }
  return { level: 'unsupported', clientVersion: null, label: `Minecraft ${v} is not in the supported list`, details }
}

// Live verification results per server, persisted by the engine.
export class LiveVerification {
  constructor (store) { this.store = store; this.data = store.read('compat-live', {}) }
  record (serverId, { protocol, stage, ok, error }) {
    const e = this.data[serverId] ||= { history: [] }
    e.history.push({ t: Date.now(), protocol, stage, ok, error: error || null })
    if (e.history.length > 50) e.history.shift()
    if (ok && stage === 'spawned') e.lastSpawnVerified = { t: Date.now(), protocol }
    this.store.write('compat-live', this.data)
  }
  get (serverId) { return this.data[serverId] || null }
}
