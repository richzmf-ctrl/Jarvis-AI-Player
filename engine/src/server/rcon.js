// Minecraft RCON client (Source RCON protocol) for the user's OWN server.
//
// Used only for administrator actions the user starts in the app (speed controller, server tools)
// and for read-only performance queries. AI agents never receive RCON access: no agent action or
// skill can reach this module. The password is kept in the platform keychain, never in settings.
import net from 'node:net'

const TYPE_LOGIN = 3
const TYPE_COMMAND = 2

function packet (id, type, body) {
  const b = Buffer.from(body, 'utf8')
  const buf = Buffer.alloc(14 + b.length)
  buf.writeInt32LE(10 + b.length, 0)
  buf.writeInt32LE(id, 4)
  buf.writeInt32LE(type, 8)
  b.copy(buf, 12)
  buf.writeInt16LE(0, 12 + b.length)
  return buf
}

// Allowed command prefixes. RCON is a full console; the app exposes a fixed set of commands
// instead of a free-form prompt for anything the engine sends on its own.
export const ENGINE_COMMANDS = [/^tick (rate \d+(\.\d+)?|query|freeze|unfreeze)$/, /^list$/, /^time query (daytime|gametime|day)$/, /^gamerule (random_tick_speed|randomTickSpeed)( \d+)?$/, /^function zmf:[a-z0-9_/]+$/, /^save-all( flush)?$/, /^datapack list( enabled)?$/, /^scoreboard players get #[a-z]+ zmf\.state$/, /^scoreboard players get [A-Za-z0-9_]{1,16} zmf\.landings$/, /^forceload query$/]
export const engineCommandAllowed = cmd => ENGINE_COMMANDS.some(re => re.test(cmd))

export class Rcon {
  constructor ({ host, port = 25575, password, timeoutMs = 5000 }) {
    this.host = host; this.port = port; this.password = password; this.timeoutMs = timeoutMs
    this.sock = null; this.nextId = 1; this.pending = new Map(); this.buf = Buffer.alloc(0)
  }

  async connect () {
    if (this.sock) return
    await new Promise((resolve, reject) => {
      const s = net.connect({ host: this.host, port: this.port })
      const t = setTimeout(() => { s.destroy(); reject(new Error('RCON connection timed out')) }, this.timeoutMs)
      s.once('connect', () => { clearTimeout(t); resolve() })
      s.once('error', e => { clearTimeout(t); reject(e) })
      this.sock = s
    })
    this.sock.on('data', d => this._onData(d))
    this.sock.on('close', () => { for (const p of this.pending.values()) p.reject(new Error('RCON connection closed')); this.pending.clear(); this.sock = null })
    this.sock.on('error', () => {})
    const id = this.nextId++
    const res = await this._send(id, TYPE_LOGIN, this.password)
    if (res.id === -1) { this.close(); throw new Error('RCON authentication failed (wrong password)') }
  }

  _onData (d) {
    this.buf = Buffer.concat([this.buf, d])
    while (this.buf.length >= 4) {
      const len = this.buf.readInt32LE(0)
      if (this.buf.length < 4 + len) break
      const id = this.buf.readInt32LE(4)
      const body = this.buf.toString('utf8', 12, 4 + len - 2)
      this.buf = this.buf.subarray(4 + len)
      // Login replies come back with id -1 on failure; route them to the single pending login.
      const p = this.pending.get(id) || (id === -1 ? [...this.pending.values()][0] : null)
      if (!p) continue
      p.parts.push(body)
      // Long outputs are split; a short packet ends the reply (Minecraft sends at most 4096 bytes).
      if (body.length < 4096 || p.type === TYPE_LOGIN) { this.pending.delete(p.id); clearTimeout(p.timer); p.resolve({ id, body: p.parts.join('') }) }
    }
  }

  _send (id, type, body) {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { this.pending.delete(id); reject(new Error('RCON reply timed out')) }, this.timeoutMs)
      this.pending.set(id, { id, type, parts: [], resolve, reject, timer })
      this.sock.write(packet(id, type, body))
    })
  }

  async command (cmd) {
    if (typeof cmd !== 'string' || !cmd.trim() || cmd.length > 1400) throw new Error('invalid command')
    await this.connect()
    const res = await this._send(this.nextId++, TYPE_COMMAND, cmd.replace(/^\//, ''))
    return res.body.replace(/§./g, '')
  }

  close () { try { this.sock?.end() } catch {} this.sock = null }
}

// Parses `tick query` output: "The game is running normally / Target tick rate: 20.0 per second.
// Average time per tick: 1.2ms (Target: 50.0ms) / Percentiles: P50: ..."
export function parseTickQuery (text) {
  const n = re => { const m = re.exec(text); return m ? Number(m[1]) : null }
  return {
    frozen: /frozen/i.test(text),
    sprinting: /sprint/i.test(text),
    behind: /can't keep up/i.test(text),
    targetRate: n(/Target tick rate:\s*([\d.]+)/i),
    msPerTick: n(/Average time per tick:\s*([\d.]+)\s*ms/i),
    p50: n(/P50:\s*([\d.]+)/i),
    p95: n(/P95:\s*([\d.]+)/i),
    p99: n(/P99:\s*([\d.]+)/i),
    raw: text
  }
}
