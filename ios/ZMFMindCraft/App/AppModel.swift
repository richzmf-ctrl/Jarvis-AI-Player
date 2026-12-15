import Foundation
import SwiftUI
import UIKit
import Combine

/// Application state shared by every screen. Owns the engine bridge, the embedded Node runtime,
/// the on-device model and the Keychain, and fans engine events out to the views.
@MainActor
final class AppModel: ObservableObject {
    enum EngineState: Equatable {
        case starting, running, stopped(String), failed(String)
        var label: String {
            switch self {
            case .starting: return "Starting engine…"
            case .running: return "Engine running"
            case .stopped(let m): return "Engine stopped: \(m)"
            case .failed(let m): return "Engine failed: \(m)"
            }
        }
    }

    enum BackgroundPolicy: String, CaseIterable, Identifiable {
        case disconnect, keep
        var id: String { rawValue }
        var title: String {
            switch self {
            case .disconnect: return "Disconnect AI players cleanly"
            case .keep: return "Stay connected while iOS allows"
            }
        }
        var detail: String {
            switch self {
            case .disconnect: return "When ZMF MindCraft leaves the screen, players save and log out with a normal disconnect. They return when you come back."
            case .keep: return "iOS suspends apps shortly after they leave the screen. Players then stop responding and the server times them out. ZMF does not use background audio, location or other tricks to stay awake."
            }
        }
    }

    let bridge = EngineBridge()
    let keychain = KeychainStore()
    let llama = LlamaEngine()
    lazy var models = ModelManager(llama: llama)
    let map = MapStore()
    let recorder = RecordingStudio()
    let pov = POVRenderer()

    @Published var engineState: EngineState = .starting
    @Published var engineInfo: JSONValue = .null
    @Published var dashboard: JSONValue = .null
    @Published var settings: JSONValue = .null
    @Published var servers: [JSONValue] = []
    @Published var players: [JSONValue] = []
    @Published var accounts: [JSONValue] = []
    @Published var seasons: [JSONValue] = []
    @Published var agentStatus: [String: JSONValue] = [:]
    @Published var clientStates: [String: JSONValue] = [:]
    @Published var standings: [JSONValue] = []
    @Published var journal: [JSONValue] = []
    @Published var launchSteps: [JSONValue] = []
    @Published var logs: [JSONValue] = []
    @Published var deviceCode: JSONValue?
    @Published var errorMessage: String?
    @Published var thermal: ProcessInfo.ThermalState = ProcessInfo.processInfo.thermalState
    @Published var emergencyStopped = false
    @Published var capabilities: JSONValue = .null
    /// One Block Earth: phase/age as last reported by the server's datapack.
    @Published var oneBlockState: JSONValue = .null
    @Published var economyAnomalies: [JSONValue] = []
    /// V0.3.0 Universal Chronos state (pushed by the engine on every change).
    @Published var speedState: JSONValue = .null
    /// Latest Work Mode "Return Home" report.
    @Published var workReport: JSONValue = .null
    /// Home runtime (Windows, Mode B): when connected, every engine call goes over SecureLink.
    @Published var remoteState: String = "Not connected"
    @Published var remoteConnected = false
    var remote: RemoteLink?
    private var triedRemoteAutoConnect = false
    var remoteHost: String { UserDefaults.standard.string(forKey: "zmf.remote.host") ?? "" }
    var remotePort: Int { UserDefaults.standard.object(forKey: "zmf.remote.port") as? Int ?? 47615 }
    @Published var backgroundPolicy: BackgroundPolicy =
        BackgroundPolicy(rawValue: UserDefaults.standard.string(forKey: "zmf.backgroundPolicy") ?? "") ?? .disconnect {
        didSet { UserDefaults.standard.set(backgroundPolicy.rawValue, forKey: "zmf.backgroundPolicy") }
    }
    @Published var autoReconnectOnResume: Bool = UserDefaults.standard.object(forKey: "zmf.autoReconnectOnResume") as? Bool ?? true {
        didSet { UserDefaults.standard.set(autoReconnectOnResume, forKey: "zmf.autoReconnectOnResume") }
    }

    /// Live POV listeners (the renderer); kept out of @Published to avoid re-rendering SwiftUI at 10 Hz.
    var povFrameHandler: ((JSONValue) -> Void)?
    var povBlockHandler: ((JSONValue) -> Void)?

    private var pollTimer: Timer?
    private var observers: [NSObjectProtocol] = []
    private var playersOnlineBeforeBackground: [String] = []
    private var backgroundTask: UIBackgroundTaskIdentifier = .invalid

