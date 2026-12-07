import Foundation
import CryptoKit

protocol JavaClientDelegate: AnyObject {
    func javaClient(_ client: JavaClient, didLog message: String)
    func javaClientDidEnterPlay(_ client: JavaClient)
    func javaClient(_ client: JavaClient, didReceivePlayPacket id: Int32, reader: PacketReader)
    func javaClient(_ client: JavaClient, didDisconnect reason: String)
}

/// JARVIS Player Engine native Minecraft Java client (protocol 769 / 1.21.4).
/// Handles handshake → login → configuration → play, keep-alives, compression,
/// chunk-batch acknowledgements and re-configuration. Gameplay packets are forwarded to the delegate.
///
/// Authentication: offline-mode ("cracked") login only in V0.1.0. When a server requests
/// encryption (online-mode / Microsoft authentication), the client disconnects and reports it
/// instead of attempting any bypass.
final class JavaClient {
    enum State: String { case idle, connecting, login, configuration, play, closed }

    let host: String
    let port: UInt16
    let username: String
    let queue: DispatchQueue
    weak var delegate: JavaClientDelegate?

    private(set) var state: State = .idle
    private var connection: MCConnection?
    private(set) var uuid: UUID

    init(host: String, port: UInt16, username: String, queue: DispatchQueue) {
        self.host = host
        self.port = port
        self.username = username
        self.queue = queue
        self.uuid = JavaClient.offlineUUID(for: username)
    }

    /// Vanilla offline-mode UUID: UUID v3 (MD5) of "OfflinePlayer:<name>".
    static func offlineUUID(for name: String) -> UUID {
        var digest = Array(Insecure.MD5.hash(data: Data("OfflinePlayer:\(name)".utf8)))
        digest[6] = (digest[6] & 0x0F) | 0x30
        digest[8] = (digest[8] & 0x3F) | 0x80
        return UUID(uuid: (digest[0], digest[1], digest[2], digest[3], digest[4], digest[5], digest[6], digest[7],
                           digest[8], digest[9], digest[10], digest[11], digest[12], digest[13], digest[14], digest[15]))
    }

