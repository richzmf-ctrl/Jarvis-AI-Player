import Foundation

/// Loosely typed JSON used on the engine bridge. The engine is the source of truth for data
/// shapes; views read the fields they need through the accessors below.
enum JSONValue: Codable, Hashable, Sendable {
    case null
    case bool(Bool)
    case number(Double)
    case string(String)
    case array([JSONValue])
    case object([String: JSONValue])

    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if c.decodeNil() { self = .null; return }
        if let b = try? c.decode(Bool.self) { self = .bool(b); return }
        if let d = try? c.decode(Double.self) { self = .number(d); return }
        if let s = try? c.decode(String.self) { self = .string(s); return }
        if let a = try? c.decode([JSONValue].self) { self = .array(a); return }
        if let o = try? c.decode([String: JSONValue].self) { self = .object(o); return }
        throw DecodingError.dataCorruptedError(in: c, debugDescription: "unsupported JSON value")
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        switch self {
        case .null: try c.encodeNil()
        case .bool(let b): try c.encode(b)
        case .number(let d): try c.encode(d)
        case .string(let s): try c.encode(s)
        case .array(let a): try c.encode(a)
        case .object(let o): try c.encode(o)
        }
    }

    subscript(key: String) -> JSONValue {
        if case .object(let o) = self { return o[key] ?? .null }
        return .null
    }

    subscript(index: Int) -> JSONValue {
        if case .array(let a) = self, index >= 0, index < a.count { return a[index] }
        return .null
    }

    var isNull: Bool { if case .null = self { return true }; return false }
    var string: String? { if case .string(let s) = self { return s }; return nil }
    var double: Double? { if case .number(let d) = self { return d }; return nil }
    var int: Int? { double.map { Int($0) } }
    var bool: Bool? { if case .bool(let b) = self { return b }; return nil }
    var array: [JSONValue] { if case .array(let a) = self { return a }; return [] }
    var object: [String: JSONValue] { if case .object(let o) = self { return o }; return [:] }

    /// Text for display: strings as-is, numbers without trailing .0, everything else as JSON.
    var text: String {
        switch self {
        case .null: return "—"
        case .string(let s): return s
        case .bool(let b): return b ? "yes" : "no"
        case .number(let d): return d.rounded() == d && abs(d) < 1e15 ? String(Int(d)) : String(format: "%.2f", d)
        default: return compactJSON
        }
    }

    var compactJSON: String {
        guard let data = try? JSONEncoder().encode(self) else { return "" }
        return String(decoding: data, as: UTF8.self)
    }

    var prettyJSON: String {
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        guard let data = try? enc.encode(self) else { return "" }
        return String(decoding: data, as: UTF8.self)
    }

    /// Milliseconds-since-epoch fields → Date.
    var date: Date? { double.map { Date(timeIntervalSince1970: $0 / 1000) } }

    func merging(_ other: [String: JSONValue]) -> JSONValue {
        var o = object
        for (k, v) in other { o[k] = v }
        return .object(o)
    }
}

extension JSONValue: ExpressibleByStringLiteral, ExpressibleByIntegerLiteral, ExpressibleByFloatLiteral,
    ExpressibleByBooleanLiteral, ExpressibleByArrayLiteral, ExpressibleByDictionaryLiteral, ExpressibleByNilLiteral {
    init(stringLiteral value: String) { self = .string(value) }
    init(integerLiteral value: Int) { self = .number(Double(value)) }
    init(floatLiteral value: Double) { self = .number(value) }
    init(booleanLiteral value: Bool) { self = .bool(value) }
    init(arrayLiteral elements: JSONValue...) { self = .array(elements) }
    init(dictionaryLiteral elements: (String, JSONValue)...) {
        self = .object(Dictionary(elements, uniquingKeysWith: { _, b in b }))
    }
    init(nilLiteral: ()) { self = .null }
}

extension JSONValue {
    init(_ s: String?) { self = s.map { .string($0) } ?? .null }
    init(_ d: Double) { self = .number(d) }
    init(_ i: Int) { self = .number(Double(i)) }
    init(_ b: Bool) { self = .bool(b) }
    init(strings: [String]) { self = .array(strings.map { .string($0) }) }
}

extension Data {
    /// Decodes a base64 payload into a typed array (little-endian, as produced by Node Buffers).
    func asArray<T>(of: T.Type) -> [T] {
        let n = count / MemoryLayout<T>.stride
        return withUnsafeBytes { raw in Array(raw.bindMemory(to: T.self).prefix(n)) }
    }
}
