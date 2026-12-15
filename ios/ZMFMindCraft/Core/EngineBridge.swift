import Foundation
import Network

/// Host side of the engine bridge: newline-delimited JSON over a loopback TCP socket.
///
/// The listener binds 127.0.0.1 on a random port and only accepts local connections. The engine
/// must present the random per-launch token in its first frame before anything else is processed,
/// so no other process on the device can drive the AI players.
final class EngineBridge: @unchecked Sendable {
    typealias Handler = @Sendable (JSONValue) async throws -> JSONValue

    struct RemoteError: LocalizedError {
        let message: String
        let code: String?
        var errorDescription: String? { message }
    }

    enum BridgeError: LocalizedError {
        case notConnected, timeout(String), encoding
        var errorDescription: String? {
            switch self {
            case .notConnected: return "The AI engine is not running yet."
            case .timeout(let m): return "The AI engine did not answer \(m) in time."
            case .encoding: return "Could not encode the request."
            }
        }
    }

    let token: String = {
        var bytes = [UInt8](repeating: 0, count: 24)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        return bytes.map { String(format: "%02x", $0) }.joined()
    }()

    private let queue = DispatchQueue(label: "zmf.bridge")
    private var listener: NWListener?
    private var connection: NWConnection?
    /// Connections that have not authenticated yet. Held strongly so Network.framework does not
    /// tear them down (and reset the peer) before the hello frame arrives.
    private var handshaking: [ObjectIdentifier: NWConnection] = [:]
    private var authenticated = false
    private var buffer = Data()
    private var nextId = 1
    private var pending: [Int: CheckedContinuation<JSONValue, Error>] = [:]
    private var handlers: [String: Handler] = [:]

    /// Called on the main queue for every engine event.
    var onEvent: ((String, JSONValue) -> Void)?
    /// Called on the main queue when the engine connects (true) or drops (false).
    var onConnectionChange: ((Bool) -> Void)?

    private(set) var port: UInt16 = 0
    var isConnected: Bool { queue.sync { authenticated } }

    func handle(_ method: String, _ handler: @escaping Handler) {
        queue.sync { handlers[method] = handler }
    }

    /// Starts listening and returns the port once the listener is ready.
    func start() async throws -> UInt16 {
        // Bound to 127.0.0.1 only, so other devices cannot reach it; the per-launch token keeps other
        // local processes out.
        let params = NWParameters.tcp
        params.requiredLocalEndpoint = NWEndpoint.hostPort(host: "127.0.0.1", port: .any)
        let l = try NWListener(using: params)
        listener = l
        return try await withCheckedThrowingContinuation { cont in
            var resumed = false
            l.stateUpdateHandler = { [weak self, weak l] state in
                switch state {
                case .ready:
                    guard !resumed, let p = l?.port?.rawValue else { return }
                    resumed = true
                    self?.port = p
                    cont.resume(returning: p)
                case .failed(let e):
                    if !resumed { resumed = true; cont.resume(throwing: e) }
                default: break
                }
            }
            l.newConnectionHandler = { [weak self] c in self?.accept(c) }
            l.start(queue: queue)
        }
    }

    static func trace(_ msg: String) { print("[bridge] \(msg)") }

    private func accept(_ c: NWConnection) {
        EngineBridge.trace("incoming connection from \(c.endpoint)")
        handshaking[ObjectIdentifier(c)] = c
        // A new engine connection replaces the old one only after it authenticates.
        c.stateUpdateHandler = { [weak self, weak c] state in
            guard let self, let c else { return }
            EngineBridge.trace("connection state \(state)")
            switch state {
            case .failed, .cancelled:
                self.queue.async {
                    self.handshaking.removeValue(forKey: ObjectIdentifier(c))
                    if self.connection === c { self.dropConnection(reason: "closed") }
                }
            default: break
            }
        }
        c.start(queue: queue)
        receive(on: c, buffer: Data(), authenticated: false)
    }

