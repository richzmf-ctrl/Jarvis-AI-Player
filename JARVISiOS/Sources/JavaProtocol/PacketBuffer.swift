import Foundation

/// Errors raised by the JARVIS native Minecraft protocol stack.
enum ProtocolError: Error, LocalizedError {
    case endOfBuffer
    case varIntTooBig
    case invalidString
    case packetTooLarge(Int)
    case decompressionFailed
    case compressionFailed
    case timeout
    case closed(String)
    case unsupported(String)

    var errorDescription: String? {
        switch self {
        case .endOfBuffer: return "Unexpected end of packet data"
        case .varIntTooBig: return "VarInt is too big"
        case .invalidString: return "Invalid UTF-8 string"
        case .packetTooLarge(let n): return "Packet too large (\(n) bytes)"
        case .decompressionFailed: return "zlib decompression failed"
        case .compressionFailed: return "zlib compression failed"
        case .timeout: return "Timed out"
        case .closed(let r): return r
        case .unsupported(let r): return r
        }
    }
}

/// Big-endian Minecraft wire-format writer.
struct PacketWriter {
    private(set) var bytes: [UInt8] = []

    init() {}

    mutating func writeByte(_ b: UInt8) { bytes.append(b) }
    mutating func writeI8(_ v: Int8) { bytes.append(UInt8(bitPattern: v)) }
    mutating func writeBytes(_ b: [UInt8]) { bytes.append(contentsOf: b) }
    mutating func writeBool(_ v: Bool) { bytes.append(v ? 1 : 0) }

    mutating func writeVarInt(_ value: Int32) {
        var v = UInt32(bitPattern: value)
        repeat {
            var b = UInt8(v & 0x7F)
            v >>= 7
            if v != 0 { b |= 0x80 }
            bytes.append(b)
        } while v != 0
    }

    mutating func writeVarInt(_ value: Int) { writeVarInt(Int32(truncatingIfNeeded: value)) }

    mutating func writeString(_ s: String) {
        let utf8 = Array(s.utf8)
        writeVarInt(utf8.count)
        bytes.append(contentsOf: utf8)
    }

    mutating func writeU16(_ v: UInt16) {
        bytes.append(UInt8(v >> 8))
        bytes.append(UInt8(v & 0xFF))
    }

    mutating func writeI16(_ v: Int16) { writeU16(UInt16(bitPattern: v)) }

    mutating func writeI32(_ v: Int32) {
        let u = UInt32(bitPattern: v)
        bytes.append(UInt8((u >> 24) & 0xFF))
        bytes.append(UInt8((u >> 16) & 0xFF))
        bytes.append(UInt8((u >> 8) & 0xFF))
        bytes.append(UInt8(u & 0xFF))
    }

    mutating func writeI64(_ v: Int64) {
        let u = UInt64(bitPattern: v)
        var shift: UInt64 = 56
        while true {
            bytes.append(UInt8((u >> shift) & 0xFF))
            if shift == 0 { break }
            shift -= 8
        }
    }

    mutating func writeF32(_ v: Float) { writeI32(Int32(bitPattern: v.bitPattern)) }
    mutating func writeF64(_ v: Double) { writeI64(Int64(bitPattern: v.bitPattern)) }

    mutating func writeUUID(_ uuid: UUID) {
        let t = uuid.uuid
        bytes.append(contentsOf: [t.0, t.1, t.2, t.3, t.4, t.5, t.6, t.7,
                                  t.8, t.9, t.10, t.11, t.12, t.13, t.14, t.15])
    }

    /// Packed block position: x (26 bits) | z (26 bits) | y (12 bits).
    mutating func writePosition(x: Int, y: Int, z: Int) {
        let v: Int64 = ((Int64(x) & 0x3FFFFFF) << 38) | ((Int64(z) & 0x3FFFFFF) << 12) | (Int64(y) & 0xFFF)
        writeI64(v)
    }
}

/// Big-endian Minecraft wire-format reader over a byte array.
struct PacketReader {
    let bytes: [UInt8]
    private(set) var index: Int

    init(_ bytes: [UInt8], index: Int = 0) {
        self.bytes = bytes
        self.index = index
    }

    var remaining: Int { bytes.count - index }

    mutating func readByte() throws -> UInt8 {
        guard index < bytes.count else { throw ProtocolError.endOfBuffer }
        let b = bytes[index]
        index += 1
        return b
    }

