// Test harness: runs the official Minecraft 26.4 dedicated server on 127.0.0.1 with the ZMF
// One Block Earth datapack, and lets tests send console commands and read their replies.
//
// Test-environment notes (not product behaviour):
//  * The server runs in offline mode on the loopback interface only, so CI bots can join
//    without Microsoft accounts. The ZMF app itself has no offline-account option.
//  * Starting the server requires accepting the Minecraft EULA. The harness only writes
//    eula=true when ZMF_ACCEPT_MINECRAFT_EULA=1 is set by the person running the tests.
import fs from 'node:fs'
import path from 'node:path'
import { spawn } from 'node:child_process'
import net from 'node:net'

export const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname), '../..')

export async function freePort () {
  return new Promise((resolve, reject) => {
    const s = net.createServer(); s.listen(0, '127.0.0.1', () => { const p = s.address().port; s.close(() => resolve(p)) }); s.on('error', reject)
  })
}

export class TestServer {
  constructor ({ dir, jar, java = process.env.ZMF_JAVA || 'java', port, datapack, extraProps = {} }) {
    Object.assign(this, { dir, jar, java, port, datapack, extraProps })
    this.lines = []
    this.waiters = []
  }

  prepare ({ fresh = true } = {}) {
    if (process.env.ZMF_ACCEPT_MINECRAFT_EULA !== '1') throw new Error('Set ZMF_ACCEPT_MINECRAFT_EULA=1 to accept the Minecraft EULA (https://aka.ms/MinecraftEULA) for this test server.')
    if (fresh) fs.rmSync(this.dir, { recursive: true, force: true })
    fs.mkdirSync(path.join(this.dir, 'world/datapacks'), { recursive: true })
    fs.writeFileSync(path.join(this.dir, 'eula.txt'), 'eula=true\n')
    const props = {
      'online-mode': 'false', 'server-ip': '127.0.0.1', 'server-port': String(this.port),
      'level-type': 'minecraft\\:flat',
      'generator-settings': '{"layers"\\:[{"block"\\:"minecraft\\:air","height"\\:1}],"biome"\\:"minecraft\\:the_void"}',
      'spawn-protection': '0', 'white-list': 'false', 'max-players': '12', 'view-distance': '4', 'simulation-distance': '4',
      'pause-when-empty-seconds': '-1', 'difficulty': 'easy', 'enforce-secure-profile': 'false', 'sync-chunk-writes': 'false',
      ...this.extraProps
    }
    fs.writeFileSync(path.join(this.dir, 'server.properties'), Object.entries(props).map(([k, v]) => `${k}=${v}`).join('\n') + '\n')
    if (this.datapack && fresh) fs.cpSync(this.datapack, path.join(this.dir, 'world/datapacks', path.basename(this.datapack)), { recursive: true })
  }

  async start (timeoutMs = 180000) {
    this.lines = []
    this.proc = spawn(this.java, ['-Xmx1536M', '-jar', this.jar, 'nogui'], { cwd: this.dir, stdio: ['pipe', 'pipe', 'pipe'] })
    const onData = (buf) => {
      for (const line of buf.toString().split(/\r?\n/)) {
        if (!line) continue
        this.lines.push(line)
        if (process.env.ZMF_SERVER_LOG) process.stderr.write('[mc] ' + line + '\n')
        for (const w of [...this.waiters]) if (w.re.test(line)) { this.waiters.splice(this.waiters.indexOf(w), 1); w.resolve(line) }
      }
    }
    this.proc.stdout.on('data', onData)
    this.proc.stderr.on('data', onData)
    this.exited = new Promise(resolve => this.proc.on('exit', code => resolve(code)))
    await this.waitFor(/Done \([\d.]+s\)! For help/, timeoutMs)
  }

  waitFor (re, timeoutMs = 20000) {
    return new Promise((resolve, reject) => {
      const w = { re, resolve }
      this.waiters.push(w)
      setTimeout(() => { const i = this.waiters.indexOf(w); if (i >= 0) { this.waiters.splice(i, 1); reject(new Error(`timeout waiting for ${re}`)) } }, timeoutMs).unref()
    })
  }

  // Sends a console command and resolves with the first log line matching `re`.
  async cmd (command, re = /System chat: |\[Server thread\/INFO\]/, timeoutMs = 10000) {
    const p = this.waitFor(re, timeoutMs)
    this.proc.stdin.write(command + '\n')
    return p
  }

  async query (command, re) { const line = await this.cmd(command, re); return re.exec(line) }

  errors () { return this.lines.filter(l => /\/(ERROR|WARN)\]/.test(l) && !/minecraftservices|authlib|Services|Can't keep up|moved too quickly|moved wrongly|OFFLINE\/INSECURE|make no attempt to authenticate|hackers to connect|"online-mode"/i.test(l)) }

  async stop () {
    if (!this.proc || this.proc.exitCode !== null) return
    this.proc.stdin.write('stop\n')
    const t = setTimeout(() => this.proc.kill('SIGKILL'), 60000)
    await this.exited
    clearTimeout(t)
  }
}
