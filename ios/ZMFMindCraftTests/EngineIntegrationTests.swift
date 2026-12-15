import XCTest
@testable import ZMFMindCraft

/// Starts the real embedded nodejs-mobile runtime with the bundled MindCraft Mobile engine inside the
/// test host and talks to it over the authenticated loopback bridge. The app skips its own engine
/// start under XCTest so this test owns the single node_start() call allowed per process.
final class EngineIntegrationTests: XCTestCase {
    static let bridge = EngineBridge()
    static var started = false

    override class func setUp() {
        super.setUp()
    }

    private func startEngineOnce() async throws {
        if !Self.started {
            Self.started = true
            Self.bridge.handle("keychain.get") { _ in ["value": .null] }
            let port = try await Self.bridge.start()
            try NodeRuntime.shared.start(bridgePort: port, token: Self.bridge.token)
        }
        let ok = await Self.bridge.waitUntilConnected(timeout: 120)
        XCTAssertTrue(ok, "engine did not connect to the host bridge")
    }

    func testEngineBundleIsEmbedded() throws {
        let project = try XCTUnwrap(NodeRuntime.projectURL)
        XCTAssertTrue(FileManager.default.fileExists(atPath: project.appendingPathComponent("main.js").path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: project.appendingPathComponent("node_modules/mineflayer/package.json").path))
    }

    func testEmbeddedEngineStartsJitlessAndAnswers() async throws {
        try await startEngineOnce()
        let ping = try await Self.bridge.call("engine.ping")
        XCTAssertEqual(ping["ok"].bool, true)
        XCTAssertEqual(ping["version"].string, "0.2.0")
        XCTAssertTrue(ping["node"].string?.hasPrefix("v18") ?? false, "unexpected node \(ping["node"].text)")
        XCTAssertEqual(ping["jitless"].bool, true)
    }

    func testCapabilitiesExposeOnlyValidatedSkills() async throws {
        try await startEngineOnce()
        let caps = try await Self.bridge.call("engine.capabilities")
        let names = caps["actions"].array.compactMap { $0["name"].string }
        XCTAssertGreaterThan(names.count, 30)
        XCTAssertFalse(names.contains("newAction"))
        // `disabled` maps each blocked MindCraft command to the reason it is blocked.
        XCTAssertNotNil(caps["disabled"]["newAction"].string)
        XCTAssertEqual(caps["primaryTarget"]["protocol"].int, 778)
    }

    func testSettingsRoundTripAndServerPermissionGate() async throws {
        try await startEngineOnce()
        let s = try await Self.bridge.call("settings.get")
        XCTAssertEqual(s["maxClients"].int, 5)
        let srv = try await Self.bridge.call("servers.save", ["name": "Test", "address": "127.0.0.1", "port": 25599])
        XCTAssertEqual(srv["permission"]["ownerApproved"].bool, false)
        let probe = try await Self.bridge.call("servers.probe", ["id": srv["id"]], timeout: 30)
        XCTAssertEqual(probe["online"].bool, false)
        _ = try await Self.bridge.call("servers.remove", ["id": srv["id"]])
    }
}
