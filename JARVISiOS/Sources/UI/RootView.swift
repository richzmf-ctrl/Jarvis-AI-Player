import SwiftUI

struct RootView: View {
    var body: some View {
        TabView {
            NavigationStack { HomeView() }
                .tabItem { Label("Home", systemImage: "house.fill") }
            NavigationStack { PlayersView() }
                .tabItem { Label("AI Players", systemImage: "person.3.fill") }
            NavigationStack { ServersView() }
                .tabItem { Label("SMP Servers", systemImage: "server.rack") }
            NavigationStack { StudioView() }
                .tabItem { Label("YouTube Studio", systemImage: "play.rectangle.fill") }
            NavigationStack { MoreView() }
                .tabItem { Label("More", systemImage: "square.grid.2x2.fill") }
        }
    }
}

struct MoreView: View {
    var body: some View {
        List {
            Section("Play") {
                NavigationLink { PlayMinecraftView() } label: { Label("Play Minecraft", systemImage: "gamecontroller.fill") }
                NavigationLink { WorldsView() } label: { Label("Singleplayer Worlds", systemImage: "globe.europe.africa.fill") }
                NavigationLink { LiveMonitorListView() } label: { Label("Live POV Monitor", systemImage: "dot.radiowaves.left.and.right") }
                NavigationLink { VoiceChatView() } label: { Label("Voice Chat", systemImage: "waveform") }
            }
            Section("Create") {
                NavigationLink { PlayerEditorView(profile: nil) } label: { Label("Create AI Player", systemImage: "person.badge.plus") }
                NavigationLink { SkinStudioView() } label: { Label("Skin Studio", systemImage: "paintpalette.fill") }
                NavigationLink { ModWorkshopView() } label: { Label("Mod Workshop", systemImage: "shippingbox.fill") }
                NavigationLink { ModForgeView() } label: { Label("Custom Mod Forge", systemImage: "hammer.fill") }
            }
            Section("Studio") {
                NavigationLink { RecordingLibraryView() } label: { Label("Recording Library", systemImage: "record.circle") }
                NavigationLink { EpisodeManagerView() } label: { Label("Episode Manager", systemImage: "film.stack") }
                NavigationLink { CollabEditorView() } label: { Label("Collab Editor (multi-POV)", systemImage: "rectangle.3.group") }
                NavigationLink { ContentCalendarView() } label: { Label("Content Calendar", systemImage: "calendar") }
                NavigationLink { SMPEventsView() } label: { Label("SMP Events", systemImage: "party.popper.fill") }
            }
            Section("System") {
                NavigationLink { LocalAIView() } label: { Label("Local AI Manager", systemImage: "cpu.fill") }
                NavigationLink { PerformanceView() } label: { Label("System Performance", systemImage: "speedometer") }
                NavigationLink { FeatureStatusView() } label: { Label("Feature Status (honest report)", systemImage: "checklist") }
                NavigationLink { SettingsView() } label: { Label("Settings", systemImage: "gearshape.fill") }
            }
        }
        .navigationTitle("J.A.R.V.I.S.")
        .jarvisBackground()
    }
}
