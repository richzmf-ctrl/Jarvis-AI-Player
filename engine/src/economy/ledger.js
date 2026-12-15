// Economy Earth ledger. Money is the coin items on the server (minted by the datapack from real
// metal, see content/economy/currencies.json). This ledger only reads them: balances are what the
// server's inventories and opened containers show, in integer minor units per currency. All
// currencies are fictional game systems.
//
// Conservation: between two observations the circulating supply of a currency may only change by
// coins minted (crafted from nuggets) or melted (crafted back); any other change is flagged for the
// player, never "fixed" by creating or deleting coins.
import { zmfData } from '../oneblock/items.js'

export function coinsIn (items) {
  const out = {}
  for (const it of items || []) {
    const d = zmfData(it)
    if (!d?.coin) continue
    const c = out[d.currency] ||= { minor: 0, coins: {} }
    if (!Number.isInteger(d.value) || d.value <= 0) continue // malformed data is ignored, not trusted
    c.minor += d.value * it.count
    c.coins[d.unit] = (c.coins[d.unit] || 0) + it.count
  }
  return out
}

export function formatMinor (currency, minor) {
  // Shows a balance with the currency's largest-first units, e.g. 2 sestertii 1 as.
  const units = [...(currency.units || [])].filter(u => u.value > 0).sort((a, b) => b.value - a.value)
  let rest = minor; const parts = []
  for (const u of units) { const n = Math.floor(rest / u.value); if (n) { parts.push(`${n} ${u.name}`); rest -= n * u.value } }
  return parts.length ? parts.join(' ') : `0 ${units.at(-1)?.name || currency.minorName || ''}`.trim()
}

export class EconomyLedger {
  constructor ({ currencies, now = () => Date.now() } = {}) {
    this.currencies = currencies // loadCurrencies() result
    this.now = now
    this.balances = new Map() // holder → { [currency]: minor }
    this.supply = {}
    this.events = [] // mint, melt, transfer, anomaly
    this.trades = []
  }

  observe (holder, items) {
    const next = Object.fromEntries(Object.entries(coinsIn(items)).map(([c, v]) => [c, v.minor]))
    const prev = this.balances.get(holder) || {}
    this.balances.set(holder, next)
    const changes = {}
    for (const c of new Set([...Object.keys(prev), ...Object.keys(next)])) {
      const d = (next[c] || 0) - (prev[c] || 0)
      if (d) changes[c] = d
    }
    return changes
  }

  // Record coins crafted from metal (or melted back) by a player: reported by the engine when the
  // crafting result arrives from the server.
  recordMint ({ by, currency, minor }) { this.events.push({ t: this.now(), type: 'mint', by, currency, minor }) }
  recordMelt ({ by, currency, minor }) { this.events.push({ t: this.now(), type: 'melt', by, currency, minor }) }

  totalSupply () {
    const out = {}
    for (const b of this.balances.values()) for (const [c, m] of Object.entries(b)) out[c] = (out[c] || 0) + m
    return out
  }

  // Checks conservation since the last checkpoint; returns anomalies (not corrected).
  checkpoint () {
    const now = this.totalSupply()
    const minted = {}; const melted = {}
    const since = this._lastCheck || 0
    for (const e of this.events) if (e.t > since) {
      if (e.type === 'mint') minted[e.currency] = (minted[e.currency] || 0) + e.minor
      if (e.type === 'melt') melted[e.currency] = (melted[e.currency] || 0) + e.minor
    }
    const anomalies = []
    for (const c of new Set([...Object.keys(now), ...Object.keys(this.supply)])) {
      const expected = (this.supply[c] || 0) + (minted[c] || 0) - (melted[c] || 0)
      if ((now[c] || 0) !== expected) anomalies.push({ currency: c, observed: now[c] || 0, expected, difference: (now[c] || 0) - expected, note: 'Coins entered or left the observed holders other than by minting: unobserved chests, players outside the team, lost items or duplication. Check before trusting balances.' })
    }
    for (const a of anomalies) this.events.push({ t: this.now(), type: 'anomaly', ...a })
    this.supply = now
    this._lastCheck = this.now()
    return { supply: now, minted, melted, anomalies }
  }

  // A trade is recorded only once both sides' inventories show the exchange.
  recordTrade ({ seller, buyer, item, count, currency, priceMinor, verified }) {
    if (!verified) throw new Error('a trade is recorded only after the server shows both transfers')
    if (!Number.isInteger(priceMinor) || priceMinor < 0) throw new Error('price must be integer minor units')
    const t = { t: this.now(), seller, buyer, item, count, currency, priceMinor }
    this.trades.push(t)
    return t
  }

  prices (item) {
    const list = this.trades.filter(t => t.item === item)
    if (!list.length) return null
    const per = list.map(t => t.priceMinor / t.count).sort((a, b) => a - b)
    return { item, trades: list.length, medianMinorPerItem: per[Math.floor(per.length / 2)], last: list.at(-1) }
  }

  view () {
    const supply = this.totalSupply()
    return {
      currencies: this.currencies.currencies.map(c => ({ id: c.id, name: c.name, era: c.era, supplyMinor: supply[c.id] || 0, supplyText: formatMinor(c, supply[c.id] || 0) })),
      balances: Object.fromEntries([...this.balances].map(([h, b]) => [h, b])),
      recentEvents: this.events.slice(-50),
      trades: this.trades.slice(-50),
      note: 'Balances are read from server inventories. All currencies are fictional game systems.'
    }
  }

  toJSON () { return { balances: [...this.balances], supply: this.supply, events: this.events.slice(-2000), trades: this.trades.slice(-2000), lastCheck: this._lastCheck || 0 } }
  load (s) { if (!s) return; this.balances = new Map(s.balances || []); this.supply = s.supply || {}; this.events = s.events || []; this.trades = s.trades || []; this._lastCheck = s.lastCheck || 0 }
}
