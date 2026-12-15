// Lifesteal tracking from server-confirmed data only.
//
// * Hearts of AI players: the max_health attribute the server sends to each AI client
//   (entity_update_attributes). Lifesteal plugins/datapacks change exactly this attribute.
// * Deaths and kills: vanilla death messages (translatable death.* components) received in chat.
// * Eliminations / revivals: kick reasons and server messages, stored with the raw server text.
// Nothing is inferred: if the server did not say it, it is not recorded. Hearts of players that are
// not AI clients are unknown unless the server announces them.
const DEATH_KEY = /^death\./

function flatten (c) {
  if (c == null) return ''
  if (typeof c === 'string') return c
  if (Array.isArray(c)) return c.map(flatten).join('')
  let s = c.text ?? ''
  if (c.translate && !c.text) s = ''
  if (Array.isArray(c.extra)) s += c.extra.map(flatten).join('')
  return s
}

function argName (arg) {
  if (arg == null) return null
  if (typeof arg === 'string') return arg
  if (arg.insertion) return arg.insertion
  const t = flatten(arg)
  return t || arg.text || null
}

// Parse a chat component (as mineflayer's ChatMessage.json) into a death record, or null.
export function parseDeathMessage (json) {
  if (!json || typeof json !== 'object') return null
  const key = json.translate
  if (!key || !DEATH_KEY.test(key)) return null
  const args = json.with || []
  const victim = argName(args[0])
  const killer = args.length > 1 ? argName(args[1]) : null
  const weapon = args.length > 2 ? argName(args[2]) : null
  const byPlayer = /^death\.attack\.(player|arrow|trident|thrown|fireball|sonic_boom|mace_smash|spear)/.test(key) || /\.player$/.test(key)
  return { key, victim, killer, weapon, byPlayer }
}

// The player a server message is about: the roster name mentioned first.
function subjectOf (text, roster) {
  let best = null; let at = Infinity
  for (const n of roster) {
    const m = new RegExp(`\\b${n.replace(/[^A-Za-z0-9_]/g, '')}\\b`).exec(text)
    if (m && m.index < at) { at = m.index; best = n }
  }
  return best
}

const ELIM_RE = /\b(eliminated|out of hearts|lost (all )?(their|his|her|your) (last )?hearts?|has been banned|death ?ban)/i
const REVIVE_RE = /\b(revived|has been revived|was brought back|unbanned)/i
const HEART_RE = /\bhearts?\b/i

export class LifestealTracker {
  constructor ({ journal, rosterNames, aiNames }) {
    this.journal = journal
    this.rosterNames = rosterNames // () => names the season tracks (AI + human participants)
    this.aiNames = aiNames // () => names of AI players
    this.players = {} // name -> { hearts, maxHealth, kills, deaths, eliminated, revivals, heartsSource, updatedAt }
    this.lastDeath = {} // victim -> {text, killer, t}
    this.seen = new Map() // dedupe identical server lines heard by several AI clients
  }

  load (state) { if (state) { this.players = state.players || {}; this.lastDeath = state.lastDeath || {} } }
  toJSON () { return { players: this.players, lastDeath: this.lastDeath } }

  p (name) { return (this.players[name] ||= { hearts: null, maxHealth: null, kills: 0, deaths: 0, eliminated: false, revivals: 0, heartsSource: null, updatedAt: null }) }

  _dedupe (text) {
    const now = Date.now()
    for (const [k, t] of this.seen) if (now - t > 4000) this.seen.delete(k)
    if (this.seen.has(text)) return true
    this.seen.set(text, now)
    return false
  }

  // From an AI client's own attribute update: authoritative.
  onMaxHealth (name, maxHealth) {
    const p = this.p(name)
    if (p.maxHealth === maxHealth) return
    const before = p.hearts
    p.maxHealth = maxHealth
    p.hearts = maxHealth / 2
    p.heartsSource = 'server attribute (max_health)'
    p.updatedAt = Date.now()
    if (before != null) {
      this.journal.add({ type: before < p.hearts ? 'heartGained' : 'heartLost', player: name, from: before, to: p.hearts, source: 'server attribute' })
    }
  }

  // Every system/chat message an AI client receives. json is the parsed component, text its rendering.
  onServerMessage ({ text, json, heardBy }) {
    if (!text || this._dedupe(text)) return null
    const death = parseDeathMessage(json)
    const roster = new Set(this.rosterNames())
    if (death?.victim) {
      const v = this.p(death.victim)
      v.deaths++
      v.updatedAt = Date.now()
      this.lastDeath[death.victim] = { text, killer: death.byPlayer ? death.killer : null, t: Date.now() }
      if (death.byPlayer && death.killer) {
        const k = this.p(death.killer)
        k.kills++
        k.updatedAt = Date.now()
      }
      return this.journal.add({ type: death.byPlayer && death.killer ? 'kill' : 'death', victim: death.victim, killer: death.byPlayer ? death.killer : null, key: death.key, text, heardBy, source: 'server death message', roster: roster.has(death.victim) })
    }
    if (ELIM_RE.test(text)) {
      const who = subjectOf(text, roster)
      if (who) { this.p(who).eliminated = true; return this.journal.add({ type: 'elimination', player: who, text, heardBy, source: 'server message' }) }
    }
    if (REVIVE_RE.test(text)) {
      const who = subjectOf(text, roster)
      if (who) { const p = this.p(who); p.eliminated = false; p.revivals++; return this.journal.add({ type: 'revival', player: who, text, heardBy, source: 'server message' }) }
    }
    if (HEART_RE.test(text) && !/^<[^>]+>/.test(text)) {
      return this.journal.add({ type: 'pluginHeartMessage', text, heardBy, source: 'server message (plugin)' })
    }
    return null
  }

  onKick ({ name, text, kind }) {
    if (kind === 'eliminated' || (kind === 'banned' && HEART_RE.test(text))) {
      this.p(name).eliminated = true
      this.journal.add({ type: 'elimination', player: name, text, source: 'kick reason' })
    }
  }

  lastDeathMessageFor (name) { return this.lastDeath[name] || null }
  isEliminated (name) { return !!this.players[name]?.eliminated }

  standings () {
    return Object.entries(this.players).map(([name, p]) => ({ name, ...p, ai: this.aiNames().includes(name) }))
      .sort((a, b) => (b.hearts ?? -1) - (a.hearts ?? -1) || b.kills - a.kills)
  }
}
