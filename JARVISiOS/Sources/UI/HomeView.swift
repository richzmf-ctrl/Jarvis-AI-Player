import SwiftUI

@MainActor
final class ServerStatusCenter: ObservableObject {
    static let shared = ServerStatusCenter()
    @Published private(set) var java: [UUID: ServerStatus] = [:]
    @Published private(set) var bedrock: [UUID: BedrockStatus] = [:]
    @Published private(set) var errors: [UUID: String] = [:]
    @Published private(set) var refreshing = false

    func refresh(_ servers: [ServerProfile]) async {
        refreshing = true
        defer { refreshing = false }
        await withTaskGroup(of: Void.self) { group in
            for s in servers {
                group.addTask { await self.refreshOne(s) }
            }
        }
    }

    func refreshOne(_ s: ServerProfile) async {
        do {
            if s.edition == .bedrock {
                let b = try await BedrockPing.ping(host: s.host, port: UInt16(clamping: s.port))
                bedrock[s.id] = b
            } else {
                let st = try await ServerListPing.ping(host: s.host, port: UInt16(clamping: s.port))
                java[s.id] = st
            }
            errors[s.id] = nil
        } catch {
            java[s.id] = nil
            bedrock[s.id] = nil
            errors[s.id] = error.localizedDescription
        }
    }

    func onlineCount(_ s: ServerProfile) -> Int? { java[s.id]?.onlinePlayers ?? bedrock[s.id]?.online }
    var reachableCount: Int { Set(java.keys).union(bedrock.keys).count }
}

struct HomeView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @EnvironmentObject var perf: PerformanceMonitor
    @EnvironmentObject var studio: CreatorStudio
    @StateObject private var status = ServerStatusCenter.shared
    @ObservedObject private var ai = LocalAIEngine.shared

    private var humansOnline: Int {
        store.servers.reduce(0) { total, s in
            guard let n = status.onlineCount(s) else { return total }
            let aiHere = agents.snapshots.values.filter { $0.connected && agents.isActive($0.profileID) }.count
            return total + max(0, n - (s.id == store.defaultServer?.id ? aiHere : 0))
        }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                header
                if let msg = agents.lastMessage {
                    JCard { Text(msg).font(.callout) }
                }
                if let t = perf.throttleReason {
                    JCard(title: "Performance guard", icon: "thermometer.high") { Text(t).foregroundStyle(JTheme.warn) }
                }
                JCard(title: "SMP status", icon: "server.rack") {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                        StatTile(label: "Reachable servers", value: "\(status.reachableCount)/\(store.servers.count)", icon: "server.rack")
                        StatTile(label: "Human players online", value: "\(humansOnline)", icon: "person.fill", tint: .orange)
                        StatTile(label: "AI players online", value: "\(agents.onlineCount)", icon: "cpu", tint: JTheme.cyan)
                        StatTile(label: "Recording now", value: "\(agents.recordingCount)", icon: "record.circle", tint: .red)
                        StatTile(label: "Editing / queued", value: "\(studio.editingCount)", icon: "scissors", tint: .purple)
                        StatTile(label: "Completed videos", value: "\(studio.episodes.count)", icon: "film", tint: .green)
                    }
                }
                JCard(title: "This iPhone", icon: "iphone") {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                        StatTile(label: "Free storage", value: String(format: "%.1f GB", perf.freeStorageGB), icon: "internaldrive")
                        StatTile(label: "Battery", value: perf.batteryLevel < 0 ? "n/a" : "\(Int(perf.batteryLevel * 100))%", icon: "battery.75", tint: .green)
                        StatTile(label: "Thermal state", value: perf.thermalLabel, icon: "thermometer.medium",
                                 tint: perf.thermalState == .nominal ? .green : JTheme.warn)
                        StatTile(label: "App memory", value: "\(Int(perf.memoryMB)) MB", icon: "memorychip")
                        StatTile(label: "CPU", value: "\(Int(perf.cpuPercent))%", icon: "cpu")
                        StatTile(label: "Local AI", value: ai.backend == nil ? "Rule-based" : "LLM", icon: "brain", tint: .mint)
                    }
                    Text("AI player limit right now: \(perf.recommendedMaxAgents) (\(perf.profile.title)). Measured, never assumed.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                quickActions
                if !agents.activeIDs.isEmpty {
                    JCard(title: "Active AI players", icon: "person.3.fill") {
                        ForEach(agents.activeIDs, id: \.self) { id in
                            if let p = store.player(id), let s = agents.snapshots[id] {
                                NavigationLink { LiveMonitorView(profileID: id) } label: {
                                    HStack {
                                        SkinFaceView(profile: p, size: 34)
                                        VStack(alignment: .leading) {
                                            Text(p.firstName).bold()
                                            Text("\(s.status) · \(s.activity)").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                                        }
                                        Spacer()
                                        if s.recording { Image(systemName: "record.circle.fill").foregroundStyle(.red) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .padding()
        }
        .navigationTitle("Home")
        .jarvisBackground()
        .refreshable { await status.refresh(store.servers) }
        .task { await status.refresh(store.servers) }
    }

    private var header: some View {
        HStack(spacing: 12) {
            Image(systemName: "cube.transparent.fill").font(.system(size: 40)).foregroundStyle(JTheme.cyan)
                .shadow(color: JTheme.cyan, radius: 10)
            VStack(alignment: .leading) {
                Text("J.A.R.V.I.S. AI").font(.system(.title, design: .monospaced).weight(.black))
                Text("Minecraft SMP Studio · v\(JARVISLimits.version) · \(JARVISLimits.updateName)").font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
        }
    }

    private var quickActions: some View {
        JCard(title: "Quick actions", icon: "bolt.fill") {
            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                Button { for p in store.players.prefix(perf.recommendedMaxAgents) where !agents.isActive(p.id) { agents.start(p) } } label: {
                    Label("Join all", systemImage: "play.fill").frame(maxWidth: .infinity)
                }
                Button(role: .destructive) { agents.stopAll() } label: { Label("Disconnect all", systemImage: "stop.fill").frame(maxWidth: .infinity) }
                Button { agents.pauseAll(true) } label: { Label("Pause all AI", systemImage: "pause.fill").frame(maxWidth: .infinity) }
                Button { agents.pauseAll(false) } label: { Label("Resume all AI", systemImage: "playpause.fill").frame(maxWidth: .infinity) }
                Button { agents.startGroupAdventure() } label: { Label("Group adventure", systemImage: "figure.hiking").frame(maxWidth: .infinity) }
                Button { for id in agents.activeIDs { agents.startRecording(id) } } label: {
                    Label("Record all", systemImage: "record.circle").frame(maxWidth: .infinity)
                }
            }
            .buttonStyle(.bordered)
        }
    }
}
