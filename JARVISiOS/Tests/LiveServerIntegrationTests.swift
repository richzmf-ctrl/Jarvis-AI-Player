import XCTest
@testable import JARVIS

/// Runs only when a real Minecraft Java 1.21.4 server is available (CI starts one).
/// Pass MC_HOST / MC_PORT via TEST_RUNNER_MC_HOST / TEST_RUNNER_MC_PORT.
final class LiveServerIntegrationTests: XCTestCase {
    var host: String = ""
    var port: UInt16 = 25565

    override func setUpWithError() throws {
        guard let h = ProcessInfo.processInfo.environment["MC_HOST"], !h.isEmpty else {
            throw XCTSkip("No live Minecraft server configured (set MC_HOST).")
        }
        host = h
        port = UInt16(ProcessInfo.processInfo.environment["MC_PORT"] ?? "25565") ?? 25565
    }

    func testServerListPing() async throws {
        let s = try await ServerListPing.ping(host: host, port: port)
        print("JARVIS-TEST ping: \(s.versionName) protocol \(s.protocolVersion) players \(s.onlinePlayers)/\(s.maxPlayers) latency \(s.latencyMs)ms")
        XCTAssertEqual(s.protocolVersion, Int(MCVersion.protocolNumber))
    }

    final class Box: @unchecked Sendable {
        let lock = NSLock()
        var snap: AgentSnapshot?
        var ended: String?
        var recording: RecordingInfo?
    }

    final class RenderBox: @unchecked Sendable {
        private let lock = NSLock()
        private(set) var episode: Episode?
        private(set) var error: Error?
        func set(_ e: Episode?, _ err: Error?) { lock.lock(); episode = e; error = err; lock.unlock() }
    }

    private func wait(_ timeout: TimeInterval, _ what: String, _ cond: () -> Bool) {
        let deadline = Date().addingTimeInterval(timeout)
        while !cond() && Date() < deadline { RunLoop.current.run(until: Date().addingTimeInterval(0.2)) }
        XCTAssertTrue(cond(), "Timed out waiting for: \(what)")
    }

    /// Full JPE V1 session: login, configuration, play, chunks, spawn, chat, autonomous movement, recording, clean leave.
    func testAutonomousAgentSession() throws {
        var profile = PlayerRandomizer.make(existing: [])
        profile.username = "JarvisTest"
        profile.firstName = "Jarvis"
        profile.preset = .explorer
        let server = ServerProfile(name: "CI Server", host: host, port: Int(port))
        let agent = JarvisAgent(profile: profile, server: server, ownerName: "")
        let box = Box()
        agent.onSnapshot = { s in box.lock.lock(); box.snap = s; box.lock.unlock() }
        agent.onEnded = { r, info in box.lock.lock(); box.ended = r; box.recording = info; box.lock.unlock() }
        func snap() -> AgentSnapshot? { box.lock.lock(); defer { box.lock.unlock() }; return box.snap }
        func ended() -> String? { box.lock.lock(); defer { box.lock.unlock() }; return box.ended }

        agent.start(record: true)
        wait(60, "agent online with chunks") { (snap()?.connected ?? false) && (snap()?.loadedChunks ?? 0) > 0 && snap()?.status == "Online" || ended() != nil }
        XCTAssertNil(ended(), "Agent disconnected: \(ended() ?? "")")
        guard let first = snap() else { return XCTFail("no snapshot") }
        print("JARVIS-TEST spawned at \(first.position) chunks \(first.loadedChunks) dim \(first.dimension)")
        XCTAssertGreaterThan(first.loadedChunks, 4)

        agent.sendChatFromUI("JARVIS integration test says hello")
        // Let the Craft Brain act autonomously (explorer → wanders using A*).
        wait(40, "autonomous movement") { (snap()?.position.horizontalDistance(to: first.position) ?? 0) > 3 || ended() != nil }
        XCTAssertNil(ended(), "Agent disconnected while moving: \(ended() ?? "")")
        let moved = snap()?.position.horizontalDistance(to: first.position) ?? 0
        print("JARVIS-TEST moved \(moved) blocks; activity \(snap()?.activity ?? "?"); decisions \(snap()?.decisions ?? 0); tick \(snap()?.tickMillis ?? 0) ms")
        XCTAssertGreaterThan(moved, 3)

        // Stay connected a while longer to prove keep-alives and movement don't get us kicked.
        let hold = Date().addingTimeInterval(25)
        while ended() == nil && Date() < hold { RunLoop.current.run(until: Date().addingTimeInterval(0.2)) }
        XCTAssertNil(ended(), "Kicked during session: \(ended() ?? "")")
        print("JARVIS-TEST log tail:\n" + (snap()?.log.suffix(15).joined(separator: "\n") ?? ""))

        agent.stop(reason: "integration test finished")
        wait(10, "clean leave") { ended() != nil }
        let info = { box.lock.lock(); defer { box.lock.unlock() }; return box.recording }()
        XCTAssertNotNil(info)
        if let info {
            XCTAssertGreaterThan(info.eventCount, 20)
            // Produce a real episode from the recording (analysis → edit → H.264 render → thumbnail → captions).
            let exp = expectation(description: "render")
            let result = RenderBox()
            let p = profile
            Task.detached {
                do {
                    let e = try await CreatorStudio.produce(job: EditJob(recordingIDs: [info.id], title: "CI", preset: .short, resolution: .p720),
                                                            infos: [info], profiles: [p], number: 1, disclosure: "AI test") { _ in }
                    result.set(e, nil)
                } catch { result.set(nil, error) }
                exp.fulfill()
            }
            wait(for: [exp], timeout: 300)
            XCTAssertNil(result.error, result.error?.localizedDescription ?? "")
            if let e = result.episode {
                print("JARVIS-TEST episode '\(e.title)' \(e.duration)s alternates: \(e.alternateTitles)")
                let attrs = try FileManager.default.attributesOfItem(atPath: e.videoURL.path)
                XCTAssertGreaterThan((attrs[.size] as? NSNumber)?.intValue ?? 0, 10_000)
                XCTAssertTrue(FileManager.default.fileExists(atPath: e.thumbnailURL.path))
                // Copy artefacts where CI can collect them.
                if let out = ProcessInfo.processInfo.environment["JARVIS_ARTIFACT_DIR"] {
                    let dir = URL(fileURLWithPath: out)
                    try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                    for u in [e.videoURL, e.thumbnailURL, e.captionsURL, info.eventsURL] {
                        try? FileManager.default.copyItem(at: u, to: dir.appendingPathComponent(u.lastPathComponent))
                    }
                    try? e.description.write(to: dir.appendingPathComponent("episode-description.txt"), atomically: true, encoding: .utf8)
                }
            }
        }
    }
}
