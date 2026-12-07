import Foundation
import Network

struct BedrockStatus: Codable, Hashable {
    var edition: String
    var motd: String
    var protocolVersion: Int
    var version: String
    var online: Int
    var max: Int
    var latencyMs: Int
}

/// RakNet "Unconnected Ping" (0x01) → "Unconnected Pong" (0x1C) for Minecraft Bedrock servers and Geyser.
/// V0.1.0 implements Bedrock server status only; Bedrock gameplay (RakNet sessions, encryption,
/// Bedrock packet set) is not implemented.
enum BedrockPing {
    static let magic: [UInt8] = [0x00, 0xFF, 0xFF, 0x00, 0xFE, 0xFE, 0xFE, 0xFE, 0xFD, 0xFD, 0xFD, 0xFD, 0x12, 0x34, 0x56, 0x78]

    static func ping(host: String, port: UInt16 = 19132, timeout: TimeInterval = 5) async throws -> BedrockStatus {
        try await withCheckedThrowingContinuation { (cont: CheckedContinuation<BedrockStatus, Error>) in
            let queue = DispatchQueue(label: "jarvis.bedrock.ping")
            let conn = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(rawValue: port) ?? 19132, using: .udp)
            var done = false
            let started = Date()
            func finish(_ r: Result<BedrockStatus, Error>) {
                guard !done else { return }
                done = true
                conn.cancel()
                cont.resume(with: r)
            }
            conn.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    var w = PacketWriter()
                    w.writeByte(0x01)
                    w.writeI64(Int64(Date().timeIntervalSince1970 * 1000))
                    w.writeBytes(magic)
                    w.writeI64(Int64.random(in: 1...Int64.max))
                    conn.send(content: Data(w.bytes), completion: .contentProcessed { _ in })
                    conn.receiveMessage { data, _, _, error in
                        if let error { finish(.failure(error)); return }
                        guard let data else { finish(.failure(ProtocolError.endOfBuffer)); return }
                        var r = PacketReader(Array(data))
                        do {
                            guard try r.readByte() == 0x1C else { throw ProtocolError.unsupported("Unexpected RakNet reply") }
                            _ = try r.readI64(); _ = try r.readI64(); try r.skip(16)
                            let len = Int(try r.readU16())
                            let s = String(decoding: try r.readBytes(len), as: UTF8.self)
                            let f = s.split(separator: ";", omittingEmptySubsequences: false).map(String.init)
                            func at(_ i: Int) -> String { i < f.count ? f[i] : "" }
                            finish(.success(BedrockStatus(edition: at(0), motd: at(1), protocolVersion: Int(at(2)) ?? -1, version: at(3),
                                                          online: Int(at(4)) ?? 0, max: Int(at(5)) ?? 0,
                                                          latencyMs: Int(Date().timeIntervalSince(started) * 1000))))
                        } catch { finish(.failure(error)) }
                    }
                case .failed(let e): finish(.failure(e))
                default: break
                }
            }
            conn.start(queue: queue)
            queue.asyncAfter(deadline: .now() + timeout) { finish(.failure(ProtocolError.timeout)) }
        }
    }
}
