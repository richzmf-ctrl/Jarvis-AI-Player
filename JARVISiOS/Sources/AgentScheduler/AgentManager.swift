import Foundation
import UIKit

struct StressLevelResult: Codable, Hashable, Identifiable {
    var id: Int { requested }
    var requested: Int
    var connected: Int
    var disconnects: Int
    var peakMemoryMB: Double
    var averageMemoryMB: Double
    var averageCPU: Double
    var worstThermal: String
    var averageTickMs: Double
    var batteryDeltaPercent: Int
    var holdSeconds: Int
    var passed: Bool
    var note: String
}

struct StressTestReport: Codable, Identifiable, Hashable {
    var id = UUID()
    var date = Date()
    var device: String
    var systemVersion: String
    var server: String
    var profile: String
    var levels: [StressLevelResult] = []
    var aborted: String?

    var markdown: String {
        var s = "# JARVIS Stress Test – \(date.formatted())\n\nDevice: \(device) (iOS \(systemVersion))  \nServer: \(server)  \nProfile: \(profile)\n\n"
        s += "| Requested | Connected | Disconnects | Peak MB | Avg MB | Avg CPU % | Worst thermal | Avg tick ms | Battery Δ | Result |\n|---|---|---|---|---|---|---|---|---|---|\n"
        for l in levels {
            s += "| \(l.requested) | \(l.connected) | \(l.disconnects) | \(Int(l.peakMemoryMB)) | \(Int(l.averageMemoryMB)) | \(Int(l.averageCPU)) | \(l.worstThermal) | \(String(format: "%.2f", l.averageTickMs)) | \(l.batteryDeltaPercent) | \(l.passed ? "PASS" : "FAIL – \(l.note)") |\n"
        }
        if let aborted { s += "\nAborted: \(aborted)\n" }
        s += "\nResults are measured on this device; no value is estimated.\n"
        return s
    }
}

/// JARVIS AI Scheduler: runs AI players, staggers connections, enforces measured device limits,
/// drives autonomous join/leave schedules, and handles iOS background transitions.
@MainActor
final class AgentManager: ObservableObject {
    static let shared = AgentManager()

    @Published private(set) var snapshots: [UUID: AgentSnapshot] = [:]
    @Published private(set) var activeIDs: [UUID] = []
    @Published var lastMessage: String?
    @Published private(set) var stressRunning = false
    @Published private(set) var stressReport: StressTestReport?
    @Published private(set) var resumableIDs: [UUID] = []
    @Published private(set) var pendingLaunches = 0

    private var agents: [UUID: JarvisAgent] = [:]
    private var nextLaunchAt = Date()
    private var scheduleTimer: Timer?
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid
    private var disconnectCounter = 0

    private init() {
        PerformanceMonitor.shared.activeAgentCount = { [weak self] in
            MainActor.assumeIsolated { self?.agents.count ?? 0 }
        }
        PerformanceMonitor.shared.averageTickMs = { [weak self] in
            MainActor.assumeIsolated {
                guard let self, !self.snapshots.isEmpty else { return 0 }
                let online = self.snapshots.values.filter { $0.connected }
                return online.isEmpty ? 0 : online.map(\.tickMillis).reduce(0, +) / Double(online.count)
            }
        }
    }

    var onlineCount: Int { snapshots.values.filter { $0.connected }.count }
    var recordingCount: Int { snapshots.values.filter { $0.recording && $0.connected }.count }
    func isActive(_ id: UUID) -> Bool { agents[id] != nil }

    // MARK: Start / stop

