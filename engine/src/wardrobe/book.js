// The wardrobe book: custom garment designs, saved outfits and clothing orders. It stores plans
// and records only. Garments themselves are server items; an order is marked done only when the
// server shows the result (the item crafted, worn or received).
const SLOTS = ['head', 'chest', 'legs', 'feet']

export class WardrobeBook {
  constructor ({ now = () => Date.now() } = {}) {
    this.now = now
    this.designs = [] // from tailor.makeDesign
    this.outfits = [] // { id, name, owner|null, slots: { head: ref, ... }, created }
    this.orders = [] // { id, kind: 'sew'|'buy'|'deliver', ..., status, history: [] }
    this.seq = 1
  }

  id (p) { return `${p}${(this.seq++).toString(36)}${this.now().toString(36).slice(-3)}` }

  addDesign (d) {
    // Two designs with the same slot and colour would be indistinguishable on the server.
    const same = this.designs.find(x => x.slot === d.slot && x.rgb === d.rgb)
    if (same) return { ...same, duplicateOf: same.id }
    this.designs.push(d)
    return d
  }

  design (id) { return this.designs.find(d => d.id === id) || null }
  deleteDesign (id) { const n = this.designs.length; this.designs = this.designs.filter(d => d.id !== id); return n !== this.designs.length }

  // ref: { type: 'preset', id } | { type: 'custom', designId }
  saveOutfit ({ id, name, owner = null, slots }) {
    if (!name || typeof name !== 'string') throw new Error('an outfit needs a name')
    const clean = {}
    for (const s of SLOTS) {
      const r = slots?.[s]
      if (!r) continue
      if (r.type === 'custom' && !this.design(r.designId)) throw new Error(`unknown design ${r.designId}`)
      if (!['custom', 'preset'].includes(r.type)) throw new Error('garment reference must be preset or custom')
      clean[s] = r.type === 'custom' ? { type: 'custom', designId: r.designId } : { type: 'preset', id: String(r.id) }
    }
    if (!Object.keys(clean).length) throw new Error('an outfit needs at least one garment')
    const existing = id && this.outfits.find(o => o.id === id)
    const o = { id: existing?.id || this.id('o'), name: name.slice(0, 40), owner, slots: clean, created: existing?.created || this.now(), updated: this.now() }
    this.outfits = this.outfits.filter(x => x.id !== o.id).concat([o])
    return o
  }

  outfit (id) { return this.outfits.find(o => o.id === id) || null }
  deleteOutfit (id) { const n = this.outfits.length; this.outfits = this.outfits.filter(o => o.id !== id); return n !== this.outfits.length }

  // The inventory key (see items.garmentsFromItems) a garment reference matches.
  keyFor (ref) {
    if (ref.type === 'preset') return ref.id
    const d = this.design(ref.designId)
    return d ? `custom:${d.slot}:${d.rgb.toString(16).padStart(6, '0')}` : null
  }

  addOrder (o) {
    const order = { id: this.id('w'), status: 'open', created: this.now(), history: [], ...o }
    this.orders.push(order)
    return order
  }

  order (id) { return this.orders.find(o => o.id === id) || null }

  update (id, status, note, data) {
    const o = this.order(id)
    if (!o) throw new Error(`unknown order ${id}`)
    o.status = status
    o.history.push({ t: this.now(), status, note: note || '' })
    if (data) Object.assign(o, data)
    return o
  }

  view () {
    return { designs: this.designs, outfits: this.outfits, orders: this.orders.slice(-100) }
  }

  toJSON () { return { designs: this.designs, outfits: this.outfits, orders: this.orders.slice(-1000), seq: this.seq } }
  load (s) { if (!s) return; this.designs = s.designs || []; this.outfits = s.outfits || []; this.orders = s.orders || []; this.seq = s.seq || 1 }
}

export { SLOTS }
