import Foundation
import Network
import CryptoKit

/// Client for ZMF SecureLink, the encrypted control link to the Windows home runtime
/// (protocol: engine/src/remote/secureLink.js).
///
/// Greeting lines carry only random nonces; every later frame is AES-256-GCM with keys derived by
/// HKDF-SHA256 from the 32-byte pairing key, and nonce counters must increase by exactly one.
final class RemoteLink: @unchecked Sendable {
    enum LinkError: LocalizedError {
        case badCode, closed, timeout(String), protocolError(String), remote(String)
        var errorDescription: String? {
            switch self {
            case .badCode: return "That is not a ZMF pairing code (it starts with ZMF1-)."
            case .closed: return "The home runtime connection is closed."
            case .timeout(let m): return "The home runtime did not answer (\(m))."
            case .protocolError(let m): return "Home runtime link: \(m)"
            case .remote(let m): return m
            }
        }
    }

    private let queue = DispatchQueue(label: "zmf.remotelink")
    private let psk: Data
    private var conn: NWConnection?
    private var buffer = Data()
    private var greeted = false
    private var clientNonce = Data()
    private var c2s: SymmetricKey?
    private var s2c: SymmetricKey?
    private var tx: UInt64 = 0
    private var rx: UInt64 = 0
    private var nextId = 1
    private var connectedFlag = false
    private var closed = false
    private var pending: [Int: CheckedContinuation<JSONValue, Error>] = [:]
    private var authContinuation: CheckedContinuation<Void, Error>?
    private static let aad = Data("zmf1".utf8)

    /// Called on the main queue.
    var onEvent: ((String, JSONValue) -> Void)?
    var onClose: (() -> Void)?

    var isConnected: Bool { queue.sync { connectedFlag } }

    init(psk: Data) { self.psk = psk }

    static func parse(code: String) throws -> Data {
        let t = code.trimmingCharacters(in: .whitespacesAndNewlines)
        guard t.hasPrefix("ZMF1-") else { throw LinkError.badCode }
        var b64 = String(t.dropFirst(5)).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while b64.count % 4 != 0 { b64 += "=" }
        guard let d = Data(base64Encoded: b64), d.count == 32 else { throw LinkError.badCode }
        return d
    }

    private var pairId: String {
        Array(SHA256.hash(data: psk)).prefix(4).map { String(format: "%02x", $0) }.joined()
    }