    @discardableResult
    func start(_ profile: AIPlayerProfile, on server: ServerProfile? = nil, record: Bool? = nil, sessionMinutes: Int? = nil) -> String? {
        let store = AppStore.shared
        guard let server = server ?? store.defaultServer else { return fail("Add an SMP server first (SMP Servers tab).") }
        guard server.edition != .bedrock else {
            return fail("Bedrock protocol (RakNet) is not implemented in V0.1.0. Use a Java or Geyser crossplay server's Java port.")
        }
        guard agents[profile.id] == nil else { return fail("\(profile.firstName) is already active.") }
        let limit = PerformanceMonitor.shared.recommendedMaxAgents
        guard agents.count < limit else {
            return fail("Device limit reached: \(limit) active AI players allowed now (\(PerformanceMonitor.shared.profile.title), thermal \(PerformanceMonitor.shared.thermalLabel)).")
        }
        let agent = JarvisAgent(profile: profile, server: server, ownerName: store.ownerName)
        agent.decisionMultiplier = PerformanceMonitor.shared.profile.decisionMultiplier
        agent.fellowAgentNames = Set(store.players.map(\.username))
        let id = profile.id
        agent.onSnapshot = { [weak self] snap in
            Task { @MainActor in self?.snapshots[id] = snap.mapPixels.isEmpty ? snap.keepingMap(from: self?.snapshots[id]) : snap }
        }
        agent.onSpeech = { text in
            Task { @MainActor in
                if AppStore.shared.speakAloud { VoiceEngine.shared.speak(text, as: profile) }
            }
        }
        agent.onEnded = { [weak self] reason, info in
            Task { @MainActor in self?.agentEnded(id, reason: reason, recording: info) }
        }
        agents[id] = agent
        activeIDs.append(id)
        var snap = AgentSnapshot(profileID: id, name: profile.firstName)
        snap.status = "Queued"
        snapshots[id] = snap

        // Stagger connections: many servers throttle rapid logins from one IP.
        let delay = max(0, nextLaunchAt.timeIntervalSinceNow)
        nextLaunchAt = Date().addingTimeInterval(delay + 4.5)
        pendingLaunches += 1
        let shouldRecord = record ?? store.recordByDefault
        Task { @MainActor [weak self] in
            if delay > 0 { try? await Task.sleep(nanoseconds: UInt64(delay * 1_000_000_000)) }
            guard let self else { return }
            self.pendingLaunches -= 1
            guard self.agents[id] === agent else { return }
            agent.start(record: shouldRecord, plannedSessionMinutes: sessionMinutes)
        }
        return nil
    }

    func stop(_ id: UUID, reason: String = "stopped from the JARVIS app") {
        agents[id]?.stop(reason: reason)
    }

    func stopAll(reason: String = "all AI players disconnected") {
        for a in agents.values { a.stop(reason: reason) }
    }

    func setPaused(_ id: UUID, _ paused: Bool) { agents[id]?.setPaused(paused) }
    func pauseAll(_ paused: Bool) { agents.values.forEach { $0.setPaused(paused) } }

    func say(_ id: UUID, _ text: String) { agents[id]?.sendChatFromUI(text) }

    /// Push-to-talk transcript delivered to the AI player's brain exactly like chat from its owner.
    func voiceCommand(_ id: UUID, from owner: String, text: String) {
        guard let a = agents[id] else { return }
        a.queue.async { a.brain.handleChat(from: owner, message: text) }
    }

    func startRecording(_ id: UUID) { agents[id]?.startRecording() }
    func stopRecording(_ id: UUID) { agents[id]?.stopRecording() }

    func followOwner(_ id: UUID) {
        let owner = AppStore.shared.ownerName
        guard let a = agents[id], !owner.isEmpty else { lastMessage = "Set your Minecraft name in Settings first."; return }
        a.queue.async { if !a.brain.follow(playerNamed: owner) { a.say("I can't see \(owner) nearby yet.") } }
    }

    /// Group adventure: the agent with the highest leadership explores; everyone else follows them.
    func startGroupAdventure() {
        let active = agents.values.filter { snapshots[$0.profile.id]?.connected == true }
        guard let leader = active.max(by: { $0.profile.traits.leadership < $1.profile.traits.leadership }) else {
            lastMessage = "No AI players are online."
            return
        }
        leader.queue.async {
            leader.say("Group adventure! Everyone follow me!")
            leader.brain.explore()
        }
        for a in active where a !== leader {
            let name = leader.username
            a.queue.asyncAfter(deadline: .now() + 1.5) {
                if a.brain.follow(playerNamed: name) { a.say("Coming, \(leader.profile.firstName)!") }
            }
        }
        lastMessage = "\(leader.profile.firstName) is leading a group adventure."
    }

