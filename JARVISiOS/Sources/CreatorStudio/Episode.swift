import Foundation

enum VideoPreset: String, Codable, CaseIterable, Identifiable {
    case short, highlights, standard, smp, extended
    var id: String { rawValue }
    var title: String {
        switch self {
        case .short: return "YouTube Short (15–60 s)"
        case .highlights: return "Highlights (3–8 min)"
        case .standard: return "Standard episode (10–20 min)"
        case .smp: return "SMP episode (20–30 min)"
        case .extended: return "Extended special (≤45 min)"
        }
    }
    var range: ClosedRange<Double> {
        switch self {
        case .short: return 15...60
        case .highlights: return 180...480
        case .standard: return 600...1200
        case .smp: return 1200...1800
        case .extended: return 60...2700
        }
    }
    var target: Double {
        switch self {
        case .short: return 50
        case .highlights: return 300
        case .standard: return 900
        case .smp: return 1500
        case .extended: return 2700
        }
    }
    var vertical: Bool { self == .short }
}

enum VideoResolution: String, Codable, CaseIterable, Identifiable {
    case p720, p1080
    var id: String { rawValue }
    var title: String { self == .p720 ? "720p" : "1080p" }
    func size(vertical: Bool) -> (Int, Int) {
        let (w, h) = self == .p720 ? (1280, 720) : (1920, 1080)
        return vertical ? (h, w) : (w, h)
    }
}

struct Chapter: Codable, Hashable {
    var time: Double
    var label: String
}

enum EpisodeStatus: String, Codable { case rendering, draft, approved, exported, failed }

struct Episode: Codable, Identifiable, Hashable {
    var id = UUID()
    var playerIDs: [UUID]
    var playerNames: [String]
    var smpName: String
    var number: Int
    var series: String
    var title: String
    var alternateTitles: [String]
    var description: String
    var chapters: [Chapter]
    var videoFile: String
    var thumbnailFile: String
    var captionsFile: String
    var recordingIDs: [UUID]
    var preset: VideoPreset
    var resolution: VideoResolution
    var duration: Double
    var sourceDuration: Double
    var created = Date()
    var status: EpisodeStatus = .draft
    var notes: String = ""
    var scheduledFor: Date?

    var videoURL: URL { AppPaths.videos.appendingPathComponent(videoFile) }
    var thumbnailURL: URL { AppPaths.videos.appendingPathComponent(thumbnailFile) }
    var captionsURL: URL { AppPaths.videos.appendingPathComponent(captionsFile) }
    var isCollab: Bool { playerIDs.count > 1 }
}

enum EpisodeStore {
    static func all() -> [Episode] {
        Database.shared.query("SELECT json FROM episodes ORDER BY created DESC").compactMap { row in
            guard let s = row["json"]?.string, let d = s.data(using: .utf8) else { return nil }
            return try? JSONDecoder.jarvis.decode(Episode.self, from: d)
        }
    }

    static func save(_ e: Episode) {
        guard let data = try? JSONEncoder.jarvis.encode(e), let json = String(data: data, encoding: .utf8) else { return }
        Database.shared.run("INSERT OR REPLACE INTO episodes (id, player_id, json, created) VALUES (?, ?, ?, ?)",
                            [.text(e.id.uuidString), .text(e.playerIDs.first?.uuidString ?? ""), .text(json), .real(e.created.timeIntervalSince1970)])
    }

    static func delete(_ e: Episode) {
        for u in [e.videoURL, e.thumbnailURL, e.captionsURL] { try? FileManager.default.removeItem(at: u) }
        Database.shared.run("DELETE FROM episodes WHERE id = ?", [.text(e.id.uuidString)])
    }
}
