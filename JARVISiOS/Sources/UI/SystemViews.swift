import SwiftUI
import Charts
import UniformTypeIdentifiers

struct LocalAIView: View {
    @ObservedObject private var ai = LocalAIEngine.shared
    @State private var urlText = ""
    @State private var importing = false

    var body: some View {
        List {
            Section("JARVIS Craft Brain V1") {
                StateBadge(state: .notImplemented)
                Text(ai.backendStatus).font(.caption)
                LabeledContent("Decision layers", value: "Reflex FSM · activity executor · utility planner · A*")
                LabeledContent("Dialogue", value: "Rule-based persona composer (on-device)")
                LabeledContent("Cloud AI", value: "Never used")
                LabeledContent("Requests served", value: "\(ai.requestsServed)")
                LabeledContent("Avg LLM latency", value: ai.averageLatencyMs > 0 ? "\(Int(ai.averageLatencyMs)) ms" : "—")
            }
            Section("Model files (GGUF)") {
                ForEach(ai.models) { m in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(m.name).font(.callout)
                            Text("\(formatBytes(m.sizeBytes)) · \(m.quantization)").font(.caption).foregroundStyle(.secondary)
                        }
                        Spacer()
                        if ai.selectedModel == m.url { Image(systemName: "checkmark.circle.fill").foregroundStyle(.green) }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { ai.selectedModel = m.url }
                    .swipeActions { Button("Delete", role: .destructive) { ai.delete(m) } }
                }
                TextField("https://… direct .gguf download URL", text: $urlText).textInputAutocapitalization(.never).keyboardType(.URL)
                Button("Download model") { if let u = URL(string: urlText) { ai.download(from: u) } }.disabled(URL(string: urlText) == nil || ai.downloadProgress != nil)
                if let p = ai.downloadProgress {
                    ProgressView(value: p)
                    Button("Cancel", role: .destructive) { ai.cancelDownload() }
                }
                Button("Import from Files") { importing = true }
                if let e = ai.downloadError { Text(e).font(.caption).foregroundStyle(.red) }
                Text("Recommended for iPhone 16 Pro (8 GB RAM): a 1–3B parameter model at Q4_K_M (≈1–2 GB). One shared model serves all AI players with separate persona contexts.")
                    .font(.caption2).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Local AI Manager")
        .jarvisBackground()
        .fileImporter(isPresented: $importing, allowedContentTypes: [.data]) { r in
            if case .success(let u) = r { ai.importModel(from: u) }
        }
    }
}

struct PerformanceView: View {
    @EnvironmentObject var perf: PerformanceMonitor
    @EnvironmentObject var agents: AgentManager
    @EnvironmentObject var store: AppStore