    static func isValidUsername(_ name: String) -> Bool {
        guard (3...16).contains(name.count) else { return false }
        return name.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "_") }
    }

    func connect() {
        queue.async { [self] in
            guard state == .idle else { return }
            state = .connecting
            log("Connecting to \(host):\(port) as \(username)")
            let conn = MCConnection(host: host, port: port, queue: queue)
            connection = conn
            conn.onReady = { [weak self] in self?.onConnected() }
            conn.onPacket = { [weak self] id, reader in self?.handle(id: id, reader: reader) }
            conn.onClose = { [weak self] reason in self?.onClosed(reason) }
            conn.start()
        }
    }

    func disconnect() {
        queue.async { [self] in connection?.close() }
    }

    /// Must be called on `queue`.
    func send(_ id: Int32, _ build: (inout PacketWriter) -> Void = { _ in }) {
        guard state == .play else { return }
        connection?.send(id, build)
    }

    var trafficSummary: (received: Int, sent: Int) {
        (connection?.bytesReceived ?? 0, connection?.bytesSent ?? 0)
    }

    private func log(_ s: String) { delegate?.javaClient(self, didLog: s) }

    private func onConnected() {
        guard let c = connection else { return }
        state = .login
        c.sendHandshake(host: host, port: port, nextState: 2)
        c.send(LoginOut.start) { w in
            w.writeString(username)
            w.writeUUID(uuid)
        }
    }

    private func onClosed(_ reason: String) {
        guard state != .closed else { return }
        state = .closed
        delegate?.javaClient(self, didDisconnect: reason)
    }

    private func handle(id: Int32, reader: PacketReader) {
        var r = reader
        do {
            switch state {
            case .login: try handleLogin(id, &r)
            case .configuration: try handleConfiguration(id, &r)
            case .play: try handlePlay(id, reader)
            default: break
            }
        } catch {
            log("Packet 0x\(String(id, radix: 16)) parse error in \(state.rawValue): \(error.localizedDescription)")
        }
    }

    private func handleLogin(_ id: Int32, _ r: inout PacketReader) throws {
        guard let c = connection else { return }
        switch id {
        case LoginIn.disconnect:
            let reason = JSONText.plain(try r.readString())
            log("Login rejected: \(reason)")
            onClosed("Login rejected: \(reason)")
            c.close()
        case LoginIn.encryptionRequest:
            let msg = "This server is in online mode and requires Microsoft account authentication, which JPE V0.1.0 does not implement yet. Use an offline-mode server you administer, or a server-side JARVIS bridge."
            log(msg)
            onClosed(msg)
            c.close()
        case LoginIn.setCompression:
            let threshold = Int(try r.readVarInt())
            c.enableCompression(threshold: threshold)
            log("Compression enabled (threshold \(threshold))")
        case LoginIn.success:
            let profileID = try r.readUUID()
            let name = try r.readString()
            uuid = profileID
            log("Login success: \(name) [\(profileID.uuidString)]")
            c.send(LoginOut.acknowledged)
            state = .configuration
            sendClientInformation(packetID: ConfigOut.clientInformation, via: c)
            c.send(ConfigOut.pluginMessage) { w in
                w.writeString("minecraft:brand")
                w.writeString("jarvis-jpe")
            }
        case LoginIn.pluginRequest:
            let messageID = try r.readVarInt()
            c.send(LoginOut.pluginResponse) { w in
                w.writeVarInt(messageID)
                w.writeBool(false)
            }
        case LoginIn.cookieRequest:
            let key = try r.readString()
            c.send(LoginOut.cookieResponse) { w in
                w.writeString(key)
                w.writeBool(false)
            }
        default:
            log("Unhandled login packet 0x\(String(id, radix: 16))")
        }
    }

    private func sendClientInformation(packetID: Int32, via c: MCConnection) {
        c.send(packetID) { w in
            w.writeString("en_us")
            w.writeI8(6)          // view distance (chunks) – kept small for iPhone memory
            w.writeVarInt(0)      // chat mode: enabled
            w.writeBool(true)     // chat colors
            w.writeByte(0x7F)     // all skin layers shown
            w.writeVarInt(1)      // main hand: right
            w.writeBool(false)    // text filtering
            w.writeBool(true)     // allow server listing
            w.writeVarInt(2)      // particles: minimal
        }
    }

    private func handleConfiguration(_ id: Int32, _ r: inout PacketReader) throws {
        guard let c = connection else { return }
        switch id {
        case ConfigIn.finish:
            c.send(ConfigOut.finishAck)
            state = .play
            log("Configuration finished – entering play state")
            delegate?.javaClientDidEnterPlay(self)
        case ConfigIn.keepAlive:
            let v = try r.readI64()
            c.send(ConfigOut.keepAlive) { w in w.writeI64(v) }
        case ConfigIn.ping:
            let v = try r.readI32()
            c.send(ConfigOut.pong) { w in w.writeI32(v) }
        case ConfigIn.selectKnownPacks:
            // Reply with no known packs so the server sends complete registry data.
            c.send(ConfigOut.selectKnownPacks) { w in w.writeVarInt(0) }
        case ConfigIn.cookieRequest:
            let key = try r.readString()
            c.send(ConfigOut.cookieResponse) { w in
                w.writeString(key)
                w.writeBool(false)
            }
        case ConfigIn.addResourcePack:
            let packID = try r.readUUID()
            // Declined (1): JARVIS does not render server resource packs in V0.1.0.
            c.send(ConfigOut.resourcePackResponse) { w in
                w.writeUUID(packID)
                w.writeVarInt(1)
            }
        case ConfigIn.disconnect:
            let reason = (try? NBT.readAnonymous(&r).plainText) ?? "Disconnected"
            onClosed("Disconnected during configuration: \(reason)")
            c.close()
        default:
            break // registry data, tags, feature flags, plugin messages: not needed by JPE V1
        }
    }

    private func handlePlay(_ id: Int32, _ reader: PacketReader) throws {
        guard let c = connection else { return }
        var r = reader
        switch id {
        case PlayIn.keepAlive:
            let v = try r.readI64()
            c.send(PlayOut.keepAlive) { w in w.writeI64(v) }
        case PlayIn.ping:
            let v = try r.readI32()
            c.send(PlayOut.pong) { w in w.writeI32(v) }
        case PlayIn.chunkBatchFinished:
            c.send(PlayOut.chunkBatchReceived) { w in w.writeF32(20.0) }
        case PlayIn.startConfiguration:
            c.send(PlayOut.configurationAck)
            state = .configuration
            log("Server requested re-configuration")
        case PlayIn.disconnect:
            let reason = (try? NBT.readAnonymous(&r).plainText) ?? "Kicked"
            onClosed("Kicked: \(reason)")
            c.close()
        default:
            delegate?.javaClient(self, didReceivePlayPacket: id, reader: reader)
        }
    }

    // MARK: - Gameplay packet helpers (call on queue)

    func sendChat(_ text: String) {
        let trimmed = String(text.prefix(256))
        if trimmed.hasPrefix("/") {
            send(PlayOut.chatCommand) { w in w.writeString(String(trimmed.dropFirst())) }
            return
        }
        send(PlayOut.chatMessage) { w in
            w.writeString(trimmed)
            w.writeI64(Int64(Date().timeIntervalSince1970 * 1000))
            w.writeI64(Int64.random(in: Int64.min...Int64.max))
            w.writeBool(false)          // unsigned (offline mode)
            w.writeVarInt(0)            // message offset
            w.writeBytes([0, 0, 0])     // acknowledged bitset (20 bits)
        }
    }

    func sendPosition(_ p: Vec3, yaw: Float, pitch: Float, onGround: Bool) {
        send(PlayOut.movePosRot) { w in
            w.writeF64(p.x); w.writeF64(p.y); w.writeF64(p.z)
            w.writeF32(yaw); w.writeF32(pitch)
            w.writeByte(onGround ? 0x01 : 0x00)
        }
    }

    func confirmTeleport(_ id: Int32) { send(PlayOut.confirmTeleport) { w in w.writeVarInt(id) } }
    func sendPlayerLoaded() { send(PlayOut.playerLoaded) }
    func respawn() { send(PlayOut.clientCommand) { w in w.writeVarInt(0) } }
    func swingArm() { send(PlayOut.swingArm) { w in w.writeVarInt(0) } }

    private var sequence: Int32 = 0

    /// status 0 = start digging, 1 = cancel, 2 = finish.
    func dig(status: Int32, at pos: BlockPos, face: Int8 = 1) {
        sequence &+= 1
        let seq = sequence
        send(PlayOut.playerAction) { w in
            w.writeVarInt(status)
            w.writePosition(x: pos.x, y: pos.y, z: pos.z)
            w.writeI8(face)
            w.writeVarInt(seq)
        }
    }

    func placeBlock(against pos: BlockPos, face: Int32) {
        sequence &+= 1
        let seq = sequence
        send(PlayOut.useItemOn) { w in
            w.writeVarInt(0)
            w.writePosition(x: pos.x, y: pos.y, z: pos.z)
            w.writeVarInt(face)
            w.writeF32(0.5); w.writeF32(0.5); w.writeF32(0.5)
            w.writeBool(false)
            w.writeBool(false)
            w.writeVarInt(seq)
        }
    }

    func attack(entityID: Int32, sneaking: Bool = false) {
        send(PlayOut.interact) { w in
            w.writeVarInt(entityID)
            w.writeVarInt(1) // attack
            w.writeBool(sneaking)
        }
        swingArm()
    }

    func useItem(yaw: Float, pitch: Float) {
        sequence &+= 1
        let seq = sequence
        send(PlayOut.useItem) { w in
            w.writeVarInt(0)
            w.writeVarInt(seq)
            w.writeF32(yaw); w.writeF32(pitch)
        }
    }

    func selectHotbar(_ slot: Int) { send(PlayOut.setHeldItem) { w in w.writeI16(Int16(max(0, min(8, slot)))) } }

    func setSprinting(_ on: Bool, entityID: Int32) {
        send(PlayOut.playerCommand) { w in
            w.writeVarInt(entityID)
            w.writeVarInt(on ? 3 : 4)
            w.writeVarInt(0)
        }
    }
}
