import Foundation

/// Connection modes defined by the V0.1.0 brief. Only the first is implemented in this build.
enum AgentConnectionMode: String, Codable, CaseIterable, Identifiable {
    case offlineNetworkPlayer
    case authenticatedNetworkPlayer
    case serverSideSynthetic
    case localSandbox

    var id: String { rawValue }
    var title: String {
        switch self {
        case .offlineNetworkPlayer: return "Network player (offline-mode server)"
        case .authenticatedNetworkPlayer: return "Authenticated Microsoft account player"
        case .serverSideSynthetic: return "Server-side JARVIS synthetic player (Bridge)"
        case .localSandbox: return "Local single-player sandbox agent"
        }
    }
    var available: Bool { self == .offlineNetworkPlayer }
    var availabilityNote: String {
        switch self {
        case .offlineNetworkPlayer: return "Implemented: joins Java 1.21.4 servers that run with online-mode=false (servers you administer)."
        case .authenticatedNetworkPlayer: return "Not yet implemented: requires Microsoft OAuth device-code flow + Xbox Live + Minecraft services tokens and AES/CFB8 encryption."
        case .serverSideSynthetic: return "Source package included (JARVIS AI Player Bridge); requires a Paper server and has not been compiled in this build."
        case .localSandbox: return "Not yet implemented: needs the integrated world engine/renderer."
        }
    }
}

struct AgentSnapshot {
    var profileID: UUID
    var name: String
    var connected = false
    var status = "Starting"
    var activity = "—"
    var position = Vec3.zero
    var dimension = ""
    var health: Float = 20
    var food = 20
    var loadedChunks = 0
    var nearbyPlayers: [ReplayPlayer] = []
    var nearbyMobs = 0
    var recording = false
    var blocksMined = 0
    var decisions = 0
    var tickMillis: Double = 0
    var log: [String] = []
    var lastChat: [String] = []
    var traffic = (received: 0, sent: 0)
    var mapPixels: [UInt8] = []   // 32x32 RGB top-down around the player
}

/// One autonomous JARVIS AI player: owns a protocol client, a world model, an entity tracker,
/// navigation, the Craft Brain, and a replay recorder. All state is confined to `queue`.
final class JarvisAgent: JavaClientDelegate {
    let profile: AIPlayerProfile
    let server: ServerProfile
    let ownerName: String
    let queue: DispatchQueue
    let username: String

    private(set) var client: JavaClient?
    let world = WorldState()
    let entities = EntityTracker()
    let mover = MovementController()
    private(set) lazy var brain = CraftBrain(agent: self)
    private(set) var recorder: ReplayRecorder?

    private(set) var entityID: Int32 = 0
    private(set) var position = Vec3.zero
    private(set) var yaw: Float = 0
    private(set) var pitch: Float = 0
    private(set) var health: Float = 20
    private(set) var food: Int = 20
    private var onGround = true
    private var spawned = false
    private var dead = false
    private var deathTime = Date.distantPast
    private(set) var homeBase: BlockPos?
    private var timer: DispatchSourceTimer?
    private var tickCount = 0
    private var lastSentPosition = Vec3.zero
    private var lastSentYaw: Float = 0
    private var ticksSinceSend = 0
    private var logLines: [String] = []
    private var chatLines: [String] = []
    private var lastSnapshotPos = Vec3(x: .infinity, y: 0, z: 0)
    private var lastMapSnapshotAt = Date.distantPast
    private var tickCost: Double = 0
    private var stopped = false
    private var plannedLeaveAt: Date?

    var fellowAgentNames: Set<String> = []
    var onSnapshot: ((AgentSnapshot) -> Void)?
    var onSpeech: ((String) -> Void)?
    var onEnded: ((String, RecordingInfo?) -> Void)?
    var decisionMultiplier: Double = 1.0 { didSet { queue.async { self.brain.decisionIntervalMultiplier = self.decisionMultiplier } } }

    var uuid: UUID { client?.uuid ?? JavaClient.offlineUUID(for: username) }

    init(profile: AIPlayerProfile, server: ServerProfile, ownerName: String) {
        self.profile = profile
        self.server = server
        self.ownerName = ownerName
        self.username = profile.username
        self.queue = DispatchQueue(label: "jarvis.agent.\(profile.username)", qos: .userInitiated)
        if let base = MemoryStore.shared.recent(profile.id, limit: 20, kind: .base).first(where: { $0.server == server.name }) {
            homeBase = base.position
        }
    }

