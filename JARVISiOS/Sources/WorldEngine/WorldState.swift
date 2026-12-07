import Foundation

/// Decoded 16x16 column of 16x16x16 sections. Each section stores block-state IDs (nil = all air).
final class ChunkColumn {
    let x: Int32
    let z: Int32
    var sections: [[UInt16]?]

    init(x: Int32, z: Int32, sectionCount: Int) {
        self.x = x
        self.z = z
        sections = Array(repeating: nil, count: sectionCount)
    }
}

/// Client-side world model built from real server chunk packets.
final class WorldState {
    private(set) var minY: Int = -64
    private(set) var sectionCount: Int = 24
    private var chunks: [Int64: ChunkColumn] = [:]
    private(set) var dimension: String = "minecraft:overworld"
    let registry = BlockRegistry.shared

    var loadedChunkCount: Int { chunks.count }

    func setDimension(_ name: String) {
        dimension = name
        chunks.removeAll()
        switch name {
        case "minecraft:the_nether", "minecraft:the_end":
            minY = 0; sectionCount = 16
        default:
            minY = -64; sectionCount = 24
        }
    }

    private static func key(_ x: Int32, _ z: Int32) -> Int64 {
        (Int64(x) << 32) | Int64(UInt32(bitPattern: z))
    }

    func unloadChunk(x: Int32, z: Int32) { chunks.removeValue(forKey: WorldState.key(x, z)) }

    func clear() { chunks.removeAll() }

    func isLoaded(blockX: Int, blockZ: Int) -> Bool {
        chunks[WorldState.key(Int32(blockX >> 4), Int32(blockZ >> 4))] != nil
    }

    /// Parses the "Chunk Data and Update Light" payload (after packet ID).
    func loadChunkPacket(_ reader: PacketReader) throws {
        var r = reader
        let cx = try r.readI32()
        let cz = try r.readI32()
        _ = try NBT.readAnonymous(&r) // heightmaps
        let size = Int(try r.readVarInt())
        let data = try r.readBytes(size)
        var dr = PacketReader(data)
        let column = ChunkColumn(x: cx, z: cz, sectionCount: sectionCount)
        var index = 0
        while dr.remaining > 0 && index < sectionCount {
            let blockCount = try dr.readI16()
            let states = try WorldState.readPalettedContainer(&dr, entries: 4096, minIndirect: 4, maxIndirect: 8)
            _ = try WorldState.readPalettedContainer(&dr, entries: 64, minIndirect: 1, maxIndirect: 3) // biomes
            if blockCount != 0 || states.contains(where: { $0 != 0 }) {
                column.sections[index] = states
            }
            index += 1
        }
        chunks[WorldState.key(cx, cz)] = column
    }

    static func readPalettedContainer(_ r: inout PacketReader, entries: Int, minIndirect: Int, maxIndirect: Int) throws -> [UInt16] {
        let bitsPerEntry = Int(try r.readByte())
        if bitsPerEntry == 0 {
            let value = UInt16(truncatingIfNeeded: try r.readVarInt())
            let longs = Int(try r.readVarInt())
            try r.skip(longs * 8)
            return [UInt16](repeating: value, count: entries)
        }
        var palette: [UInt16]? = nil
        var bits = bitsPerEntry
        if bitsPerEntry <= maxIndirect {
            bits = max(bitsPerEntry, minIndirect)
            let n = Int(try r.readVarInt())
            guard n >= 0, n <= 4096 else { throw ProtocolError.endOfBuffer }
            var p: [UInt16] = []
            p.reserveCapacity(n)
            for _ in 0..<n { p.append(UInt16(truncatingIfNeeded: try r.readVarInt())) }
            palette = p
        }
        let longCount = Int(try r.readVarInt())
        guard bits > 0, bits <= 32 else { throw ProtocolError.endOfBuffer }
        let perLong = 64 / bits
        let mask: UInt64 = (UInt64(1) << UInt64(bits)) - 1
        var out = [UInt16](repeating: 0, count: entries)
        var i = 0
        for _ in 0..<longCount {
            let l = UInt64(bitPattern: try r.readI64())
            var j = 0
            while j < perLong && i < entries {
                let v = Int((l >> UInt64(j * bits)) & mask)
                if let p = palette {
                    out[i] = v < p.count ? p[v] : 0
                } else {
                    out[i] = UInt16(truncatingIfNeeded: v)
                }
                i += 1
                j += 1
            }
        }
        return out
    }

