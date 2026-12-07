import Foundation

/// Minimal Named Binary Tag reader for network ("anonymous") NBT used by 1.20.2+ text components.
indirect enum NBTTag {
    case end
    case byte(Int8)
    case short(Int16)
    case int(Int32)
    case long(Int64)
    case float(Float)
    case double(Double)
    case byteArray([UInt8])
    case string(String)
    case list([NBTTag])
    case compound([String: NBTTag])
    case intArray([Int32])
    case longArray([Int64])

    subscript(key: String) -> NBTTag? {
        if case .compound(let c) = self { return c[key] }
        return nil
    }

    var stringValue: String? {
        if case .string(let s) = self { return s }
        return nil
    }

    /// Flattens a chat text component into plain text.
    var plainText: String {
        switch self {
        case .string(let s): return s
        case .list(let items): return items.map { $0.plainText }.joined()
        case .compound(let c):
            var out = ""
            if let t = c["text"]?.plainText { out += t }
            if let t = c[""]?.plainText { out += t }
            if let key = c["translate"]?.stringValue {
                var args: [String] = []
                if case .list(let w)? = c["with"] { args = w.map { $0.plainText } }
                out += NBTTag.translate(key, args: args)
            }
            if case .list(let extra)? = c["extra"] { out += extra.map { $0.plainText }.joined() }
            return out
        case .byte(let v): return String(v)
        case .short(let v): return String(v)
        case .int(let v): return String(v)
        case .long(let v): return String(v)
        case .float(let v): return String(v)
        case .double(let v): return String(v)
        default: return ""
        }
    }

    static func translate(_ key: String, args: [String]) -> String {
        func a(_ i: Int) -> String { i < args.count ? args[i] : "?" }
        switch key {
        case "chat.type.text": return "<\(a(0))> \(a(1))"
        case "chat.type.announcement": return "[\(a(0))] \(a(1))"
        case "chat.type.emote": return "* \(a(0)) \(a(1))"
        case "multiplayer.player.joined": return "\(a(0)) joined the game"
        case "multiplayer.player.left": return "\(a(0)) left the game"
        case "chat.type.advancement.task", "chat.type.advancement.goal", "chat.type.advancement.challenge":
            return "\(a(0)) has made the advancement \(a(1))"
        default:
            if key.hasPrefix("death.") {
                return "\(a(0)) died (\(key.replacingOccurrences(of: "death.attack.", with: "")))" +
                    (args.count > 1 ? " by \(a(1))" : "")
            }
            return args.isEmpty ? key : "\(key): \(args.joined(separator: ", "))"
        }
    }
}

enum NBT {
    static func readAnonymous(_ r: inout PacketReader) throws -> NBTTag {
        let type = try r.readByte()
        if type == 0 { return .end }
        return try readPayload(type, &r, depth: 0)
    }

    static func readOptionalAnonymous(_ r: inout PacketReader) throws -> NBTTag? {
        guard try r.readBool() else { return nil }
        return try readAnonymous(&r)
    }

    private static func readNBTString(_ r: inout PacketReader) throws -> String {
        let len = Int(try r.readU16())
        let raw = try r.readBytes(len)
        // Modified UTF-8 is identical to UTF-8 for all non-null BMP text we care about.
        return String(decoding: raw, as: UTF8.self)
    }

    static func readPayload(_ type: UInt8, _ r: inout PacketReader, depth: Int) throws -> NBTTag {
        guard depth < 512 else { throw ProtocolError.unsupported("NBT nesting too deep") }
        switch type {
        case 0: return .end
        case 1: return .byte(try r.readI8())
        case 2: return .short(try r.readI16())
        case 3: return .int(try r.readI32())
        case 4: return .long(try r.readI64())
        case 5: return .float(try r.readF32())
        case 6: return .double(try r.readF64())
        case 7:
            let n = Int(try r.readI32())
            return .byteArray(try r.readBytes(n))
        case 8: return .string(try readNBTString(&r))
        case 9:
            let elementType = try r.readByte()
            let n = Int(try r.readI32())
            guard n >= 0, n < 1_000_000 else { throw ProtocolError.endOfBuffer }
            var items: [NBTTag] = []
            items.reserveCapacity(min(n, 1024))
            for _ in 0..<n { items.append(try readPayload(elementType, &r, depth: depth + 1)) }
            return .list(items)
        case 10:
            var dict: [String: NBTTag] = [:]
            while true {
                let t = try r.readByte()
                if t == 0 { break }
                let name = try readNBTString(&r)
                dict[name] = try readPayload(t, &r, depth: depth + 1)
            }
            return .compound(dict)
        case 11:
            let n = Int(try r.readI32())
            guard n >= 0, n < 4_000_000 else { throw ProtocolError.endOfBuffer }
            var arr: [Int32] = []
            arr.reserveCapacity(n)
            for _ in 0..<n { arr.append(try r.readI32()) }
            return .intArray(arr)
        case 12:
            let n = Int(try r.readI32())
            guard n >= 0, n < 2_000_000 else { throw ProtocolError.endOfBuffer }
            var arr: [Int64] = []
            arr.reserveCapacity(n)
            for _ in 0..<n { arr.append(try r.readI64()) }
            return .longArray(arr)
        default:
            throw ProtocolError.unsupported("Unknown NBT tag \(type)")
        }
    }
}

/// Plain-text extraction from JSON text components (used in status and login disconnects).
enum JSONText {
    static func plain(_ json: String) -> String {
        guard let data = json.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data, options: [.fragmentsAllowed]) else { return json }
        return flatten(obj)
    }

    static func flatten(_ obj: Any) -> String {
        if let s = obj as? String { return s }
        if let arr = obj as? [Any] { return arr.map(flatten).joined() }
        if let d = obj as? [String: Any] {
            var out = (d["text"] as? String) ?? ""
            if let key = d["translate"] as? String {
                let args = (d["with"] as? [Any])?.map(flatten) ?? []
                out += NBTTag.translate(key, args: args)
            }
            if let extra = d["extra"] as? [Any] { out += extra.map(flatten).joined() }
            return out
        }
        return ""
    }
}