    private func receive(on c: NWConnection, buffer initial: Data, authenticated auth: Bool) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            var buf = initial
            var authed = auth
            if let data { buf.append(data) }
            while let nl = buf.firstIndex(of: 0x0A) {
                let line = buf.subdata(in: buf.startIndex..<nl)
                buf.removeSubrange(buf.startIndex...nl)
                guard !line.isEmpty else { continue }
                guard let msg = try? JSONDecoder().decode(JSONValue.self, from: line) else {
                    EngineBridge.trace("undecodable frame of \(line.count) bytes")
                    continue
                }
                if !authed {
                    guard msg["type"].string == "hello", msg["token"].string == self.token else {
                        EngineBridge.trace("rejected first frame (type \(msg["type"].text), token match \(msg["token"].string == self.token))")
                        c.cancel(); return
                    }
                    EngineBridge.trace("engine authenticated")
                    authed = true
                    self.adopt(c)
                    continue
                }
                if self.connection === c { self.dispatch(msg) }
            }
            if isComplete || error != nil {
                EngineBridge.trace("receive ended (complete \(isComplete), error \(String(describing: error)))")
                c.cancel(); return
            }
            self.receive(on: c, buffer: buf, authenticated: authed)
        }
    }

    private func adopt(_ c: NWConnection) {
        handshaking.removeValue(forKey: ObjectIdentifier(c))
        if let old = connection, old !== c { old.cancel(); failPending("engine reconnected") }
        connection = c
        authenticated = true
        DispatchQueue.main.async { self.onConnectionChange?(true) }
    }

    private func dropConnection(reason: String) {
        connection = nil
        authenticated = false
        failPending("engine disconnected: \(reason)")
        DispatchQueue.main.async { self.onConnectionChange?(false) }
    }

    private func failPending(_ why: String) {
        let p = pending
        pending.removeAll()
        p.values.forEach { $0.resume(throwing: RemoteError(message: why, code: "EBRIDGE")) }
    }

    private func dispatch(_ msg: JSONValue) {
        switch msg["type"].string {
        case "res":
            guard let id = msg["id"].int, let cont = pending.removeValue(forKey: id) else { return }
            if msg["ok"].bool == true {
                cont.resume(returning: msg["result"])
            } else {
                cont.resume(throwing: RemoteError(message: msg["error"]["message"].string ?? "engine error",
                                                  code: msg["error"]["code"].string))
            }
        case "evt":
            let name = msg["name"].string ?? ""
            let data = msg["data"]
            DispatchQueue.main.async { self.onEvent?(name, data) }
        case "req":
            let id = msg["id"]
            let method = msg["method"].string ?? ""
            let params = msg["params"]
            guard let h = handlers[method] else {
                send(["type": "res", "id": id, "ok": false, "error": ["message": .string("unknown host method \(method)"), "code": "ENOMETHOD"]])
                return
            }
            Task {
                do {
                    let result = try await h(params)
                    self.queue.async { self.send(["type": "res", "id": id, "ok": true, "result": result]) }
                } catch {
                    let message = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
                    self.queue.async { self.send(["type": "res", "id": id, "ok": false, "error": ["message": .string(message)]]) }
                }
            }
        default: break
        }
    }

    private func send(_ msg: JSONValue) {
        guard let c = connection, var data = try? JSONEncoder().encode(msg) else { return }
        data.append(0x0A)
        c.send(content: data, completion: .contentProcessed { _ in })
    }

    /// Waits until the engine has connected and authenticated (or the timeout passes).
    func waitUntilConnected(timeout: TimeInterval) async -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while !isConnected {
            if Date() >= deadline || Task.isCancelled { return false }
            try? await Task.sleep(nanoseconds: 100_000_000)
        }
        return true
    }

    /// Calls an engine RPC method.
    func call(_ method: String, _ params: JSONValue = [:], timeout: TimeInterval = 60) async throws -> JSONValue {
        guard await waitUntilConnected(timeout: 20) else { throw BridgeError.notConnected }
        let id: Int = queue.sync { defer { nextId += 1 }; return nextId }
        return try await withCheckedThrowingContinuation { cont in
            queue.async {
                guard self.connection != nil else { cont.resume(throwing: BridgeError.notConnected); return }
                self.pending[id] = cont
                self.send(["type": "req", "id": .number(Double(id)), "method": .string(method), "params": params])
                if timeout > 0 {
                    self.queue.asyncAfter(deadline: .now() + timeout) {
                        if let c = self.pending.removeValue(forKey: id) { c.resume(throwing: BridgeError.timeout(method)) }
                    }
                }
            }
        }
    }

    func stop() {
        queue.sync {
            connection?.cancel()
            listener?.cancel()
            listener = nil
        }
    }
}