    private func agentEnded(_ id: UUID, reason: String, recording: RecordingInfo?) {
        agents.removeValue(forKey: id)
        activeIDs.removeAll { $0 == id }
        disconnectCounter += 1
        if var s = snapshots[id] { s.connected = false; s.status = "Offline – \(reason)"; snapshots[id] = s }
        if let recording, recording.eventCount > 5 {
            NotificationCenter.default.post(name: .jarvisRecordingFinished, object: recording)
        }
    }

    private func fail(_ message: String) -> String {
        lastMessage = message
        return message
    }

    // MARK: Autonomous scheduling

    func startScheduler() {
        scheduleTimer?.invalidate()
        scheduleTimer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.evaluateSchedules() }
        }
        evaluateSchedules()
    }

    func evaluateSchedules() {
        let store = AppStore.shared
        guard store.defaultServer != nil else { return }
        if PerformanceMonitor.shared.shouldShedLoad, let victim = activeIDs.last {
            stop(victim, reason: "the device needs a break (\(PerformanceMonitor.shared.throttleReason ?? "load"))")
            return
        }
        for p in store.players where !p.aiPaused {
            let active = agents[p.id] != nil
            let within = p.schedule.isWithinHours()
            switch p.schedule.mode {
            case .manual:
                continue
            case .followSchedule:
                if within && !active { start(p, sessionMinutes: nil) }
                if !within && active { stop(p.id, reason: "my scheduled hours are over") }
            case .automatic:
                if within && !active {
                    // Roughly one join decision every ~20 minutes while within hours.
                    if Double.random(in: 0...1) < 0.05 + p.schedule.randomness * 0.05 {
                        let avg = Double(p.schedule.averageSessionMinutes)
                        let minutes = Int(max(5, avg * Double.random(in: (1 - p.schedule.randomness)...(1 + p.schedule.randomness))))
                        start(p, sessionMinutes: minutes)
                    }
                }
                if !within && active { stop(p.id, reason: "it's getting late") }
            }
        }
    }

    // MARK: iOS lifecycle

    /// iOS suspends network sockets shortly after backgrounding. JARVIS disconnects AI players cleanly
    /// (finalising recordings and saving memories) instead of pretending they keep playing.
    func appDidEnterBackground() {
        guard !agents.isEmpty else { return }
        resumableIDs = activeIDs
        backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "JARVIS-finalise") { [weak self] in
            Task { @MainActor in self?.endBackgroundTask() }
        }
        stopAll(reason: "JARVIS app was moved to the background (iOS suspends network play)")
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 3_000_000_000)
            self?.endBackgroundTask()
        }
    }

    func appDidBecomeActive() {
        guard !resumableIDs.isEmpty else { return }
        let ids = resumableIDs
        resumableIDs = []
        guard AppStore.shared.resumeAfterBackground else {
            lastMessage = "\(ids.count) AI players were disconnected while JARVIS was in the background."
            return
        }
        for id in ids { if let p = AppStore.shared.player(id) { start(p) } }
        lastMessage = "Reconnecting \(ids.count) AI players after returning to JARVIS."
    }

    private func endBackgroundTask() {
        if backgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(backgroundTask)
            backgroundTask = .invalid
        }
    }

    // MARK: Stress / acceptance test (measured, never simulated)

    func runStressTest(levels: [Int] = [1, 2, 5, 10, 15, 20], holdSeconds: Int = 45) {
        guard !stressRunning else { return }
        guard let server = AppStore.shared.defaultServer else { lastMessage = "Choose a default server first."; return }
        stressRunning = true
        let monitor = PerformanceMonitor.shared
        var report = StressTestReport(device: UIDevice.current.modelIdentifier, systemVersion: UIDevice.current.systemVersion,
                                      server: "\(server.host):\(server.port)", profile: monitor.profile.title)
        stressReport = report
        Task { @MainActor in
            defer { stressRunning = false }
            for level in levels {
                let profiles = AppStore.shared.players
                if profiles.count < level {
                    report.aborted = "Only \(profiles.count) AI player profiles exist; level \(level) needs \(level)."
                    break
                }
                if monitor.shouldShedLoad {
                    report.aborted = "Stopped before level \(level): \(monitor.throttleReason ?? "device limit")."
                    break
                }
                for p in profiles.prefix(level) where agents[p.id] == nil {
                    if let err = start(p, on: server, record: false) {
                        report.aborted = "Level \(level): \(err)"
                        break
                    }
                }
                if report.aborted != nil { break }
                let disconnectsBefore = disconnectCounter
                let batteryBefore = monitor.batteryLevel
                // Wait for staggered logins (4.5 s each) plus 15 s.
                try? await Task.sleep(nanoseconds: UInt64((Double(level) * 4.5 + 15) * 1_000_000_000))
                var mem: [Double] = [], cpu: [Double] = [], tick: [Double] = []
                var worst = ProcessInfo.ThermalState.nominal
                for _ in 0..<max(1, holdSeconds / 3) {
                    try? await Task.sleep(nanoseconds: 3_000_000_000)
                    monitor.sample()
                    mem.append(monitor.memoryMB); cpu.append(monitor.cpuPercent); tick.append(monitor.averageTickMs())
                    if monitor.thermalState.rawValue > worst.rawValue { worst = monitor.thermalState }
                    if monitor.shouldShedLoad { break }
                }
                let connected = onlineCount
                let disconnects = disconnectCounter - disconnectsBefore
                let passed = connected >= level && disconnects == 0 && worst != .critical
                var note = ""
                if connected < level { note = "only \(connected)/\(level) connected" }
                else if disconnects > 0 { note = "\(disconnects) disconnects" }
                else if worst == .critical { note = "critical thermal state" }
                let avg = { (a: [Double]) -> Double in a.isEmpty ? 0 : a.reduce(0, +) / Double(a.count) }
                report.levels.append(StressLevelResult(
                    requested: level, connected: connected, disconnects: disconnects,
                    peakMemoryMB: mem.max() ?? 0, averageMemoryMB: avg(mem), averageCPU: avg(cpu),
                    worstThermal: ["Nominal", "Fair", "Serious", "Critical"][min(3, worst.rawValue)],
                    averageTickMs: avg(tick),
                    batteryDeltaPercent: batteryBefore < 0 ? 0 : Int((monitor.batteryLevel - batteryBefore) * 100),
                    holdSeconds: holdSeconds, passed: passed, note: note))
                stressReport = report
                if !passed { break }
            }
            stopAll(reason: "stress test finished")
            stressReport = report
            let dir = AppPaths.dir("TestResults")
            let stamp = Int(Date().timeIntervalSince1970)
            try? report.markdown.write(to: dir.appendingPathComponent("stress-\(stamp).md"), atomically: true, encoding: .utf8)
            if let data = try? JSONEncoder.jarvis.encode(report) { try? data.write(to: dir.appendingPathComponent("stress-\(stamp).json")) }
            lastMessage = "Stress test complete – report saved to Files › JARVIS › TestResults."
        }
    }
}

extension AgentSnapshot {
    func keepingMap(from old: AgentSnapshot?) -> AgentSnapshot {
        var s = self
        if let old, !old.mapPixels.isEmpty { s.mapPixels = old.mapPixels }
        return s
    }
}

extension UIDevice {
    var modelIdentifier: String {
        var info = utsname()
        uname(&info)
        return withUnsafeBytes(of: &info.machine) { raw in
            String(decoding: raw.prefix { $0 != 0 }, as: UTF8.self)
        }
    }
}
