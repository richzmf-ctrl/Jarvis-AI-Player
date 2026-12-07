import Foundation

/// JARVIS POV CAPTURE V1 — recording modes and their V0.1.0 status.
enum POVRecordingMode: String, CaseIterable, Identifiable {
    case lightweightReplay, liveVideo
    var id: String { rawValue }
    var title: String { self == .lightweightReplay ? "Lightweight Replay Recording" : "Live Video Recording" }
    var status: String {
        switch self {
        case .lightweightReplay:
            return "Implemented: records real positions, world snapshots, chat, events and nearby players per AI player; rendered after the session by Creator Studio."
        case .liveVideo:
            return "Not yet implemented: requires the 3D MinecraftRenderer (not in this build)."
        }
    }
}
