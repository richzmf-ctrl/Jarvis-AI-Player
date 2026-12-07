import Foundation

/// Generates titles, descriptions, chapters and captions strictly from recorded facts.
/// A title is only offered when the event it describes actually happened in the recording.
enum EpisodeWriter {
    static func titles(for sources: [SourceSession], smp: String, episode: Int) -> [String] {
        var out: [String] = []
        let names = sources.map(\.name)
        let lead = names.first ?? "JARVIS"
        let totalDeaths = sources.map(\.deaths).reduce(0, +)
        let distance = Int(sources.map(\.distance).reduce(0, +))
        let met = sources.reduce(Set<String>()) { $0.union($1.playersMet) }.subtracting(names).sorted()
        var minedAll: [String: Int] = [:]
        for s in sources { for (k, v) in s.mined { minedAll[k, default: 0] += v } }
        let top = minedAll.max { $0.value < $1.value }
        let fights = sources.reduce(0) { $0 + $1.attacks.values.reduce(0, +) }
        let dims = sources.reduce(Set<String>()) { $0.union($1.dimensions) }

        if sources.count > 1 {
            out.append("\(names.joined(separator: ", ")) Team Up on \(smp)!")
        }
        if dims.contains("minecraft:the_nether") { out.append("\(lead) Went to the Nether on \(smp)!") }
        if dims.contains("minecraft:the_end") { out.append("\(lead) Reached The End!") }
        if totalDeaths == 1 { out.append("I Died on \(smp)... Here's What Happened") }
        if totalDeaths > 1 { out.append("I Died \(totalDeaths) Times on \(smp)!") }
        if let top, top.value >= 5 {
            out.append("I Mined \(top.value) \(pretty(top.key)) on \(smp)!")
        }
        if fights >= 3 { out.append("Fighting Off Mobs on \(smp)") }
        if let friend = met.first {
            out.append(met.count > 1 ? "Hanging Out With \(met.prefix(3).joined(separator: ", ")) on \(smp)" : "\(lead) and \(friend)'s Day on \(smp)")
        }
        if distance >= 300 { out.append("I Explored \(distance) Blocks of \(smp)!") }
        out.append("\(smp) Episode \(episode): \(lead)'s Day")
        var seen = Set<String>()
        return out.filter { seen.insert($0).inserted }
    }

    static func description(for sources: [SourceSession], smp: String, episode: Int, chapters: [Chapter], disclosure: String) -> String {
        var d = "\(smp) – Episode \(episode)\n\n"
        for s in sources {
            d += "🎮 \(s.name)"
            if let p = s.profile { d += " (\(p.preset.title))" }
            d += ": played for \(Int(s.duration / 60)) min, mined \(s.totalMined) blocks, travelled \(Int(s.distance)) blocks"
            if s.deaths > 0 { d += ", died \(s.deaths)×" }
            if !s.playersMet.isEmpty { d += ", met \(s.playersMet.sorted().prefix(5).joined(separator: ", "))" }
            d += ".\n"
        }
        if !chapters.isEmpty {
            d += "\nChapters:\n"
            for c in chapters { d += "\(timestamp(c.time)) \(c.label)\n" }
        }
        d += "\n\(disclosure)\n"
        d += "Recorded and edited on iPhone with J.A.R.V.I.S. AI Minecraft SMP Studio v\(JARVISLimits.version).\n"
        d += "Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.\n"
        return d
    }

    static func chapters(for segments: [EditSegment], intro: Double, sources: [SourceSession]) -> [Chapter] {
        var chapters = [Chapter(time: 0, label: "Intro")]
        var t = intro
        var lastLabel = ""
        for seg in segments {
            if seg.label != lastLabel && seg.label != "Time-lapse" && seg.outputDuration >= 4 && t - (chapters.last?.time ?? 0) >= 10 {
                let who = sources.count > 1 ? "\(sources[seg.source].name): " : ""
                chapters.append(Chapter(time: t, label: who + seg.label))
                lastLabel = seg.label
            }
            t += seg.outputDuration
        }
        return chapters
    }

    /// SubRip captions from the real chat lines that appear in the edited video.
    static func captions(for segments: [EditSegment], intro: Double, sources: [SourceSession]) -> String {
        var srt = ""
        var n = 1
        var outStart = intro
        for seg in segments {
            let s = sources[seg.source]
            for c in s.chats where c.t >= seg.start && c.t < seg.end {
                let at = outStart + (c.t - seg.start) / seg.speed
                let line = c.name.map { "\($0): \(c.text)" } ?? c.text
                srt += "\(n)\n\(srtTime(at)) --> \(srtTime(at + 4))\n\(line)\n\n"
                n += 1
            }
            outStart += seg.outputDuration
        }
        return srt
    }

    static func pretty(_ block: String) -> String {
        block.replacingOccurrences(of: "_", with: " ").capitalized
    }

    static func timestamp(_ t: Double) -> String {
        let s = Int(t)
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }

    static func srtTime(_ t: Double) -> String {
        let ms = Int((t - floor(t)) * 1000)
        let s = Int(t)
        return String(format: "%02d:%02d:%02d,%03d", s / 3600, (s / 60) % 60, s % 60, ms)
    }
}
