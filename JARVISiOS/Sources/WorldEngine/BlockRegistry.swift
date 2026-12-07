import Foundation

struct BlockInfo {
    let name: String
    let minState: Int
    let maxState: Int
    let solid: Bool
    let hardness: Double   // -1 = unbreakable
    let needsTool: Bool
    let fluid: Bool
}

/// Block-state registry for Minecraft Java 1.21.4, loaded from the bundled `blocks-1.21.4.tsv`.
final class BlockRegistry {
    static let shared = BlockRegistry()

    private(set) var blocks: [BlockInfo] = []
    private var stateToBlock: [UInt16] = []
    private var byName: [String: Int] = [:]
    let loaded: Bool

    private init() {
        guard let url = Bundle.main.url(forResource: "blocks-1.21.4", withExtension: "tsv"),
              let text = try? String(contentsOf: url, encoding: .utf8) else {
            loaded = false
            return
        }
        var maxState = 0
        var parsed: [BlockInfo] = []
        for line in text.split(separator: "\n") where !line.hasPrefix("#") {
            let f = line.split(separator: "\t", omittingEmptySubsequences: false)
            guard f.count >= 7, let mn = Int(f[1]), let mx = Int(f[2]) else { continue }
            parsed.append(BlockInfo(name: String(f[0]), minState: mn, maxState: mx, solid: f[3] == "1",
                                    hardness: Double(f[4]) ?? 1, needsTool: f[5] == "1", fluid: f[6] == "1"))
            maxState = max(maxState, mx)
        }
        blocks = parsed
        stateToBlock = [UInt16](repeating: 0, count: maxState + 1)
        for (i, b) in parsed.enumerated() {
            byName[b.name] = i
            for s in b.minState...b.maxState { stateToBlock[s] = UInt16(i) }
        }
        loaded = !parsed.isEmpty
    }

    func info(state: UInt16) -> BlockInfo? {
        let s = Int(state)
        guard s < stateToBlock.count, !blocks.isEmpty else { return nil }
        return blocks[Int(stateToBlock[s])]
    }

    func name(state: UInt16) -> String { info(state: state)?.name ?? "unknown" }
    func isSolid(_ state: UInt16) -> Bool { info(state: state)?.solid ?? (state != 0) }
    func isFluid(_ state: UInt16) -> Bool { info(state: state)?.fluid ?? false }
    func isAir(_ state: UInt16) -> Bool {
        guard let n = info(state: state)?.name else { return state == 0 }
        return n == "air" || n == "cave_air" || n == "void_air"
    }

    func block(named name: String) -> BlockInfo? { byName[name].map { blocks[$0] } }

    /// Approximate dig time in seconds with bare hands (V0.1.0 does not yet model tool speeds).
    func handDigSeconds(state: UInt16) -> Double? {
        guard let b = info(state: state), b.hardness >= 0 else { return nil }
        return b.hardness * (b.needsTool ? 5.0 : 1.5)
    }

    /// Hand-minable blocks that are useful early-game resources.
    func isUsefulHandResource(_ state: UInt16) -> Bool {
        guard let b = info(state: state), !b.needsTool, b.hardness > 0, b.hardness <= 2.5 else { return false }
        let n = b.name
        return n.hasSuffix("_log") || n.hasSuffix("_stem") || n == "dirt" || n == "grass_block" ||
            n == "sand" || n == "gravel" || n == "clay" || n.hasSuffix("_planks") || n == "pumpkin" || n == "melon"
    }

    /// Approximate top-down map colour for replay rendering.
    func mapColor(state: UInt16) -> (UInt8, UInt8, UInt8) {
        let n = name(state: state)
        if n.contains("water") { return (52, 92, 220) }
        if n.contains("lava") { return (230, 100, 20) }
        if n.contains("leaves") { return (40, 120, 40) }
        if n.contains("grass") { return (95, 160, 60) }
        if n.contains("sand") { return (220, 210, 150) }
        if n.contains("snow") || n.contains("ice") { return (235, 240, 250) }
        if n.contains("log") || n.contains("planks") || n.contains("wood") { return (140, 105, 60) }
        if n.contains("dirt") || n.contains("mud") || n.contains("farmland") { return (130, 90, 60) }
        if n.contains("stone") || n.contains("ore") || n.contains("cobble") || n.contains("andesite") ||
            n.contains("granite") || n.contains("diorite") || n.contains("deepslate") { return (120, 120, 125) }
        if n.contains("gravel") { return (140, 135, 130) }
        if n.contains("air") { return (10, 14, 24) }
        return (150, 150, 170)
    }
}
