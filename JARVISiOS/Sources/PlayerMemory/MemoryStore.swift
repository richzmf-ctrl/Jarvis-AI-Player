import Foundation

enum MemoryKind: String, Codable, CaseIterable {
    case adventure, base, inventory, friendship, promise, conversation, project, serverEvent, episode, death, discovery
}

struct Memory: Identifiable, Hashable {
    let id: Int64
    let playerID: UUID
    let kind: MemoryKind
    let text: String
    let subject: String?
    let importance: Double
    let server: String?
    let position: BlockPos?
    let created: Date
}

struct Relationship: Identifiable, Hashable {
    var id: String { other }
    let other: String
    let affinity: Double
    let interactions: Int

    var label: String {
        switch affinity {
        case ..<(-0.5): return "Rival"
        case ..<(-0.1): return "Wary"
        case ..<0.2: return "Acquaintance"
        case ..<0.6: return "Friend"
        default: return "Best friend"
        }
    }
}

/// Per-player persistent memory database (SQLite). Every AI player has its own memory rows,
/// keyed by player ID; memories survive app restarts.
final class MemoryStore {
    static let shared = MemoryStore()
    private let db = Database.shared

    func remember(_ player: UUID, _ kind: MemoryKind, _ text: String, subject: String? = nil,
                  importance: Double = 0.5, server: String? = nil, at pos: BlockPos? = nil) {
        db.run("""
            INSERT INTO memories (player_id, kind, text, subject, importance, server, x, y, z, created)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, [
                .text(player.uuidString), .text(kind.rawValue), .text(text),
                subject.map { .text($0) } ?? .null, .real(importance),
                server.map { .text($0) } ?? .null,
                pos.map { .int(Int64($0.x)) } ?? .null, pos.map { .int(Int64($0.y)) } ?? .null, pos.map { .int(Int64($0.z)) } ?? .null,
                .real(Date().timeIntervalSince1970)
            ])
    }

    func recent(_ player: UUID, limit: Int = 50, kind: MemoryKind? = nil) -> [Memory] {
        var sql = "SELECT * FROM memories WHERE player_id = ?"
        var params: [Database.Value] = [.text(player.uuidString)]
        if let kind { sql += " AND kind = ?"; params.append(.text(kind.rawValue)) }
        sql += " ORDER BY created DESC LIMIT \(max(1, limit))"
        return db.query(sql, params).compactMap(Self.memory(from:))
    }

    func search(_ player: UUID, about subject: String, limit: Int = 10) -> [Memory] {
        db.query("SELECT * FROM memories WHERE player_id = ? AND (subject LIKE ? OR text LIKE ?) ORDER BY importance DESC, created DESC LIMIT ?",
                 [.text(player.uuidString), .text("%\(subject)%"), .text("%\(subject)%"), .int(Int64(limit))])
            .compactMap(Self.memory(from:))
    }

    func count(_ player: UUID) -> Int {
        Int(db.query("SELECT COUNT(*) AS n FROM memories WHERE player_id = ?", [.text(player.uuidString)]).first?["n"]?.int ?? 0)
    }

    func lastBase(_ player: UUID) -> Memory? { recent(player, limit: 1, kind: .base).first }

    func forget(_ player: UUID) {
        db.run("DELETE FROM memories WHERE player_id = ?", [.text(player.uuidString)])
        db.run("DELETE FROM relationships WHERE player_id = ?", [.text(player.uuidString)])
    }

    // MARK: Relationships (friendships & rivalries)

    func adjustRelationship(_ player: UUID, with other: String, by delta: Double) {
        let current = relationship(player, with: other)
        let affinity = max(-1, min(1, (current?.affinity ?? 0) + delta))
        let n = (current?.interactions ?? 0) + 1
        db.run("INSERT OR REPLACE INTO relationships (player_id, other, affinity, interactions, updated) VALUES (?, ?, ?, ?, ?)",
               [.text(player.uuidString), .text(other), .real(affinity), .int(Int64(n)), .real(Date().timeIntervalSince1970)])
    }

    func relationship(_ player: UUID, with other: String) -> Relationship? {
        guard let row = db.query("SELECT * FROM relationships WHERE player_id = ? AND other = ?",
                                 [.text(player.uuidString), .text(other)]).first else { return nil }
        return Relationship(other: other, affinity: row["affinity"]?.double ?? 0, interactions: Int(row["interactions"]?.int ?? 0))
    }

    func relationships(_ player: UUID) -> [Relationship] {
        db.query("SELECT * FROM relationships WHERE player_id = ? ORDER BY affinity DESC", [.text(player.uuidString)]).compactMap { row in
            guard let other = row["other"]?.string else { return nil }
            return Relationship(other: other, affinity: row["affinity"]?.double ?? 0, interactions: Int(row["interactions"]?.int ?? 0))
        }
    }

    private static func memory(from row: [String: Database.Value]) -> Memory? {
        guard let id = row["id"]?.int, let pid = row["player_id"]?.string.flatMap(UUID.init(uuidString:)),
              let kind = row["kind"]?.string.flatMap(MemoryKind.init(rawValue:)), let text = row["text"]?.string else { return nil }
        var pos: BlockPos?
        if let x = row["x"]?.int, let y = row["y"]?.int, let z = row["z"]?.int { pos = BlockPos(x: Int(x), y: Int(y), z: Int(z)) }
        return Memory(id: id, playerID: pid, kind: kind, text: text, subject: row["subject"]?.string,
                      importance: row["importance"]?.double ?? 0.5, server: row["server"]?.string, position: pos,
                      created: Date(timeIntervalSince1970: row["created"]?.double ?? 0))
    }
}