    mutating func readI8() throws -> Int8 { Int8(bitPattern: try readByte()) }
    mutating func readBool() throws -> Bool { try readByte() != 0 }

    mutating func readBytes(_ n: Int) throws -> [UInt8] {
        guard n >= 0, index + n <= bytes.count else { throw ProtocolError.endOfBuffer }
        let slice = Array(bytes[index..<(index + n)])
        index += n
        return slice
    }

    mutating func skip(_ n: Int) throws {
        guard n >= 0, index + n <= bytes.count else { throw ProtocolError.endOfBuffer }
        index += n
    }

    mutating func readRest() -> [UInt8] {
        let slice = Array(bytes[index...])
        index = bytes.count
        return slice
    }

    mutating func readVarInt() throws -> Int32 {
        var result: UInt32 = 0
        var shift: UInt32 = 0
        while true {
            let b = try readByte()
            result |= UInt32(b & 0x7F) << shift
            if b & 0x80 == 0 { break }
            shift += 7
            if shift >= 35 { throw ProtocolError.varIntTooBig }
        }
        return Int32(bitPattern: result)
    }

    mutating func readVarLong() throws -> Int64 {
        var result: UInt64 = 0
        var shift: UInt64 = 0
        while true {
            let b = try readByte()
            result |= UInt64(b & 0x7F) << shift
            if b & 0x80 == 0 { break }
            shift += 7
            if shift >= 70 { throw ProtocolError.varIntTooBig }
        }
        return Int64(bitPattern: result)
    }

    mutating func readU16() throws -> UInt16 {
        let a = UInt16(try readByte())
        let b = UInt16(try readByte())
        return (a << 8) | b
    }

    mutating func readI16() throws -> Int16 { Int16(bitPattern: try readU16()) }

    mutating func readI32() throws -> Int32 {
        var v: UInt32 = 0
        for _ in 0..<4 { v = (v << 8) | UInt32(try readByte()) }
        return Int32(bitPattern: v)
    }

    mutating func readI64() throws -> Int64 {
        var v: UInt64 = 0
        for _ in 0..<8 { v = (v << 8) | UInt64(try readByte()) }
        return Int64(bitPattern: v)
    }

    mutating func readF32() throws -> Float { Float(bitPattern: UInt32(bitPattern: try readI32())) }
    mutating func readF64() throws -> Double { Double(bitPattern: UInt64(bitPattern: try readI64())) }

    mutating func readString(maxLength: Int = 262_144) throws -> String {
        let n = Int(try readVarInt())
        guard n >= 0, n <= maxLength * 4 else { throw ProtocolError.invalidString }
        let raw = try readBytes(n)
        guard let s = String(bytes: raw, encoding: .utf8) else { throw ProtocolError.invalidString }
        return s
    }

    mutating func readUUID() throws -> UUID {
        let b = try readBytes(16)
        return UUID(uuid: (b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
                           b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15]))
    }

    mutating func readPosition() throws -> BlockPos {
        let v = try readI64()
        let x = Int(v >> 38)
        let y = Int((v << 52) >> 52)
        let z = Int((v << 26) >> 38)
        return BlockPos(x: x, y: y, z: z)
    }
}

/// Integer block coordinate.
struct BlockPos: Hashable, Codable, CustomStringConvertible {
    var x: Int
    var y: Int
    var z: Int

    var description: String { "(\(x), \(y), \(z))" }

    func offset(_ dx: Int, _ dy: Int, _ dz: Int) -> BlockPos { BlockPos(x: x + dx, y: y + dy, z: z + dz) }

    func distanceSquared(to o: BlockPos) -> Int {
        let dx = x - o.x, dy = y - o.y, dz = z - o.z
        return dx * dx + dy * dy + dz * dz
    }
}

/// Floating point world position.
struct Vec3: Codable, Equatable {
    var x: Double
    var y: Double
    var z: Double

    static let zero = Vec3(x: 0, y: 0, z: 0)

    var blockPos: BlockPos { BlockPos(x: Int(floor(x)), y: Int(floor(y)), z: Int(floor(z))) }

    func distance(to o: Vec3) -> Double {
        let dx = x - o.x, dy = y - o.y, dz = z - o.z
        return (dx * dx + dy * dy + dz * dz).squareRoot()
    }

    func horizontalDistance(to o: Vec3) -> Double {
        let dx = x - o.x, dz = z - o.z
        return (dx * dx + dz * dz).squareRoot()
    }
}
