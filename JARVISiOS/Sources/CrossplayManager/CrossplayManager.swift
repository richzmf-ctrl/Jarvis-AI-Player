import Foundation

/// Crossplay checks for Java servers running Geyser + Floodgate.
enum CrossplayManager {
    struct Check: Hashable {
        var javaStatus: String
        var bedrockStatus: String
        var ok: Bool
    }

    /// Pings the Java port (Server List Ping) and the Geyser Bedrock port (RakNet) of the same host.
    static func check(_ s: ServerProfile, bedrockPort: UInt16 = 19132) async -> Check {
        var java = "unreachable", bedrock = "unreachable"
        var ok = true
        if let st = try? await ServerListPing.ping(host: s.host, port: UInt16(clamping: s.port)) {
            java = "\(st.versionName) · \(st.onlinePlayers)/\(st.maxPlayers) · \(st.latencyMs) ms"
        } else { ok = false }
        if let b = try? await BedrockPing.ping(host: s.host, port: bedrockPort) {
            bedrock = "\(b.edition) \(b.version) · \(b.online)/\(b.max) · \(b.latencyMs) ms"
        } else { ok = false }
        return Check(javaStatus: java, bedrockStatus: bedrock, ok: ok)
    }
}
