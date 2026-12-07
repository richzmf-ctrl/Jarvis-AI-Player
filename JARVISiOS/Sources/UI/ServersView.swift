import SwiftUI

struct ServersView: View {
    @EnvironmentObject var store: AppStore
    @StateObject private var status = ServerStatusCenter.shared

    var body: some View {
        List {
            Section {
                Text("JARVIS AI players connect to Java 1.21.4 servers in offline mode. Bedrock servers show live status only in V0.1.0.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            ForEach(store.servers) { s in
                NavigationLink { ServerDetailView(serverID: s.id) } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(s.name).font(.headline)
                            if s.id == store.defaultServer?.id { Text("DEFAULT").font(.caption2.bold()).foregroundStyle(JTheme.cyan) }
                        }
                        Text("\(s.host):\(s.port) · \(s.edition.title)").font(.caption).foregroundStyle(.secondary)
                        statusLine(s)
                    }
                }
            }
            .onDelete { idx in for i in idx { store.delete(store.servers[i]) } }
        }
        .navigationTitle("SMP Servers")
        .jarvisBackground()
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink { ServerEditorView(server: nil) } label: { Image(systemName: "plus.circle.fill") }
            }
        }
        .refreshable { await status.refresh(store.servers) }
        .task { await status.refresh(store.servers) }
        .overlay {
            if store.servers.isEmpty {
                ContentUnavailableView("No servers", systemImage: "server.rack", description: Text("Add an external server or create an SMP configuration package."))
            }
        }
    }

    @ViewBuilder private func statusLine(_ s: ServerProfile) -> some View {
        if let st = status.java[s.id] {
            Text("● \(st.versionName) · \(st.onlinePlayers)/\(st.maxPlayers) online · \(st.latencyMs) ms\(st.protocolMatchesJPE ? "" : " · AI needs 1.21.4")")
                .font(.caption2).foregroundStyle(st.protocolMatchesJPE ? .green : .yellow)
        } else if let b = status.bedrock[s.id] {
            Text("● Bedrock \(b.version) · \(b.online)/\(b.max) · \(b.latencyMs) ms").font(.caption2).foregroundStyle(.green)
        } else if let e = status.errors[s.id] {
            Text("○ \(e)").font(.caption2).foregroundStyle(.red).lineLimit(1)
        }
    }
}

struct ServerDetailView: View {
    let serverID: UUID
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @StateObject private var status = ServerStatusCenter.shared
    @State private var message: String?
    @State private var share: ShareItem?
    @State private var crossplay: CrossplayManager.Check?

    var body: some View {
        if let s = store.servers.first(where: { $0.id == serverID }) {
            List {
                Section("Status") {
                    if let st = status.java[s.id] {
                        LabeledContent("Version", value: "\(st.versionName) (protocol \(st.protocolVersion))")
                        LabeledContent("Players", value: "\(st.onlinePlayers)/\(st.maxPlayers)")
                        LabeledContent("Latency", value: "\(st.latencyMs) ms")
                        Text(st.motd).font(.caption)
                        if !st.samplePlayers.isEmpty { Text("Online: " + st.samplePlayers.joined(separator: ", ")).font(.caption) }
                        if !st.protocolMatchesJPE {
                            Text("JPE V1 speaks protocol \(MCVersion.protocolNumber) (\(MCVersion.name)). AI players can't join this version yet.")
                                .font(.caption).foregroundStyle(.yellow)
                        }
                    } else if let b = status.bedrock[s.id] {
                        LabeledContent("Bedrock", value: "\(b.version) · \(b.online)/\(b.max)")
                        Text(b.motd).font(.caption)
                    } else {
                        Text(status.errors[s.id] ?? "Not checked").foregroundStyle(.secondary)
                    }
                    Button("Ping now") { Task { await status.refreshOne(s) } }
                    if s.edition == .crossplay {
                        Button("Check Java + Geyser ports") { Task { crossplay = await CrossplayManager.check(s) } }
                        if let c = crossplay {
                            LabeledContent("Java", value: c.javaStatus)
                            LabeledContent("Bedrock (Geyser)", value: c.bedrockStatus)
                        }
                    }
                }
                Section("Hosting") {
                    LabeledContent("Classification", value: s.hosting.title)
                    LabeledContent("Edition", value: s.edition.title)
                    LabeledContent("Software", value: s.config.software.title)
                    Button(s.id == store.defaultServer?.id ? "Default server ✓" : "Make default server") { store.defaultServerID = s.id }
                }
                Section("AI players on this server") {
                    ForEach(store.players) { p in
                        HStack {
                            Text(p.firstName)
                            Spacer()
                            if agents.isActive(p.id) {
                                Button("Leave") { agents.stop(p.id) }.tint(.red)
                            } else {
                                Button("Join") { agents.start(p, on: s) }
                            }
                        }
                    }
                }
                Section("Configuration package") {
                    Button {
                        do {
                            let dir = try ServerPackageBuilder.build(s, agents: store.players, owner: store.ownerName)
                            message = "Generated in Files › JARVIS › ServerPackages › \(dir.lastPathComponent)"
                        } catch { message = error.localizedDescription }
                    } label: { Label("Generate / update package", systemImage: "doc.badge.gearshape") }
                    Button {
                        do {
                            let dir = try ServerPackageBuilder.build(s, agents: store.players, owner: store.ownerName)
                            let zip = FileManager.default.temporaryDirectory.appendingPathComponent("\(dir.lastPathComponent).zip")
                            try FileTools.zip(directory: dir, to: zip)
                            share = ShareItem(urls: [zip])
                        } catch { message = error.localizedDescription }
                    } label: { Label("Export package (.zip)", systemImage: "square.and.arrow.up") }
                    Button {
                        do { let b = try ServerPackageBuilder.backup(s); message = "Backup saved: \(b.lastPathComponent)" } catch { message = error.localizedDescription }
                    } label: { Label("Back up now", systemImage: "externaldrive.badge.timemachine") }
                    Text("Scheduled backups every \(s.config.backupIntervalHours) h run when JARVIS is open (iOS has no background cron).")
                        .font(.caption).foregroundStyle(.secondary)
                    if let message { Text(message).font(.caption) }
                }
            }
            .navigationTitle(s.name)
            .jarvisBackground()
            .toolbar { NavigationLink("Edit") { ServerEditorView(server: s) } }
            .sheet(item: $share) { ShareSheet(items: $0.urls) }
        }
    }
}

