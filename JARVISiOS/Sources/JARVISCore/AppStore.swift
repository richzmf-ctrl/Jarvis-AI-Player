import Foundation
import SwiftUI

/// Main persistent store for AI player profiles, servers and app settings (SQLite-backed).
@MainActor
final class AppStore: ObservableObject {
    static let shared = AppStore()
    private let db = Database.shared

    @Published private(set) var players: [AIPlayerProfile] = []
    @Published private(set) var servers: [ServerProfile] = []
    @Published var ownerName: String { didSet { db.setValue(ownerName, for: "ownerName") } }
    @Published var defaultServerID: UUID? { didSet { db.setValue(defaultServerID?.uuidString ?? "", for: "defaultServer") } }
    @Published var speakAloud: Bool { didSet { db.setValue(speakAloud ? "1" : "0", for: "speakAloud") } }
    @Published var recordByDefault: Bool { didSet { db.setValue(recordByDefault ? "1" : "0", for: "recordByDefault") } }
    @Published var autoEditRecordings: Bool { didSet { db.setValue(autoEditRecordings ? "1" : "0", for: "autoEdit") } }
    @Published var resumeAfterBackground: Bool { didSet { db.setValue(resumeAfterBackground ? "1" : "0", for: "resumeAfterBackground") } }
    @Published var voiceConsent: Bool { didSet { db.setValue(voiceConsent ? "1" : "0", for: "voiceConsent") } }
    @Published var maxRecordingStorageGB: Double { didSet { db.setValue(String(maxRecordingStorageGB), for: "maxRecordingGB") } }
    @Published var aiDisclosure: String { didSet { db.setValue(aiDisclosure, for: "aiDisclosure") } }

    private init() {
        ownerName = db.value(for: "ownerName") ?? ""
        defaultServerID = db.value(for: "defaultServer").flatMap(UUID.init(uuidString:))
        speakAloud = db.value(for: "speakAloud") == "1"
        recordByDefault = (db.value(for: "recordByDefault") ?? "1") == "1"
        autoEditRecordings = db.value(for: "autoEdit") == "1"
        resumeAfterBackground = (db.value(for: "resumeAfterBackground") ?? "1") == "1"
        voiceConsent = db.value(for: "voiceConsent") == "1"
        maxRecordingStorageGB = Double(db.value(for: "maxRecordingGB") ?? "") ?? 5
        aiDisclosure = db.value(for: "aiDisclosure") ?? "This video features AI-controlled Minecraft players (JARVIS AI) alongside human players. AI players are identified by name in the description."
        reload()
    }

    func reload() {
        players = db.loadDocuments("players", as: AIPlayerProfile.self).sorted { $0.createdAt < $1.createdAt }
        servers = db.loadDocuments("servers", as: ServerProfile.self).sorted { $0.createdAt < $1.createdAt }
    }

    var canAddPlayer: Bool { players.count < JARVISLimits.maxSavedPlayers }

    enum StoreError: LocalizedError {
        case limitReached, invalidUsername, duplicateUsername
        var errorDescription: String? {
            switch self {
            case .limitReached: return "V0.1.0 supports up to \(JARVISLimits.maxSavedPlayers) saved AI players."
            case .invalidUsername: return "Minecraft usernames must be 3–16 characters: letters, numbers and underscores."
            case .duplicateUsername: return "Another AI player already uses that username."
            }
        }
    }

    func save(_ p: AIPlayerProfile) throws {
        guard JavaClient.isValidUsername(p.username) else { throw StoreError.invalidUsername }
        if players.contains(where: { $0.id != p.id && $0.username.caseInsensitiveCompare(p.username) == .orderedSame }) {
            throw StoreError.duplicateUsername
        }
        if !players.contains(where: { $0.id == p.id }) && !canAddPlayer { throw StoreError.limitReached }
        db.saveDocument("players", id: p.id.uuidString, p)
        if let i = players.firstIndex(where: { $0.id == p.id }) { players[i] = p } else { players.append(p) }
    }

    func delete(_ p: AIPlayerProfile) {
        db.deleteDocument("players", id: p.id.uuidString)
        MemoryStore.shared.forget(p.id)
        players.removeAll { $0.id == p.id }
    }

    func player(_ id: UUID) -> AIPlayerProfile? { players.first { $0.id == id } }

    func save(_ s: ServerProfile) {
        db.saveDocument("servers", id: s.id.uuidString, s)
        if let i = servers.firstIndex(where: { $0.id == s.id }) { servers[i] = s } else { servers.append(s) }
        if defaultServerID == nil { defaultServerID = s.id }
    }

    func delete(_ s: ServerProfile) {
        db.deleteDocument("servers", id: s.id.uuidString)
        servers.removeAll { $0.id == s.id }
        if defaultServerID == s.id { defaultServerID = servers.first?.id }
    }

    var defaultServer: ServerProfile? { servers.first { $0.id == defaultServerID } ?? servers.first }

    func incrementEpisodes(for playerID: UUID) -> Int {
        guard var p = player(playerID) else { return 1 }
        p.episodeCount += 1
        try? save(p)
        return p.episodeCount
    }
}