    func connect(host: String, port: UInt16, timeout: TimeInterval = 8) async throws {
        guard let p = NWEndpoint.Port(rawValue: port) else { throw LinkError.protocolError("invalid port") }
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<Void, Error>) in
            queue.async {
                self.authContinuation = cont
                var nonce = [UInt8](repeating: 0, count: 16)
                _ = SecRandomCopyBytes(kSecRandomDefault, nonce.count, &nonce)
                self.clientNonce = Data(nonce)
                let c = NWConnection(host: NWEndpoint.Host(host), port: p, using: .tcp)
                self.conn = c
                c.stateUpdateHandler = { [weak self] state in
                    guard let self else { return }
                    switch state {
                    case .ready:
                        let hello: [String: Any] = ["zmf": "remote", "v": 1, "pair": self.pairId, "nonce": self.clientNonce.base64EncodedString()]
                        guard var line = try? JSONSerialization.data(withJSONObject: hello) else { return }
                        line.append(10)
                        c.send(content: line, completion: .contentProcessed { _ in })
                        self.receive()
                    case .failed(let error):
                        self.fail(LinkError.protocolError(error.localizedDescription))
                    case .cancelled:
                        self.fail(LinkError.closed)
                    default:
                        break
                    }
                }
                c.start(queue: self.queue)
                self.queue.asyncAfter(deadline: .now() + timeout) {
                    if self.authContinuation != nil { self.fail(LinkError.timeout("handshake")) }
                }
            }
        }
    }

    func call(_ method: String, _ params: JSONValue = [:], timeout: TimeInterval = 60) async throws -> JSONValue {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<JSONValue, Error>) in
            queue.async {
                guard self.connectedFlag else { cont.resume(throwing: LinkError.closed); return }
                let id = self.nextId
                self.nextId += 1
                self.pending[id] = cont
                self.sendFrame(["type": "req", "id": JSONValue(id), "method": .string(method), "params": params])
                self.queue.asyncAfter(deadline: .now() + timeout) {
                    if let p = self.pending.removeValue(forKey: id) { p.resume(throwing: LinkError.timeout(method)) }
                }
            }
        }
    }

    func close() { queue.async { self.fail(LinkError.closed) } }

    // MARK: Internals (all on `queue`)

    private func receive() {
        conn?.receive(minimumIncompleteLength: 1, maximumLength: 1 << 16) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            if let data, !data.isEmpty {
                self.buffer.append(data)
                self.process()
            }
            if isComplete || error != nil { self.fail(LinkError.closed); return }
            if !self.closed { self.receive() }
        }
    }

    private func process() {
        if !greeted {
            guard let i = buffer.firstIndex(of: 10) else { return }
            let line = Data(buffer[buffer.startIndex..<i])
            buffer = Data(buffer[buffer.index(after: i)...])
            greeted = true
            guard let obj = try? JSONSerialization.jsonObject(with: line) as? [String: Any],
                  let n = obj["nonce"] as? String, let serverNonce = Data(base64Encoded: n), serverNonce.count == 16 else {
                fail(LinkError.protocolError("bad greeting")); return
            }
            let ikm = SymmetricKey(data: psk)
            let salt = clientNonce + serverNonce
            c2s = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("zmf-remote-v1 c2s".utf8), outputByteCount: 32)
            s2c = HKDF<SHA256>.deriveKey(inputKeyMaterial: ikm, salt: salt, info: Data("zmf-remote-v1 s2c".utf8), outputByteCount: 32)
            sendFrame(["type": "auth"])
        }
        while buffer.count >= 4 {
            let h = [UInt8](buffer.prefix(4))
            let len = Int(h[0]) << 24 | Int(h[1]) << 16 | Int(h[2]) << 8 | Int(h[3])
            guard len <= 8 * 1024 * 1024 else { fail(LinkError.protocolError("frame too large")); return }
            guard buffer.count >= 4 + len else { break }
            let body = Data(buffer.subdata(in: buffer.startIndex + 4 ..< buffer.startIndex + 4 + len))
            buffer = Data(buffer.dropFirst(4 + len))
            do { handle(try openFrame(body)) } catch { fail(LinkError.protocolError("frame rejected")); return }
            if closed { return }
        }
    }

    private func nonce(_ n: UInt64) -> Data {
        var d = Data(count: 4)
        var be = n.bigEndian
        withUnsafeBytes(of: &be) { d.append(contentsOf: $0) }
        return d
    }

    private func sendFrame(_ obj: JSONValue) {
        guard let c = conn, let key = c2s, let pt = try? JSONEncoder().encode(obj) else { return }
        let iv = nonce(tx)
        guard let gcmNonce = try? AES.GCM.Nonce(data: iv),
              let box = try? AES.GCM.seal(pt, using: key, nonce: gcmNonce, authenticating: RemoteLink.aad) else { return }
        tx += 1
        let body = iv + box.ciphertext + box.tag
        var frame = Data()
        var len = UInt32(body.count).bigEndian
        withUnsafeBytes(of: &len) { frame.append(contentsOf: $0) }
        frame.append(body)
        c.send(content: frame, completion: .contentProcessed { _ in })
    }

    private func openFrame(_ body: Data) throws -> JSONValue {
        guard body.count >= 28, let key = s2c else { throw LinkError.protocolError("short frame") }
        let iv = Data(body.prefix(12))
        let counter = iv.suffix(8).reduce(UInt64(0)) { ($0 << 8) | UInt64($1) }
        guard iv.prefix(4).allSatisfy({ $0 == 0 }), counter == rx else { throw LinkError.protocolError("frame out of order") }
        let ct = Data(body[body.startIndex + 12 ..< body.endIndex - 16])
        let tag = Data(body.suffix(16))
        let box = try AES.GCM.SealedBox(nonce: AES.GCM.Nonce(data: iv), ciphertext: ct, tag: tag)
        let pt = try AES.GCM.open(box, using: key, authenticating: RemoteLink.aad)
        rx += 1
        return try JSONDecoder().decode(JSONValue.self, from: pt)
    }

    private func handle(_ msg: JSONValue) {
        switch msg["type"].string {
        case "authOk":
            connectedFlag = true
            authContinuation?.resume()
            authContinuation = nil
        case "res":
            guard let id = msg["id"].int, let p = pending.removeValue(forKey: id) else { return }
            if msg["ok"].bool == true { p.resume(returning: msg["result"]) }
            else { p.resume(throwing: LinkError.remote(msg["error"]["message"].string ?? "remote error")) }
        case "evt":
            let name = msg["name"].string ?? ""
            let data = msg["data"]
            DispatchQueue.main.async { self.onEvent?(name, data) }
        default:
            break
        }
    }

    private func fail(_ error: Error) {
        if closed { return }
        closed = true
        connectedFlag = false
        if let a = authContinuation { authContinuation = nil; a.resume(throwing: error) }
        for (_, p) in pending { p.resume(throwing: error) }
        pending.removeAll()
        conn?.cancel()
        conn = nil
        DispatchQueue.main.async { self.onClose?() }
    }
}