struct ServerEditorView: View {
    @EnvironmentObject var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var s: ServerProfile
    @State private var whitelistText: String
    @State private var opsText: String

    @MainActor init(server: ServerProfile?) {
        let initial = server ?? ServerProfile(name: "JARVIS SMP", host: "192.168.1.10")
        _s = State(initialValue: initial)
        _whitelistText = State(initialValue: initial.config.whitelist.joined(separator: ", "))
        _opsText = State(initialValue: initial.config.operators.joined(separator: ", "))
    }

    var body: some View {
        Form {
            Section("Server") {
                TextField("Server name", text: $s.name)
                TextField("Host / IP", text: $s.host).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                TextField("Port", value: $s.port, format: .number.grouping(.never)).keyboardType(.numberPad)
                Picker("Edition", selection: $s.edition) { ForEach(MinecraftEdition.allCases) { Text($0.title).tag($0) } }
                Picker("Hosting", selection: $s.hosting) { ForEach(HostingKind.allCases) { Text($0.title).tag($0) } }
                if s.hosting == .phoneHostedExperimental {
                    Text("A native iPhone-hosted Minecraft server is not available in V0.1.0. Official Java/Bedrock server binaries cannot run on iOS.")
                        .font(.caption).foregroundStyle(.yellow)
                }
                Picker("Software", selection: $s.config.software) { ForEach(ServerSoftware.allCases) { Text($0.title).tag($0) } }
            }
            Section("World") {
                TextField("Description", text: $s.config.description)
                TextField("MOTD", text: $s.config.motd)
                TextField("Seed (blank = random)", text: $s.config.seed)
                Picker("Difficulty", selection: $s.config.difficulty) { ForEach(["peaceful", "easy", "normal", "hard"], id: \.self) { Text($0.capitalized) } }
                Picker("Game mode", selection: $s.config.gamemode) { ForEach(["survival", "creative", "adventure"], id: \.self) { Text($0.capitalized) } }
                Toggle("Hardcore", isOn: $s.config.hardcore)
                Toggle("PvP", isOn: $s.config.pvp)
                Stepper("Max players: \(s.config.maxPlayers)", value: $s.config.maxPlayers, in: 2...200)
                Stepper("View distance: \(s.config.viewDistance)", value: $s.config.viewDistance, in: 2...32)
            }
            Section("Access") {
                Toggle("Online mode (Microsoft auth)", isOn: $s.config.onlineMode)
                if s.config.onlineMode {
                    Text("JARVIS V0.1.0 AI players cannot join online-mode servers (Microsoft authentication not implemented).")
                        .font(.caption).foregroundStyle(.yellow)
                } else {
                    Text("Offline mode: protect the server with the whitelist and only expose it to people you trust.").font(.caption).foregroundStyle(.secondary)
                }
                TextField("Whitelist (comma separated)", text: $whitelistText)
                TextField("Operators (comma separated)", text: $opsText)
            }
            Section("Gamerules") {
                ForEach(s.config.gamerules.keys.sorted(), id: \.self) { key in
                    Toggle(key, isOn: Binding(get: { s.config.gamerules[key] == "true" }, set: { s.config.gamerules[key] = $0 ? "true" : "false" }))
                }
            }
            Section("Extras") {
                Toggle("Simple Voice Chat", isOn: $s.config.enableSimpleVoiceChat)
                Stepper("Backups every \(s.config.backupIntervalHours) h", value: $s.config.backupIntervalHours, in: 1...48)
            }
        }
        .navigationTitle("Server")
        .jarvisBackground()
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Save") {
                    s.config.whitelist = whitelistText.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                    s.config.operators = opsText.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                    if s.edition == .bedrock && s.port == 25565 { s.port = 19132 }
                    if s.edition == .bedrock { s.config.software = .bedrockDedicated }
                    store.save(s)
                    dismiss()
                }
            }
        }
    }
}