    func blockState(_ p: BlockPos) -> UInt16? {
        guard let col = chunks[WorldState.key(Int32(p.x >> 4), Int32(p.z >> 4))] else { return nil }
        let si = (p.y - minY) >> 4
        guard si >= 0, si < col.sections.count else { return 0 }
        guard let section = col.sections[si] else { return 0 }
        let ly = (p.y - minY) & 15, lz = p.z & 15, lx = p.x & 15
        return section[(ly * 16 + lz) * 16 + lx]
    }

    func setBlock(_ p: BlockPos, state: UInt16) {
        guard let col = chunks[WorldState.key(Int32(p.x >> 4), Int32(p.z >> 4))] else { return }
        let si = (p.y - minY) >> 4
        guard si >= 0, si < col.sections.count else { return }
        if col.sections[si] == nil {
            if state == 0 { return }
            col.sections[si] = [UInt16](repeating: 0, count: 4096)
        }
        let ly = (p.y - minY) & 15, lz = p.z & 15, lx = p.x & 15
        col.sections[si]![(ly * 16 + lz) * 16 + lx] = state
    }

    func applySectionUpdate(_ reader: PacketReader) throws -> [BlockPos] {
        var r = reader
        let packed = try r.readI64()
        let sx = Int(packed >> 42)
        let sz = Int((packed << 22) >> 42)
        let sy = Int((packed << 44) >> 44)
        let n = Int(try r.readVarInt())
        var changed: [BlockPos] = []
        for _ in 0..<n {
            let rec = try r.readVarLong()
            let state = UInt16(truncatingIfNeeded: rec >> 12)
            let lx = Int((rec >> 8) & 15), lz = Int((rec >> 4) & 15), ly = Int(rec & 15)
            let pos = BlockPos(x: sx * 16 + lx, y: sy * 16 + ly, z: sz * 16 + lz)
            setBlock(pos, state: state)
            changed.append(pos)
        }
        return changed
    }

    // MARK: - Queries used by navigation and planning

    func isSolid(_ p: BlockPos) -> Bool {
        guard let s = blockState(p) else { return true } // unloaded = treat as wall
        return registry.isSolid(s)
    }

    func isPassable(_ p: BlockPos) -> Bool {
        guard let s = blockState(p) else { return false }
        return !registry.isSolid(s) && !registry.isFluidDangerous(s)
    }

    func isWater(_ p: BlockPos) -> Bool {
        guard let s = blockState(p) else { return false }
        return registry.name(state: s) == "water"
    }

    /// A position an entity can stand in: feet + head clear, solid block below.
    func isStandable(_ p: BlockPos) -> Bool {
        isPassable(p) && isPassable(p.offset(0, 1, 0)) && (isSolid(p.offset(0, -1, 0)) || isWater(p))
    }

    /// Finds the nearest block state matching `predicate` within `radius` around `center`.
    func findNearest(from center: BlockPos, radius: Int, verticalRadius: Int = 8, where predicate: (UInt16) -> Bool) -> BlockPos? {
        var best: BlockPos?
        var bestD = Int.max
        for dy in -verticalRadius...verticalRadius {
            for dx in -radius...radius {
                for dz in -radius...radius {
                    let d = dx * dx + dy * dy * 2 + dz * dz
                    if d >= bestD { continue }
                    let p = center.offset(dx, dy, dz)
                    if let s = blockState(p), s != 0, predicate(s) {
                        best = p
                        bestD = d
                    }
                }
            }
        }
        return best
    }

    /// Highest non-air block at (x, z) within the loaded column, for map rendering.
    func topBlock(x: Int, z: Int, below maxY: Int) -> (y: Int, state: UInt16)? {
        var y = maxY
        while y >= minY {
            if let s = blockState(BlockPos(x: x, y: y, z: z)) {
                if !registry.isAir(s) { return (y, s) }
            } else {
                return nil
            }
            y -= 1
        }
        return nil
    }
}

extension BlockRegistry {
    func isFluidDangerous(_ state: UInt16) -> Bool {
        let n = name(state: state)
        return n == "lava" || n == "fire" || n == "soul_fire" || n == "sweet_berry_bush" ||
            n == "powder_snow" || n == "cactus" || n == "magma_block" || n == "cobweb"
    }
}
