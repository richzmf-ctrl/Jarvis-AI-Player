import Foundation

struct ReplayPlayer: Codable, Hashable {
    var name: String
    var x: Double
    var z: Double
}

/// One line of a JARVIS lightweight replay (JSON Lines). Every event comes from real packets
/// or real agent decisions during a session — nothing is invented at render time.
struct ReplayEvent: Codable {
    var t: Double
    var type: String
    var x: Double? = nil
    var y: Double? = nil
    var z: Double? = nil
    var yaw: Float? = nil
    var text: String? = nil
    var name: String? = nil
    var value: Double? = nil
    var map: String? = nil
    var mapX: Int? = nil
    var mapZ: Int? = nil
    var players: [ReplayPlayer]? = nil
}

enum ReplayEventType {
    static let position = "pos"
    static let chat = "chat"
    static let said = "said"
    static let health = "health"
    static let death = "death"
    static let respawn = "respawn"
    static let mined = "mined"
    static let activity = "activity"
    static let snapshot = "map"
    static let nearby = "nearby"
    static let pickup = "pickup"
    static let attack = "attack"
    static let dimension = "dimension"
    static let join = "join"
    static let leave = "leave"
}

struct RecordingInfo: Codable, Identifiable, Hashable {
    var id: UUID
    var playerID: UUID
    var playerName: String
    var serverName: String
    var started: Date
    var ended: Date?
    var eventCount: Int
    var mode: String = "Lightweight replay"
    var editedEpisodeID: UUID?

    var duration: TimeInterval { (ended ?? Date()).timeIntervalSince(started) }
    var eventsURL: URL { AppPaths.recordings.appendingPathComponent("\(id.uuidString).jsonl") }
    var metaURL: URL { AppPaths.recordings.appendingPathComponent("\(id.uuidString).json") }
}

/// JARVIS POV Capture — lightweight replay mode. Appends events to disk as they happen,
/// so a session that is interrupted by iOS suspension still leaves a valid recording.
final class ReplayRecorder {
    private(set) var info: RecordingInfo
    private var handle: FileHandle?
    private let startTime = Date()
    private let encoder = JSONEncoder()

    init(playerID: UUID, playerName: String, serverName: String) {
        info = RecordingInfo(id: UUID(), playerID: playerID, playerName: playerName, serverName: serverName,
                             started: Date(), ended: nil, eventCount: 0)
        FileManager.default.createFile(atPath: info.eventsURL.path, contents: nil)
        handle = try? FileHandle(forWritingTo: info.eventsURL)
        writeMeta()
    }

    var elapsed: Double { Date().timeIntervalSince(startTime) }

    func record(_ event: ReplayEvent) {
        var e = event
        e.t = elapsed
        guard let handle, var data = try? encoder.encode(e) else { return }
        data.append(0x0A)
        handle.write(data)
        info.eventCount += 1
        if info.eventCount % 200 == 0 { writeMeta() }
    }

    func record(type: String, text: String? = nil, name: String? = nil, value: Double? = nil, at p: Vec3? = nil) {
        record(ReplayEvent(t: 0, type: type, x: p?.x, y: p?.y, z: p?.z, text: text, name: name, value: value))
    }

    @discardableResult
    func finish() -> RecordingInfo {
        info.ended = Date()
        try? handle?.synchronize()
        try? handle?.close()
        handle = nil
        writeMeta()
        return info
    }

    private func writeMeta() {
        if let data = try? JSONEncoder.jarvis.encode(info) {
            try? data.write(to: info.metaURL, options: .atomic)
        }
    }

    static func loadEvents(_ info: RecordingInfo) -> [ReplayEvent] {
        guard let text = try? String(contentsOf: info.eventsURL, encoding: .utf8) else { return [] }
        let decoder = JSONDecoder()
        return text.split(separator: "\n").compactMap { try? decoder.decode(ReplayEvent.self, from: Data($0.utf8)) }
    }

    static func allRecordings() -> [RecordingInfo] {
        let fm = FileManager.default
        guard let files = try? fm.contentsOfDirectory(at: AppPaths.recordings, includingPropertiesForKeys: nil) else { return [] }
        return files.filter { $0.pathExtension == "json" }.compactMap { url in
            guard let d = try? Data(contentsOf: url) else { return nil }
            return try? JSONDecoder.jarvis.decode(RecordingInfo.self, from: d)
        }.sorted { $0.started > $1.started }
    }

    static func save(_ info: RecordingInfo) {
        if let data = try? JSONEncoder.jarvis.encode(info) { try? data.write(to: info.metaURL, options: .atomic) }
    }

    static func delete(_ info: RecordingInfo) {
        try? FileManager.default.removeItem(at: info.eventsURL)
        try? FileManager.default.removeItem(at: info.metaURL)
    }
}