    var body: some View {
        List {
            Section("Profile") {
                Picker("Performance profile", selection: $perf.profile) { ForEach(PerformanceProfile.allCases) { Text($0.title).tag($0) } }
                    .pickerStyle(.segmented)
                LabeledContent("AI player limit now", value: "\(perf.recommendedMaxAgents)")
                if let t = perf.throttleReason { Text(t).foregroundStyle(.orange) }
            }
            Section("Live") {
                LabeledContent("App memory", value: "\(Int(perf.memoryMB)) MB")
                LabeledContent("Memory headroom", value: "\(Int(perf.availableMemoryMB)) MB")
                LabeledContent("CPU", value: "\(Int(perf.cpuPercent))%")
                LabeledContent("Thermal", value: perf.thermalLabel)
                LabeledContent("Battery", value: perf.batteryLevel < 0 ? "n/a" : "\(Int(perf.batteryLevel * 100))%")
                LabeledContent("AI players online", value: "\(agents.onlineCount)")
                LabeledContent("Avg agent tick", value: String(format: "%.2f ms", perf.averageTickMs()))
                LabeledContent("AI response latency", value: perf.aiLatencyMs > 0 ? "\(Int(perf.aiLatencyMs)) ms" : "rule-based (<1 ms)")
                LabeledContent("Recording", value: "\(agents.recordingCount) players")
            }
            Section("Memory (MB)") {
                Chart(perf.history, id: \.time) { s in
                    LineMark(x: .value("Time", s.time), y: .value("MB", s.memoryMB)).foregroundStyle(JTheme.cyan)
                }
                .frame(height: 140)
                Chart(perf.history, id: \.time) { s in
                    LineMark(x: .value("Time", s.time), y: .value("CPU %", s.cpuPercent)).foregroundStyle(.orange)
                }
                .frame(height: 100)
            }
            Section("Acceptance stress test (1 · 2 · 5 · 10 · 15 · 20)") {
                Text("Connects real AI players to your default server, holds each level for 45 s and measures memory, CPU, thermal state, battery, tick time and disconnects. Stops at the first failure. Needs as many saved AI players as the level.")
                    .font(.caption).foregroundStyle(.secondary)
                Button(agents.stressRunning ? "Running…" : "Run stress test") { agents.runStressTest() }.disabled(agents.stressRunning || store.defaultServer == nil)
                if let r = agents.stressReport {
                    ForEach(r.levels) { l in
                        VStack(alignment: .leading) {
                            Text("\(l.requested) requested → \(l.connected) connected · \(l.passed ? "PASS" : "FAIL") \(l.note)").font(.callout.bold())
                                .foregroundStyle(l.passed ? .green : .red)
                            Text("peak \(Int(l.peakMemoryMB)) MB · CPU \(Int(l.averageCPU))% · \(l.worstThermal) · tick \(String(format: "%.2f", l.averageTickMs)) ms · battery \(l.batteryDeltaPercent)%")
                                .font(.caption)
                        }
                    }
                    if let a = r.aborted { Text("Stopped: \(a)").font(.caption).foregroundStyle(.orange) }
                }
            }
        }
        .navigationTitle("System Performance")
        .jarvisBackground()
    }
}

struct SettingsView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var studio: CreatorStudio

