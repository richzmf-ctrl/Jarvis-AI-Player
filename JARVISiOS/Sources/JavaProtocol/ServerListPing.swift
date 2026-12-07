import Foundation

struct ServerStatus: Codable, Equatable {
    var versionName: String
    var protocolVersion: Int
    var onlinePlayers: Int
    var maxPlayers: Int
    var motd: String
    var latencyMs: Int
    var samplePlayers: [String]
    var checkedAt: Date

    var protocolMatchesJPE: Bool { protocolVersion == Int(MCVersion.protocolNumber) }
}

/// Real Minecraft Java "Server List Ping" (status protocol). Works with every Java server version.
enum ServerListPing {
    static func ping(host: String, port: UInt16, timeout: TimeInterval = 7) async throws -> ServerStatus {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<ServerStatus, Error>) in
            let queue = DispatchQueue(label: "jarvis.ping.\(host)")
            let conn = MCConnection(host: host, port: port, queue: queue)
            var finished = false
            var status: ServerStatus?
            var pingSentAt = Date()

            func finish(_ result: Result<ServerStatus, Error>) {
                guard !finished else { return }
                finished = true
                conn.close()
                cont.resume(with: result)
            }

            conn.onReady = {
                conn.sendHandshake(host: host, port: port, nextState: 1)
                conn.send(StatusOut.request)
            }
            conn.onPacket = { id, reader in
                var r = reader
                do {
                    if id == StatusIn.response {
                        let json = try r.readString()
                        status = parse(json)
                        pingSentAt = Date()
                        conn.send(StatusOut.ping) { w in w.writeI64(Int64(Date().timeIntervalSince1970 * 1000)) }
                    } else if id == StatusIn.pong, var s = status {
                        s.latencyMs = Int(Date().timeIntervalSince(pingSentAt) * 1000)
                        finish(.success(s))
                    }
                } catch {
                    finish(.failure(error))
                }
            }
            conn.onClose = { reason in
                if let s = status { finish(.success(s)) } else { finish(.failure(ProtocolError.closed(reason))) }
            }
            queue.asyncAfter(deadline: .now() + timeout) {
                if let s = status { finish(.success(s)) } else { finish(.failure(ProtocolError.timeout)) }
            }
            queue.async { conn.start() }
        }
    }

    static func parse(_ json: String) -> ServerStatus {
        var s = ServerStatus(versionName: "?", protocolVersion: -1, onlinePlayers: 0, maxPlayers: 0,
                             motd: "", latencyMs: -1, samplePlayers: [], checkedAt: Date())
        guard let data = json.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return s }
        if let v = obj["version"] as? [String: Any] {
            s.versionName = (v["name"] as? String) ?? "?"
            s.protocolVersion = (v["protocol"] as? Int) ?? -1
        }
        if let p = obj["players"] as? [String: Any] {
            s.onlinePlayers = (p["online"] as? Int) ?? 0
            s.maxPlayers = (p["max"] as? Int) ?? 0
            if let sample = p["sample"] as? [[String: Any]] {
                s.samplePlayers = sample.compactMap { $0["name"] as? String }
            }
        }
        if let d = obj["description"] { s.motd = JSONText.flatten(d) }
        return s
    }
}
