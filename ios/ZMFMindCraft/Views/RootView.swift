import SwiftUI

struct RootView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        TabView {
            NavigationStack { DashboardView() }
                .tabItem { Label("Dashboard", systemImage: "gauge.with.dots.needle.67percent") }
            NavigationStack { LivePOVView() }
                .tabItem { Label("Live POV", systemImage: "eye") }
            NavigationStack { EarthControlCenterView() }
                .tabItem { Label("Earth", systemImage: "globe.americas") }
            NavigationStack { UniverseControlCenterView() }
                .tabItem { Label("Universe", systemImage: "sparkles") }
            NavigationStack { MoreView() }
                .tabItem { Label("More", systemImage: "ellipsis.circle") }
        }
        .tint(.zmfAccent)
        .sheet(item: Binding(get: { model.deviceCode.map(DeviceCodePrompt.init) }, set: { if $0 == nil { model.deviceCode = nil } })) { p in
            DeviceCodeSheet(prompt: p)
        }
        .alert("ZMF MindCraft", isPresented: Binding(get: { model.errorMessage != nil }, set: { if !$0 { model.errorMessage = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(model.errorMessage ?? "") }
        .overlay(alignment: .top) {
            if model.remoteConnected {
                Text("Controlling the home runtime").font(.footnote.bold()).padding(8)
                    .background(.ultraThinMaterial, in: Capsule()).padding(.top, 4)
            } else if model.engineState != .running {
                Text(model.engineState.label).font(.footnote.bold()).padding(8)
                    .background(.ultraThinMaterial, in: Capsule()).padding(.top, 4)
            }
        }
    }
}

struct MoreView: View {
    var body: some View {
        List {
            Section("Play") {
                NavigationLink { PlayersView() } label: { Label("AI Players", systemImage: "person.3") }
                NavigationLink { SeasonsView() } label: { Label("Seasons", systemImage: "flag.checkered") }
            }
            Section("Setup") {
                NavigationLink { ServersView() } label: { Label("Servers", systemImage: "server.rack") }
                NavigationLink { ServerToolsView() } label: { Label("Server tools (RCON)", systemImage: "terminal") }
                NavigationLink { HomeRuntimeView() } label: { Label("Home runtime (Windows PC)", systemImage: "desktopcomputer") }
                NavigationLink { BackupsView() } label: { Label("Backups", systemImage: "externaldrive.badge.timemachine") }
                NavigationLink { AccountsView() } label: { Label("Microsoft Accounts", systemImage: "person.badge.key") }
                NavigationLink { ModelManagerView() } label: { Label("Model Manager", systemImage: "cpu") }
                NavigationLink { PluginsView() } label: { Label("Plugins & Mods", systemImage: "puzzlepiece.extension") }
            }
            Section("World & story") {
                NavigationLink { WorldMapView() } label: { Label("World Map", systemImage: "map") }
                NavigationLink { RelationshipsView() } label: { Label("Player Relationships", systemImage: "point.3.connected.trianglepath.dotted") }
                NavigationLink { SchedulingView() } label: { Label("Scheduling (Chronos)", systemImage: "calendar.badge.clock") }
                NavigationLink { RecordingStudioView() } label: { Label("Recording Studio", systemImage: "record.circle") }
            }
            Section("App") {
                NavigationLink { SettingsView() } label: { Label("Settings", systemImage: "gearshape") }
                NavigationLink { DiagnosticsView() } label: { Label("Diagnostics", systemImage: "stethoscope") }
            }
        }
        .navigationTitle("More")
    }
}

struct DeviceCodePrompt: Identifiable {
    let data: JSONValue
    var id: String { (data["accountId"].string ?? "") + (data["userCode"].string ?? "") }
}

/// Microsoft's device-code sign-in: the user signs in on Microsoft's own page; ZMF never sees the password.
struct DeviceCodeSheet: View {
    let prompt: DeviceCodePrompt
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Image(systemName: "person.badge.key.fill").font(.system(size: 44)).foregroundStyle(Color.zmfAccent)
                Text("Sign in with Microsoft").font(.title2.bold())
                Text("Open Microsoft's sign-in page and enter this code. Your password is entered only on Microsoft's site; ZMF MindCraft never sees it.")
                    .multilineTextAlignment(.center).foregroundStyle(.secondary)
                Text(prompt.data["userCode"].string ?? "—")
                    .font(.system(size: 38, weight: .bold, design: .monospaced)).textSelection(.enabled)
                HStack {
                    Button {
                        UIPasteboard.general.string = prompt.data["userCode"].string
                    } label: { Label("Copy code", systemImage: "doc.on.doc") }.buttonStyle(.bordered)
                    if let s = prompt.data["verificationUri"].string, let url = URL(string: s) {
                        Button { openURL(url) } label: { Label("Open sign-in page", systemImage: "safari") }.buttonStyle(.borderedProminent)
                    }
                }
                if let exp = prompt.data["expiresIn"].int { Text("Code expires in \(exp / 60) minutes.").font(.footnote).foregroundStyle(.secondary) }
                Text("This screen closes by itself when sign-in finishes.").font(.footnote).foregroundStyle(.secondary)
            }
            .padding()
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Hide") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}