    // MARK: Lifecycle

    func start(record: Bool, plannedSessionMinutes: Int? = nil) {
        queue.async { [self] in
            let c = JavaClient(host: server.host, port: UInt16(clamping: server.port), username: username, queue: queue)
            c.delegate = self
            client = c
            if record { startRecordingLocked() }
            if let m = plannedSessionMinutes { plannedLeaveAt = Date().addingTimeInterval(Double(m) * 60) }
            log("JPE V1 agent \(profile.displayName) [\(profile.preset.title)] starting")
            c.connect()
        }
    }

    func stop(reason: String) {
        queue.async { [self] in
            guard !stopped else { return }
            if spawned { brain.say(.leaving(reason: reason), force: true) }
            // Give the goodbye chat a moment to flush.
            queue.asyncAfter(deadline: .now() + 0.4) { [self] in
                client?.disconnect()
                finish(reason: reason)
            }
        }
    }

    func requestLeave(reason: String) { stop(reason: reason) }

    private func finish(reason: String) {
        guard !stopped else { return }
        stopped = true
        timer?.cancel()
        timer = nil
        recorder?.record(type: ReplayEventType.leave, text: reason, at: position)
        let info = recorder?.finish()
        recorder = nil
        MemoryStore.shared.remember(profile.id, .adventure,
                                    "Session on \(server.name) ended (\(reason)); mined \(brain.totalMined) blocks",
                                    importance: 0.4, server: server.name, at: spawned ? position.blockPos : nil)
        publishSnapshot(status: "Offline – \(reason)")
        onEnded?(reason, info)
    }

    func startRecording() { queue.async { self.startRecordingLocked() } }

    func stopRecording() -> Void {
        queue.async { [self] in
            guard let r = recorder else { return }
            recorder = nil
            let info = r.finish()
            NotificationCenter.default.post(name: .jarvisRecordingFinished, object: info)
        }
    }

    private func startRecordingLocked() {
        guard recorder == nil else { return }
        recorder = ReplayRecorder(playerID: profile.id, playerName: profile.firstName, serverName: server.name)
        if spawned { captureMapSnapshot(force: true) }
        log("Recording started (lightweight replay)")
    }

    func sendChatFromUI(_ text: String) { queue.async { self.say(text) } }

    func setPaused(_ paused: Bool) {
        queue.async { [self] in
            manualPause = paused
            if paused { mover.stop() }
        }
    }

    private(set) var manualPause = false

    // MARK: Actions used by the brain

    func say(_ text: String) {
        guard spawned else { return }
        client?.sendChat(text)
        recorder?.record(type: ReplayEventType.said, text: text, name: profile.firstName, at: position)
        appendChat("<\(username)> \(text)")
        onSpeech?(text)
    }

    func lookAt(_ target: Vec3) {
        let eye = position.offsetY(1.62)
        let dx = target.x - eye.x, dy = target.y - eye.y, dz = target.z - eye.z
        let h = (dx * dx + dz * dz).squareRoot()
        yaw = Float(atan2(-dx, dz) * 180 / .pi)
        pitch = Float(-atan2(dy, h) * 180 / .pi)
    }

    @discardableResult
    func pathTo(_ goal: BlockPos, tolerance: Double = 1.0) -> Bool {
        let pf = Pathfinder(world: world, maxNodes: 4000)
        let start = position.blockPos
        let result = pf.findPath(from: start, to: goal, tolerance: tolerance)
        guard result.path.count > 1 else { return false }
        mover.setPath(result.path)
        return true
    }

    func isFellowAgent(_ name: String) -> Bool { fellowAgentNames.contains { $0.caseInsensitiveCompare(name) == .orderedSame } }

    func setHomeBase(_ pos: BlockPos) {
        homeBase = pos
        MemoryStore.shared.remember(profile.id, .base, "My base on \(server.name) is at \(pos)", importance: 0.9, server: server.name, at: pos)
    }

    // MARK: Tick loop (20 Hz)

