import Foundation
import CoreGraphics

struct TimedPosition { let t: Double; let p: Vec3; let yaw: Float }
struct TimedMap { let t: Double; let image: CGImage; let ox: Int; let oz: Int }
struct TimedChat { let t: Double; let name: String?; let text: String; let isSelf: Bool }
struct TimedBanner { let t: Double; let text: String; let weight: Double }

/// Parsed, indexed view of one recorded POV session.
final class SourceSession {
    let info: RecordingInfo
    let profile: AIPlayerProfile?
    let face: CGImage?
    private(set) var positions: [TimedPosition] = []
    private(set) var maps: [TimedMap] = []
    private(set) var chats: [TimedChat] = []
    private(set) var banners: [TimedBanner] = []
    private(set) var nearby: [(t: Double, players: [ReplayPlayer])] = []
    private(set) var health: [(t: Double, value: Double)] = []
    private(set) var activities: [(t: Double, text: String)] = []
    private(set) var duration: Double = 0

    // Facts used for titles/descriptions – all counted from real events.
    private(set) var deaths = 0
    private(set) var deathMessages: [String] = []
    private(set) var mined: [String: Int] = [:]
    private(set) var playersMet = Set<String>()
    private(set) var dimensions = Set<String>()
    private(set) var attacks: [String: Int] = [:]
    private(set) var distance: Double = 0
    private(set) var pickups = 0
    private(set) var messagesSaid = 0

    init(info: RecordingInfo, profile: AIPlayerProfile?) {
        self.info = info
        self.profile = profile
        self.face = profile.flatMap { SkinStore.face(for: $0) }
        let events = ReplayRecorder.loadEvents(info)
        var last: Vec3?
        for e in events {
            duration = max(duration, e.t)
            let pos = e.x.map { Vec3(x: $0, y: e.y ?? 0, z: e.z ?? 0) }
            switch e.type {
            case ReplayEventType.position:
                if let pos {
                    if let l = last { let d = l.horizontalDistance(to: pos); if d < 50 { distance += d } }
                    last = pos
                    positions.append(TimedPosition(t: e.t, p: pos, yaw: e.yaw ?? 0))
                }
            case ReplayEventType.snapshot:
                if let m = e.map, let data = Data(base64Encoded: m), let img = SourceSession.mapImage(data), let ox = e.mapX, let oz = e.mapZ {
                    maps.append(TimedMap(t: e.t, image: img, ox: ox, oz: oz))
                }
            case ReplayEventType.chat:
                if let text = e.text { chats.append(TimedChat(t: e.t, name: e.name, text: text, isSelf: false)) }
                if let n = e.name { playersMet.insert(n) }
            case ReplayEventType.said:
                if let text = e.text { chats.append(TimedChat(t: e.t, name: e.name, text: text, isSelf: true)); messagesSaid += 1 }
            case ReplayEventType.death:
                deaths += 1
                let msg = e.text ?? "died"
                if msg != "died" { deathMessages.append(msg) }
                banners.append(TimedBanner(t: e.t, text: "💀 \(msg == "died" ? "Died" : msg)", weight: 10))
            case ReplayEventType.mined:
                if let b = e.text {
                    let n = Int(e.value ?? 1)
                    mined[b] = max(mined[b] ?? 0, n)
                    banners.append(TimedBanner(t: e.t, text: "⛏ \(b.replacingOccurrences(of: "_", with: " ")) ×\(n)", weight: n == 1 || n % 16 == 0 ? 3 : 1))
                }
            case ReplayEventType.attack:
                if let m = e.text { attacks[m, default: 0] += 1; banners.append(TimedBanner(t: e.t, text: "⚔️ Fighting a \(m)", weight: 4)) }
            case ReplayEventType.dimension:
                if let d = e.text { dimensions.insert(d); banners.append(TimedBanner(t: e.t, text: "🌀 Entered \(d.replacingOccurrences(of: "minecraft:", with: ""))", weight: 8)) }
            case ReplayEventType.nearby:
                if let ps = e.players {
                    nearby.append((e.t, ps))
                    for p in ps { playersMet.insert(p.name) }
                }
            case ReplayEventType.health:
                if let v = e.value { health.append((e.t, v)) }
            case ReplayEventType.activity:
                if let a = e.text { activities.append((e.t, a)) }
            case ReplayEventType.pickup:
                pickups += Int(e.value ?? 1)
            case ReplayEventType.join:
                banners.append(TimedBanner(t: e.t, text: "Joined \(e.text ?? "the server")", weight: 2))
            case ReplayEventType.respawn:
                banners.append(TimedBanner(t: e.t, text: "Respawned", weight: 2))
            default:
                break
            }
        }
        if let own = profile?.username { playersMet.remove(own) }
        playersMet.remove("Server"); playersMet.remove("Someone")
    }

    var name: String { profile?.firstName ?? info.playerName }
    var totalMined: Int { mined.values.reduce(0, +) }
    var topMined: (String, Int)? { mined.max { $0.value < $1.value }.map { ($0.key, $0.value) } }