    // MARK: Startup

    static var runningUnitTests: Bool { ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil }

    func start() async {
        guard engineState == .starting, NodeRuntime.shared.started == false else { return }
        // Under XCTest the integration tests own the single node_start() call allowed per process.
        if AppModel.runningUnitTests { engineState = .stopped("unit tests own the engine"); return }
        installHostHandlers()
        bridge.onEvent = { [weak self] name, data in self?.handleEvent(name, data) }
        bridge.onConnectionChange = { [weak self] connected in
            guard let self else { return }
            if connected { self.engineState = .running; Task { await self.afterConnect() } }
            else if case .running = self.engineState { self.engineState = .starting }
        }
        observeSystem()
        do {
            let port = try await bridge.start()
            try NodeRuntime.shared.start(bridgePort: port, token: bridge.token)
        } catch {
            engineState = .failed(error.localizedDescription)
            return
        }
        models.onLoaded = { [weak self] info in
            Task { await self?.reportModel(info) }
        }
        await models.restoreActive()
        if await bridge.waitUntilConnected(timeout: 45) == false {
            engineState = .failed("The engine did not connect within 45 s. See Diagnostics for details.")
        }
    }

    private func afterConnect() async {
        engineInfo = (try? await bridge.call("engine.ping")) ?? .null
        capabilities = (try? await bridge.call("engine.capabilities")) ?? .null
        await reportModel(models.loaded)
        await refreshAll()
        if remote == nil, !triedRemoteAutoConnect { triedRemoteAutoConnect = true; await reconnectSavedRemote() }
        pollTimer?.invalidate()
        pollTimer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in
            Task { @MainActor in await self?.refreshDashboard() }
        }
    }

    private func reportModel(_ info: LlamaEngine.Info?) async {
        let backend = LlamaEngine.runningOnSimulator ? "llama.cpp (CPU, simulator)" : "llama.cpp (Metal)"
        _ = try? await bridge.call("model.status", [
            "ready": .bool(info != nil),
            "name": JSONValue(info?.name),
            "contextSize": info.map { JSONValue($0.contextSize) } ?? .null,
            "backend": .string(backend)
        ])
    }

    /// Methods the engine calls on the host.
    private func installHostHandlers() {
        let keychain = self.keychain
        let llama = self.llama
        bridge.handle("keychain.get") { p in
            let key = p["key"].string ?? ""
            guard KeychainStore.isAllowedKey(key) else { throw KeychainStore.KeychainError.status(errSecParam) }
            return ["value": JSONValue(try keychain.get(key))]
        }
        bridge.handle("keychain.set") { p in
            let key = p["key"].string ?? ""
            guard KeychainStore.isAllowedKey(key), let value = p["value"].string else { throw KeychainStore.KeychainError.status(errSecParam) }
            try keychain.set(key, value)
            return true
        }
        bridge.handle("keychain.delete") { p in
            let key = p["key"].string ?? ""
            guard KeychainStore.isAllowedKey(key) else { throw KeychainStore.KeychainError.status(errSecParam) }
            try keychain.delete(key)
            return true
        }
        bridge.handle("llm.complete") { p in
            let messages = p["messages"].array.map { (role: $0["role"].string ?? "user", content: $0["content"].string ?? "") }
            let r = try await llama.complete(messages: messages, grammar: p["grammar"].string,
                                             maxTokens: p["maxTokens"].int ?? 160,
                                             temperature: p["temperature"].double ?? 0.7)
            return ["text": .string(r.text), "tokens": JSONValue(r.tokens), "promptTokens": JSONValue(r.promptTokens),
                    "ms": JSONValue(r.promptMs + r.generateMs), "stopped": JSONValue(Int(r.status))]
        }
        bridge.handle("host.info") { _ in
            let pi = ProcessInfo.processInfo
            return ["os": .string(pi.operatingSystemVersionString), "memoryGB": JSONValue(Double(pi.physicalMemory) / 1_073_741_824),
                    "cores": JSONValue(pi.activeProcessorCount), "simulator": .bool(LlamaEngine.runningOnSimulator)]
        }
    }

    // MARK: Events

    private func handleEvent(_ name: String, _ data: JSONValue) {
        switch name {
        case "pov.frame": povFrameHandler?(data)
        case "pov.blockUpdate": povBlockHandler?(data)
        case "map.tiles": map.ingest(tiles: data.array)
        case "map.positions": map.positions = data.array
        case "map.palette": map.addPalette(data)
        case "map.marker": map.markers.append(data)
        case "clients.snapshot":
            for s in data.array { if let id = s["playerId"].string { clientStates[id] = s } }
        case "client.state":
            if let id = data["playerId"].string { clientStates[id] = (clientStates[id] ?? [:]).merging(data.object) }
        case "client.kicked":
            appendLog(level: "warn", "\(playerName(data["playerId"].string)) was disconnected: \(data["reason"].text) [\(data["kind"].text)]")
        case "clients.emergencyStop": emergencyStopped = true
        case "oneblock.state": oneBlockState = data
        case "economy.anomaly":
            economyAnomalies.append(contentsOf: data.array)
            if economyAnomalies.count > 100 { economyAnomalies.removeFirst(economyAnomalies.count - 100) }
        case "account.deviceCode": deviceCode = data
        case "account.signInStarted": break
        case "journal.event":
            journal.insert(data, at: 0)
            if journal.count > 400 { journal.removeLast(journal.count - 400) }
            recorder.noteEvent(data)
        case "season.launchStep", "season.loginProgress":
            launchSteps.append(data)
        case "log":
            logs.append(data)
            if logs.count > 800 { logs.removeFirst(logs.count - 800) }
        case "engine.ready":
            engineInfo = engineInfo.merging(data.object)
        case "speed.state": speedState = data
        case "work.report": workReport = data
        case "engine.restored":
            appendLog(level: "info", "Backup restored: \(data["name"].text). The engine reloaded the restored civilization.")
            Task { await refreshAll() }
        default:
            if name.hasPrefix("agent."), let id = data["playerId"].string {
                var s = agentStatus[id] ?? [:]
                switch name {
                case "agent.status": s = data
                case "agent.decision": s = s.merging(["lastDecision": data])
                case "agent.action": s = s.merging(["action": data])
                case "agent.actionResult": s = s.merging(["lastResult": data])
                case "agent.reflex": s = s.merging(["lastReflex": data])
                default: break
                }
                agentStatus[id] = s
            }
        }
    }

    private func appendLog(level: String, _ msg: String) {
        logs.append(["level": .string(level), "scope": "app", "msg": .string(msg), "t": JSONValue(Date().timeIntervalSince1970 * 1000)])
    }

    func playerName(_ id: String?) -> String {
        guard let id else { return "?" }
        return players.first { $0["id"].string == id }?["characterName"].string ?? id
    }

    // MARK: RPC helpers

    /// Calls the engine; errors are shown to the user and nil is returned.
    @discardableResult
    func call(_ method: String, _ params: JSONValue = [:], timeout: TimeInterval = 60) async -> JSONValue? {
        do { return try await rpc(method, params, timeout: timeout) }
        catch { errorMessage = error.localizedDescription; return nil }
    }

    /// Routes to the home runtime when paired and connected, otherwise to the on-device engine.
    /// The two are never mixed for one call.
    func rpc(_ method: String, _ params: JSONValue = [:], timeout: TimeInterval = 60) async throws -> JSONValue {
        if remoteConnected, let r = remote { return try await r.call(method, params, timeout: timeout) }
        return try await bridge.call(method, params, timeout: timeout)
    }

    var engineReachable: Bool { remoteConnected || bridge.isConnected }

    // MARK: Home runtime (Mode B)

    func connectRemote(code: String, host: String, port: Int) async {
        let h = host.trimmingCharacters(in: .whitespaces)
        do {
            let psk = try RemoteLink.parse(code: code)
            guard !h.isEmpty, (1...65535).contains(port) else { throw RemoteLink.LinkError.protocolError("enter the PC's address and port") }
            remote?.close()
            remoteState = "Connecting to \(h):\(port)…"
            let link = RemoteLink(psk: psk)
            link.onEvent = { [weak self] name, data in self?.handleEvent(name, data) }
            link.onClose = { [weak self] in
                guard let self else { return }
                self.remoteConnected = false
                self.remote = nil
                self.remoteState = "Disconnected (using the on-device engine)"
                Task { await self.refreshAll() }
            }
            try await link.connect(host: h, port: UInt16(port))
            remote = link
            remoteConnected = true
            try keychain.set("zmf.auth.remote.pairing", code.trimmingCharacters(in: .whitespacesAndNewlines))
            UserDefaults.standard.set(h, forKey: "zmf.remote.host")
            UserDefaults.standard.set(port, forKey: "zmf.remote.port")
            let info = try? await link.call("runtime.info", timeout: 10)
            remoteState = "Connected to \(info?["host"].string ?? h) (\(info?["platform"].string ?? "home runtime"))"
            await refreshAll()
        } catch {
            remoteConnected = false
            remoteState = "Not connected: \(error.localizedDescription)"
        }
    }

    func reconnectSavedRemote() async {
        guard let code = try? keychain.get("zmf.auth.remote.pairing"), !remoteHost.isEmpty else { return }
        await connectRemote(code: code, host: remoteHost, port: remotePort)
    }

    func disconnectRemote(forget: Bool) {
        remote?.close()
        remote = nil
        remoteConnected = false
        remoteState = forget ? "Pairing removed" : "Disconnected (using the on-device engine)"
        if forget {
            try? keychain.delete("zmf.auth.remote.pairing")
            UserDefaults.standard.removeObject(forKey: "zmf.remote.host")
        }
        Task { await refreshAll() }
    }

    func refreshAll() async {
        async let s = rpc("settings.get")
        async let sv = rpc("servers.list")
        async let pl = rpc("players.list")
        async let ac = rpc("accounts.list")
        async let se = rpc("season.list")
        settings = (try? await s) ?? settings
        servers = (try? await sv)?.array ?? servers
        players = (try? await pl)?.array ?? players
        accounts = (try? await ac)?.array ?? accounts
        seasons = (try? await se)?.array ?? seasons
        await refreshDashboard()
    }

    func refreshDashboard() async {
        guard engineReachable else { return }
        if let d = try? await rpc("engine.dashboard", timeout: 10) {
            dashboard = d
            emergencyStopped = d["emergencyStop"].bool ?? false
            for a in d["activities"].array { if let id = a["playerId"].string { agentStatus[id] = (agentStatus[id] ?? [:]).merging(a.object) } }
        }
        if let st = try? await rpc("season.standings", timeout: 10) { standings = st.array }
        if let sp = try? await rpc("speed.state", timeout: 10) { speedState = sp }
    }

    var activeSeason: JSONValue? {
        let id = settings["activeSeasonId"].string
        return seasons.first { $0["id"].string == id } ?? seasons.first
    }

    // MARK: Lifecycle (no background-execution tricks)

    private func observeSystem() {
        let nc = NotificationCenter.default
        observers.append(nc.addObserver(forName: ProcessInfo.thermalStateDidChangeNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.thermalChanged() }
        })
        observers.append(nc.addObserver(forName: UIApplication.didReceiveMemoryWarningNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in _ = await self?.call("lifecycle.memoryWarning") }
        })
        observers.append(nc.addObserver(forName: .zmfEngineExited, object: nil, queue: .main) { [weak self] n in
            Task { @MainActor in self?.engineState = .stopped("exit code \(n.userInfo?["code"] ?? "?")") }
        })
    }

    private func thermalChanged() {
        thermal = ProcessInfo.processInfo.thermalState
        let s: String
        switch thermal {
        case .nominal: s = "nominal"
        case .fair: s = "fair"
        case .serious: s = "serious"
        case .critical: s = "critical"
        @unknown default: s = "serious"
        }
        if thermal == .critical { llama.cancel() }
        Task { _ = await call("lifecycle.thermal", ["state": .string(s)]) }
    }

    func scenePhaseChanged(_ phase: ScenePhase) {
        switch phase {
        case .background:
            guard bridge.isConnected else { return }
            // A short, standard background task lets the engine save and log players out politely.
            backgroundTask = UIApplication.shared.beginBackgroundTask(withName: "zmf.save") { [weak self] in
                self?.endBackgroundTask()
            }
            Task {
                _ = try? await bridge.call("lifecycle.willSuspend", timeout: 5)
                if backgroundPolicy == .disconnect {
                    playersOnlineBeforeBackground = clientStates.filter { ["spawned", "connecting", "configuring", "authenticating"].contains($0.value["state"].string ?? "") }.map(\.key)
                    _ = try? await bridge.call("clients.disconnectAll", timeout: 8)
                }
                endBackgroundTask()
            }
        case .active:
            Task {
                guard await bridge.waitUntilConnected(timeout: 10) else { return }
                _ = try? await bridge.call("lifecycle.didResume")
                if autoReconnectOnResume, !playersOnlineBeforeBackground.isEmpty, !emergencyStopped {
                    let ids = playersOnlineBeforeBackground
                    playersOnlineBeforeBackground = []
                    _ = await call("clients.connectSelected", ["playerIds": JSONValue(strings: ids)], timeout: 300)
                }
                await refreshAll()
            }
        default: break
        }
    }

    private func endBackgroundTask() {
        if backgroundTask != .invalid {
            UIApplication.shared.endBackgroundTask(backgroundTask)
            backgroundTask = .invalid
        }
    }
}