    private func startTicking() {
        guard timer == nil else { return }
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + 0.05, repeating: 0.05, leeway: .milliseconds(5))
        t.setEventHandler { [weak self] in self?.tick() }
        timer = t
        t.resume()
    }

    private func tick() {
        guard spawned, let c = client, c.state == .play else { return }
        let started = CFAbsoluteTimeGetCurrent()
        tickCount += 1
        let now = Date()

        if dead {
            if now.timeIntervalSince(deathTime) > 1.5 {
                c.respawn()
                deathTime = now
            }
            return
        }

        if let leaveAt = plannedLeaveAt, now >= leaveAt {
            plannedLeaveAt = nil
            stop(reason: "my play session is over")
            return
        }

        if !manualPause { brain.tick(now: now) } else { mover.stop() }

        let (newPos, newYaw, ground) = mover.tick(position: position, world: world)
        if let newYaw, mover.isMoving { yaw = newYaw }
        let moved = newPos.distance(to: lastSentPosition) > 0.0001 || abs(yaw - lastSentYaw) > 0.5
        position = newPos
        onGround = ground
        ticksSinceSend += 1
        if moved || ticksSinceSend >= 20 {
            c.sendPosition(position, yaw: yaw, pitch: pitch, onGround: onGround)
            lastSentPosition = position
            lastSentYaw = yaw
            ticksSinceSend = 0
        }

        if mover.stuckTicks > 40 {
            mover.stop()
            log("Stuck – replanning")
        }

        if tickCount % 10 == 0 {
            recorder?.record(ReplayEvent(t: 0, type: ReplayEventType.position, x: position.x, y: position.y, z: position.z, yaw: yaw))
        }
        if tickCount % 20 == 0 {
            let nearby = nearbyPlayers()
            if !nearby.isEmpty { recorder?.record(ReplayEvent(t: 0, type: ReplayEventType.nearby, players: nearby)) }
            captureMapSnapshot(force: false)
        }
        tickCost = tickCost * 0.95 + (CFAbsoluteTimeGetCurrent() - started) * 1000 * 0.05
        if tickCount % 10 == 0 { publishSnapshot(status: "Online") }
    }

    private func nearbyPlayers() -> [ReplayPlayer] {
        entities.entities.values.filter { $0.isPlayer && $0.uuid != uuid && $0.position.distance(to: position) < 64 }
            .map { ReplayPlayer(name: entities.name(of: $0) ?? "player", x: $0.position.x, z: $0.position.z) }
    }

    /// 64x64 top-down colour map around the player, stored in the replay for later rendering.
    private func captureMapSnapshot(force: Bool) {
        guard let recorder else { return }
        let movedFar = position.horizontalDistance(to: lastSnapshotPos) > 20
        guard force || movedFar || Date().timeIntervalSince(lastMapSnapshotAt) > 60 else { return }
        lastSnapshotPos = position
        lastMapSnapshotAt = Date()
        let size = 64
        let ox = Int(floor(position.x)) - size / 2, oz = Int(floor(position.z)) - size / 2
        let top = Int(position.y) + 24
        var rgb = [UInt8](repeating: 0, count: size * size * 3)
        for dz in 0..<size {
            for dx in 0..<size {
                let i = (dz * size + dx) * 3
                if let tb = world.topBlock(x: ox + dx, z: oz + dz, below: top) {
                    var (r, g, b) = BlockRegistry.shared.mapColor(state: tb.state)
                    let shade = max(0.55, min(1.25, 1.0 + Double(tb.y - Int(position.y)) * 0.03))
                    r = UInt8(min(255, Double(r) * shade)); g = UInt8(min(255, Double(g) * shade)); b = UInt8(min(255, Double(b) * shade))
                    rgb[i] = r; rgb[i + 1] = g; rgb[i + 2] = b
                } else {
                    rgb[i] = 8; rgb[i + 1] = 10; rgb[i + 2] = 18
                }
            }
        }
        recorder.record(ReplayEvent(t: 0, type: ReplayEventType.snapshot, map: Data(rgb).base64EncodedString(), mapX: ox, mapZ: oz))
    }

    private func smallMap() -> [UInt8] {
        let size = 32
        let ox = Int(floor(position.x)) - size / 2, oz = Int(floor(position.z)) - size / 2
        let top = Int(position.y) + 16
        var rgb = [UInt8](repeating: 0, count: size * size * 3)
        for dz in 0..<size {
            for dx in 0..<size {
                let i = (dz * size + dx) * 3
                if let tb = world.topBlock(x: ox + dx, z: oz + dz, below: top) {
                    let (r, g, b) = BlockRegistry.shared.mapColor(state: tb.state)
                    rgb[i] = r; rgb[i + 1] = g; rgb[i + 2] = b
                }
            }
        }
        return rgb
    }

    private func publishSnapshot(status: String) {
        guard let onSnapshot else { return }
        var s = AgentSnapshot(profileID: profile.id, name: profile.firstName)
        s.connected = client?.state == .play
        s.status = status
        s.activity = manualPause ? "paused by you" : brain.activity.label
        s.position = position
        s.dimension = world.dimension
        s.health = health
        s.food = food
        s.loadedChunks = world.loadedChunkCount
        s.nearbyPlayers = nearbyPlayers()
        s.nearbyMobs = entities.entities.values.filter { $0.isHostile && $0.position.distance(to: position) < 24 }.count
        s.recording = recorder != nil
        s.blocksMined = brain.totalMined
        s.decisions = brain.decisions
        s.tickMillis = tickCost
        s.log = Array(logLines.suffix(40))
        s.lastChat = Array(chatLines.suffix(30))
        s.traffic = client?.trafficSummary ?? (0, 0)
        if tickCount % 40 == 0 || status != "Online" { s.mapPixels = smallMap() }
        onSnapshot(s)
    }

    private func log(_ s: String) {
        let f = DateFormatter.jarvisTime.string(from: Date())
        logLines.append("[\(f)] \(s)")
        if logLines.count > 200 { logLines.removeFirst(logLines.count - 200) }
    }

    private func appendChat(_ s: String) {
        chatLines.append(s)
        if chatLines.count > 100 { chatLines.removeFirst(chatLines.count - 100) }
    }

    // MARK: JavaClientDelegate

    func javaClient(_ client: JavaClient, didLog message: String) {
        log(message)
        if !spawned { publishSnapshot(status: client.state.rawValue.capitalized) }
    }

    func javaClientDidEnterPlay(_ client: JavaClient) {
        log("In play state")
    }

    func javaClient(_ client: JavaClient, didDisconnect reason: String) {
        log("Disconnected: \(reason)")
        finish(reason: reason)
    }

    func javaClient(_ client: JavaClient, didReceivePlayPacket id: Int32, reader: PacketReader) {
        var r = reader
        do {
            switch id {
            case PlayIn.login:
                entityID = try r.readI32()
                _ = try r.readBool()
                let worlds = Int(try r.readVarInt())
                for _ in 0..<max(0, worlds) { _ = try r.readString() }
                _ = try r.readVarInt(); _ = try r.readVarInt(); _ = try r.readVarInt()
                _ = try r.readBool(); _ = try r.readBool(); _ = try r.readBool()
                _ = try r.readVarInt()
                let dim = try r.readString()
                world.setDimension(dim)
                log("Joined world \(dim) as entity \(entityID)")
            case PlayIn.respawn:
                _ = try r.readVarInt()
                let dim = try r.readString()
                if dim != world.dimension {
                    world.setDimension(dim)
                    entities.clear()
                    recorder?.record(type: ReplayEventType.dimension, text: dim, at: position)
                    MemoryStore.shared.remember(profile.id, .adventure, "Travelled to \(dim.replacingOccurrences(of: "minecraft:", with: ""))", importance: 0.6, server: server.name)
                }
                spawned = false
                mover.stop()
            case PlayIn.syncPosition:
                let teleportID = try r.readVarInt()
                let x = try r.readF64(), y = try r.readF64(), z = try r.readF64()
                _ = try r.readF64(); _ = try r.readF64(); _ = try r.readF64()
                let ryaw = try r.readF32(), rpitch = try r.readF32()
                let flags = try r.readI32()
                position.x = (flags & 0x01 != 0) ? position.x + x : x
                position.y = (flags & 0x02 != 0) ? position.y + y : y
                position.z = (flags & 0x04 != 0) ? position.z + z : z
                yaw = (flags & 0x08 != 0) ? yaw + ryaw : ryaw
                pitch = (flags & 0x10 != 0) ? pitch + rpitch : rpitch
                client.confirmTeleport(teleportID)
                client.sendPosition(position, yaw: yaw, pitch: pitch, onGround: false)
                lastSentPosition = position
                mover.stop()
                if !spawned {
                    spawned = true
                    client.sendPlayerLoaded()
                    log("Spawned at \(position.blockPos)")
                    recorder?.record(type: ReplayEventType.join, text: server.name, at: position)
                    startTicking()
                    if dead { dead = false; brain.say(.respawned) }
                    let known = entities.playerNames.values.filter { MemoryStore.shared.relationship(profile.id, with: $0) != nil }
                    queue.asyncAfter(deadline: .now() + 2) { [self] in
                        brain.say(.joined(server: server.name, knownPlayers: Array(known)), force: true)
                        captureMapSnapshot(force: true)
                    }
                    MemoryStore.shared.remember(profile.id, .serverEvent, "Joined \(server.name)", importance: 0.3, server: server.name, at: position.blockPos)
                }
            case PlayIn.chunkData:
                try world.loadChunkPacket(reader)
            case PlayIn.unloadChunk:
                let cz = try r.readI32(), cx = try r.readI32()
                world.unloadChunk(x: cx, z: cz)
            case PlayIn.blockUpdate:
                let pos = try r.readPosition()
                let state = UInt16(truncatingIfNeeded: try r.readVarInt())
                world.setBlock(pos, state: state)
            case PlayIn.sectionBlocksUpdate:
                _ = try world.applySectionUpdate(reader)
            case PlayIn.setHealth:
                health = try r.readF32()
                food = Int(try r.readVarInt())
                recorder?.record(type: ReplayEventType.health, value: Double(health), at: position)
                if health <= 0 && !dead {
                    dead = true
                    deathTime = Date()
                    recorder?.record(type: ReplayEventType.death, text: "died", at: position)
                    brain.onDeath(message: "I died")
                }
            case PlayIn.combatDeath:
                let pid = try r.readVarInt()
                let msg = (try? NBT.readAnonymous(&r).plainText) ?? "died"
                if pid == entityID {
                    recorder?.record(type: ReplayEventType.death, text: msg, at: position)
                    log("Death: \(msg)")
                }
            case PlayIn.systemChat:
                let text = try NBT.readAnonymous(&r).plainText
                let actionBar = try r.readBool()
                if !actionBar { handleIncomingChat(sender: nil, text: text) }
            case PlayIn.playerChat:
                let sender = try r.readUUID()
                _ = try r.readVarInt()
                if try r.readBool() { try r.skip(256) }
                let message = try r.readString()
                let name = entities.playerNames[sender] ?? "Someone"
                handleIncomingChat(sender: name, text: message)
            case PlayIn.disguisedChat:
                let message = try NBT.readAnonymous(&r).plainText
                let chatType = try r.readVarInt()
                var name = "Server"
                if chatType != 0 { name = (try? NBT.readAnonymous(&r).plainText) ?? name }
                handleIncomingChat(sender: name, text: message)
            case PlayIn.takeItem:
                _ = try r.readVarInt()
                let collector = try r.readVarInt()
                let count = try r.readVarInt()
                if collector == entityID { recorder?.record(type: ReplayEventType.pickup, value: Double(count), at: position) }
            default:
                try entities.handle(id, reader)
            }
        } catch {
            log("Play packet 0x\(String(id, radix: 16)) error: \(error.localizedDescription)")
        }
    }

    private func handleIncomingChat(sender: String?, text: String) {
        appendChat(sender.map { "<\($0)> \(text)" } ?? text)
        recorder?.record(type: ReplayEventType.chat, text: text, name: sender, at: position)
        if let sender {
            brain.handleChat(from: sender, message: text)
        } else if let parsed = JarvisAgent.parseVanillaChat(text) {
            brain.handleChat(from: parsed.sender, message: parsed.message)
        } else if text.hasSuffix("joined the game") {
            let who = text.replacingOccurrences(of: " joined the game", with: "")
            if who != username {
                MemoryStore.shared.remember(profile.id, .serverEvent, "\(who) joined \(server.name)", subject: who, importance: 0.2, server: server.name)
            }
        }
    }
}

extension JarvisAgent {
    /// Parses "<Name> message" lines that some servers deliver as system chat.
    static func parseVanillaChat(_ text: String) -> (sender: String, message: String)? {
        guard text.hasPrefix("<"), let close = text.firstIndex(of: ">") else { return nil }
        let name = String(text[text.index(after: text.startIndex)..<close])
        guard JavaClient.isValidUsername(name) else { return nil }
        let rest = text[text.index(after: close)...].trimmingCharacters(in: .whitespaces)
        return rest.isEmpty ? nil : (name, rest)
    }
}

extension DateFormatter {
    static let jarvisTime: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "HH:mm:ss"
        return f
    }()
}

extension Notification.Name {
    static let jarvisRecordingFinished = Notification.Name("jarvisRecordingFinished")
}