    var body: some View {
        Form {
            Section("You") {
                TextField("Your Minecraft username", text: $store.ownerName).textInputAutocapitalization(.never).autocorrectionDisabled()
                Text("AI players treat this player as their owner (follow me, leave, etc.).").font(.caption).foregroundStyle(.secondary)
            }
            Section("Recording") {
                Toggle("Record AI sessions by default", isOn: $store.recordByDefault)
                Toggle("Auto-edit finished recordings", isOn: $store.autoEditRecordings)
                Stepper("Recording storage limit: \(Int(store.maxRecordingStorageGB)) GB", value: $store.maxRecordingStorageGB, in: 1...100)
                LabeledContent("Used by recordings", value: formatBytes(studio.recordingsSizeBytes))
            }
            Section("App lifecycle") {
                Toggle("Reconnect AI players when I return to JARVIS", isOn: $store.resumeAfterBackground)
                Text("iOS suspends ordinary apps shortly after they leave the screen. JARVIS disconnects AI players cleanly, saves their memories and finalises recordings, and does not claim 24/7 background play.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Section("Privacy") {
                Toggle("Voice processing consent", isOn: $store.voiceConsent)
                TextField("AI disclosure for videos", text: $store.aiDisclosure, axis: .vertical)
                Text("No telemetry. No accounts required. Internet is used only for Minecraft servers, Modrinth, model downloads you start, and exports you choose.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Section("Storage") {
                LabeledContent("Data folder", value: "Files › On My iPhone › JARVIS")
                LabeledContent("Database", value: formatBytes(FileTools.size(of: Database.shared.url)))
                LabeledContent("Episodes", value: formatBytes(FileTools.size(of: AppPaths.videos)))
                LabeledContent("Mods", value: formatBytes(FileTools.size(of: AppPaths.mods)))
                LabeledContent("Models", value: formatBytes(FileTools.size(of: AppPaths.models)))
            }
            Section("About") {
                LabeledContent("Version", value: "\(JARVISLimits.version) – \(JARVISLimits.updateName)")
                LabeledContent("Minecraft protocol", value: "Java \(MCVersion.name) (\(MCVersion.protocolNumber))")
                Text("Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft. No Mojang assets are bundled.")
                    .font(.caption2).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Settings")
        .jarvisBackground()
    }
}

struct FeatureStatusView: View {
    struct Row: Identifiable { let id = UUID(); let name: String; let state: ImplementationState }
    let rows: [Row] = FeatureStatus.all.map { Row(name: $0.0, state: $0.1) }

    var body: some View {
        List {
            Section { Text("Every feature, labelled with the required implementation state. Nothing below is a working-looking placeholder.").font(.caption) }
            ForEach(ImplementationState.allCases, id: \.self) { st in
                let items = rows.filter { $0.state == st }
                if !items.isEmpty {
                    Section(st.rawValue) {
                        ForEach(items) { r in Text(r.name).font(.callout) }
                    }
                }
            }
        }
        .navigationTitle("Feature Status")
        .jarvisBackground()
    }
}

struct PlayMinecraftView: View {
    @EnvironmentObject var store: AppStore
    var body: some View {
        List {
            Section("Integrated JARVIS client") {
                StateBadge(state: .notImplemented)
                Text("A playable 3D Minecraft-compatible client (renderer, touch controls, inventory UI) is not part of V0.1.0. JARVIS never redistributes Mojang client assets.")
                    .font(.caption)
            }
            Section("Play with the official Minecraft app") {
                Text("Join the same server with Minecraft for iOS (Bedrock) through a Geyser crossplay server, or with Java Edition on another device.")
                    .font(.callout)
                Button { if let u = URL(string: "minecraft://") { UIApplication.shared.open(u) } } label: { Label("Open Minecraft", systemImage: "arrow.up.forward.app") }
                Label("Switching apps suspends JARVIS. iOS stops its network connections after a short time, so your AI players will disconnect (cleanly) and can reconnect when you return. Use a second device, or keep JARVIS in the foreground (Split View is not available on iPhone).",
                      systemImage: "exclamationmark.triangle.fill")
                    .font(.caption).foregroundStyle(.yellow)
            }
            if let s = store.defaultServer {
                Section("Your server") {
                    LabeledContent("Address", value: "\(s.host):\(s.port)")
                    if s.edition == .crossplay { LabeledContent("Bedrock port (Geyser)", value: "19132") }
                }
            }
        }
        .navigationTitle("Play Minecraft")
        .jarvisBackground()
    }
}

struct WorldsView: View {
    @State private var worlds: [URL] = []
    @State private var importing = false
    @State private var share: ShareItem?

    var body: some View {
        List {
            Section("Local single-player sandbox") {
                StateBadge(state: .notImplemented)
                Text("An integrated local world engine for private AI adventures is planned. For now, run a small offline-mode server on your network or a host you control.")
                    .font(.caption)
            }
            Section("World files") {
                Button { importing = true } label: { Label("Import world (.zip / .mcworld)", systemImage: "square.and.arrow.down") }
                ForEach(worlds, id: \.self) { w in
                    HStack {
                        Text(w.lastPathComponent)
                        Spacer()
                        Text(formatBytes(FileTools.size(of: w))).font(.caption).foregroundStyle(.secondary)
                        Button { share = ShareItem(urls: [w]) } label: { Image(systemName: "square.and.arrow.up") }
                    }
                    .swipeActions { Button("Delete", role: .destructive) { try? FileManager.default.removeItem(at: w); reload() } }
                }
            }
        }
        .navigationTitle("Singleplayer Worlds")
        .jarvisBackground()
        .onAppear { reload() }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.zip, .data]) { r in
            guard case .success(let u) = r else { return }
            let scoped = u.startAccessingSecurityScopedResource()
            defer { if scoped { u.stopAccessingSecurityScopedResource() } }
            let dest = AppPaths.worlds.appendingPathComponent(u.lastPathComponent)
            try? FileManager.default.removeItem(at: dest)
            try? FileManager.default.copyItem(at: u, to: dest)
            reload()
        }
        .sheet(item: $share) { ShareSheet(items: $0.urls) }
    }

    private func reload() {
        worlds = (try? FileManager.default.contentsOfDirectory(at: AppPaths.worlds, includingPropertiesForKeys: nil)) ?? []
    }
}

enum FeatureStatus {
    static let all: [(String, ImplementationState)] = [
        ("SwiftUI app, navigation, dark JARVIS theme", .notDeviceTested),
        ("SQLite persistence: profiles, servers, memories, relationships, episodes, mods", .notDeviceTested),
        ("AI Player Creator (20 max) + Randomizer + 20 personality presets", .notDeviceTested),
        ("Java protocol 769 (1.21.4): handshake, offline login, compression, configuration, play", .notDeviceTested),
        ("Server List Ping (any Java version)", .notDeviceTested),
        ("Bedrock RakNet status ping", .notDeviceTested),
        ("Chunk decoding, block/entity tracking, player list", .notDeviceTested),
        ("A* pathfinding, walking, step-up, drops, swimming (basic)", .experimental),
        ("Mining by hand (resource selection + dig timing)", .experimental),
        ("Combat vs hostile mobs, fleeing, death & respawn", .experimental),
        ("Chat understanding (follow, stop, mine, explore, status, base, leave)", .notDeviceTested),
        ("Utility planner + reflex FSM per personality", .notDeviceTested),
        ("Multiple simultaneous AI players with staggered joins", .notDeviceTested),
        ("Autonomous join/leave schedules (foreground only)", .notDeviceTested),
        ("Persistent memories, friendships, rivalries, base locations", .notDeviceTested),
        ("Performance monitor (memory, CPU, thermal, battery, storage) + auto-throttling", .notDeviceTested),
        ("Stress test runner 1/2/5/10/15/20 (measures real device)", .notDeviceTested),
        ("Lightweight replay recording per AI player", .notDeviceTested),
        ("Auto-editing: highlights, time-lapse bridging, chapters, captions", .notDeviceTested),
        ("H.264 video rendering (top-down replay reconstruction, 720p/1080p)", .notDeviceTested),
        ("Titles, descriptions, thumbnails from real events", .notDeviceTested),
        ("Collab (multi-POV) episodes", .notDeviceTested),
        ("Export to Photos / Files / YouTube app share sheet", .notDeviceTested),
        ("Skin Forge: procedural skins, outfits, pixel painter, 3D preview, PNG import/export", .notDeviceTested),
        ("Mod Workshop: Modrinth search/install, SHA-512 verification, dependencies, warnings", .notDeviceTested),
        ("Mod Forge: data pack + Bedrock pack + spec + tests from description", .notDeviceTested),
        ("Server configuration packages (Java, Bedrock, Geyser/Floodgate), backups", .notDeviceTested),
        ("Offline TTS voices per AI player + on-device push-to-talk commands", .notDeviceTested),
        ("Local LLM inference (llama.cpp/MLX)", .notImplemented),
        ("Microsoft account authentication (online-mode servers)", .notImplemented),
        ("Bedrock gameplay protocol", .notImplemented),
        ("Crafting, building, farming, trading, inventory sync, equipment, eating", .notImplemented),
        ("Simple Voice Chat proximity audio", .notImplemented),
        ("3D Minecraft renderer / playable integrated client / live POV video", .notImplemented),
        ("Local single-player sandbox world engine", .notImplemented),
        ("JARVIS AI Player Bridge (Paper plugin) – source only, not compiled here", .experimental),
        ("Direct YouTube API upload (OAuth)", .notImplemented),
        ("Phone-hosted Java/Bedrock dedicated server", .blocked),
        ("24/7 background gameplay while app is suspended", .blocked),
        ("Injecting into the official Minecraft iOS app", .blocked)
    ]
}