    static func mapImage(_ rgb: Data) -> CGImage? {
        let n = rgb.count / 3
        let size = Int(Double(n).squareRoot())
        guard size * size * 3 == rgb.count, size > 0 else { return nil }
        var rgba = [UInt8](repeating: 255, count: size * size * 4)
        rgb.withUnsafeBytes { src in
            for i in 0..<(size * size) {
                rgba[i * 4] = src[i * 3]; rgba[i * 4 + 1] = src[i * 3 + 1]; rgba[i * 4 + 2] = src[i * 3 + 2]
            }
        }
        guard let provider = CGDataProvider(data: Data(rgba) as CFData) else { return nil }
        return CGImage(width: size, height: size, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: size * 4,
                       space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }

    // MARK: Indexed lookup

    func position(at t: Double) -> TimedPosition? {
        guard !positions.isEmpty else { return nil }
        var lo = 0, hi = positions.count - 1
        while lo < hi {
            let mid = (lo + hi + 1) / 2
            if positions[mid].t <= t { lo = mid } else { hi = mid - 1 }
        }
        let a = positions[lo]
        guard lo + 1 < positions.count else { return a }
        let b = positions[lo + 1]
        let span = b.t - a.t
        guard span > 0, t > a.t else { return a }
        let f = min(1, (t - a.t) / span)
        return TimedPosition(t: t, p: Vec3(x: a.p.x + (b.p.x - a.p.x) * f, y: a.p.y + (b.p.y - a.p.y) * f, z: a.p.z + (b.p.z - a.p.z) * f), yaw: b.yaw)
    }

    func map(at t: Double) -> TimedMap? { maps.last { $0.t <= t } ?? maps.first }
    func trail(before t: Double, window: Double = 40) -> [Vec3] { positions.filter { $0.t <= t && $0.t >= t - window }.map(\.p) }
    func nearbyPlayers(at t: Double) -> [ReplayPlayer] { nearby.last { $0.t <= t && $0.t > t - 2.5 }?.players ?? [] }
    func healthValue(at t: Double) -> Double { health.last { $0.t <= t }?.value ?? 20 }
    func activity(at t: Double) -> String { activities.last { $0.t <= t }?.text ?? "" }
    func chats(near t: Double) -> [TimedChat] { Array(chats.filter { $0.t <= t && $0.t > t - 4.5 }.suffix(3)) }
    func banner(near t: Double) -> TimedBanner? { banners.filter { $0.t <= t && $0.t > t - 2.5 }.max { $0.weight < $1.weight } }

    /// Interest score of a time window (highlight detection).
    func score(from a: Double, to b: Double) -> Double {
        var s = 0.0
        s += banners.filter { $0.t >= a && $0.t < b }.reduce(0) { $0 + $1.weight }
        s += Double(chats.filter { $0.t >= a && $0.t < b }.count) * 3
        s += Double(nearby.filter { $0.t >= a && $0.t < b }.count) * 0.4
        s += Double(activities.filter { $0.t >= a && $0.t < b }.count) * 0.8
        let moved = positions.filter { $0.t >= a && $0.t < b }
        if let f = moved.first, let l = moved.last { s += min(2, f.p.distance(to: l.p) / 10) }
        return s
    }
}

struct EditSegment {
    let source: Int
    let start: Double
    let end: Double
    let speed: Double
    let label: String
    var outputDuration: Double { (end - start) / speed }
}

/// Automatic editor: highlight detection, uninteresting-footage removal, time-lapse bridging,
/// chronological story ordering across one or more POVs.
enum AutoEditor {
    static func edit(_ sources: [SourceSession], preset: VideoPreset) -> (segments: [EditSegment], note: String?) {
        let window = 6.0
        struct Bucket { let source: Int; let start: Double; let score: Double; let absolute: Date }
        var buckets: [Bucket] = []
        for (i, s) in sources.enumerated() where s.duration > 1 {
            var t = 0.0
            while t < s.duration {
                buckets.append(Bucket(source: i, start: t, score: s.score(from: t, to: t + window),
                                      absolute: s.info.started.addingTimeInterval(t)))
                t += window
            }
        }
        guard !buckets.isEmpty else { return ([], "Recording contains no gameplay events.") }
        let totalSource = sources.map(\.duration).reduce(0, +)
        let introOutro = 6.0
        let budget = max(5, preset.target - introOutro)
        var note: String?
        var chosen: [Bucket]
        if totalSource <= budget {
            chosen = buckets
            if totalSource + introOutro < preset.range.lowerBound {
                note = "Session was \(Int(totalSource)) s long – shorter than the \(preset.title) minimum, so the episode is shorter rather than padded."
            }
        } else {
            let ranked = buckets.filter { $0.score > 0.5 }.sorted { $0.score > $1.score }
            chosen = Array(ranked.prefix(Int(budget * 0.85 / window)))
            if chosen.isEmpty { chosen = Array(buckets.prefix(Int(budget / window))) }
        }
        chosen.sort { $0.absolute < $1.absolute }

        var segments: [EditSegment] = []
        var lastEnd: [Int: Double] = [:]
        for b in chosen {
            let s = sources[b.source]
            let end = min(s.duration, b.start + window)
            if let prevEnd = lastEnd[b.source], b.start - prevEnd > 12, totalSource > budget {
                // Bridge skipped footage with a short time-lapse instead of a hard cut.
                let gap = b.start - prevEnd
                segments.append(EditSegment(source: b.source, start: prevEnd, end: b.start, speed: min(60, gap / 2.5), label: "Time-lapse"))
            }
            if let last = segments.last, last.source == b.source, abs(last.end - b.start) < 0.01, last.speed == 1 {
                segments[segments.count - 1] = EditSegment(source: b.source, start: last.start, end: end, speed: 1, label: last.label)
            } else {
                let label = s.banners.filter { $0.t >= b.start && $0.t < end }.max { $0.weight < $1.weight }?.text
                    ?? s.activity(at: b.start).capitalized
                segments.append(EditSegment(source: b.source, start: b.start, end: end, speed: 1, label: label.isEmpty ? "\(s.name)" : label))
            }
            lastEnd[b.source] = end
        }
        // Shorts: hard cap.
        if preset == .short {
            var total = 0.0
            segments = segments.filter { seg in
                guard total + seg.outputDuration <= budget else { return false }
                total += seg.outputDuration
                return true
            }
        }
        return (segments, note)
    }
}
