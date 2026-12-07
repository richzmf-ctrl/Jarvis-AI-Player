import SwiftUI

struct LiveMonitorListView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager

    var body: some View {
        List {
            if agents.activeIDs.isEmpty {
                Text("No AI players are online. Start one from AI Players.").foregroundStyle(.secondary)
            }
            ForEach(agents.activeIDs, id: \.self) { id in
                if let p = store.player(id) {
                    NavigationLink { LiveMonitorView(profileID: id) } label: { PlayerRow(profile: p) }
                }
            }
        }
        .navigationTitle("Live POV Monitor")
        .jarvisBackground()
    }
}

/// Live view of one AI player: top-down map of the real chunks it has loaded, vitals, chat and engine log.
struct LiveMonitorView: View {
    let profileID: UUID
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @State private var chat = ""

    var body: some View {
        let s = agents.snapshots[profileID]
        ScrollView {
            VStack(spacing: 12) {
                if let s {
                    JCard(title: "\(s.name) · \(s.status)", icon: "eye.fill") {
                        ZStack {
                            PixelMapView(rgb: s.mapPixels)
                            Circle().fill(JTheme.cyan).frame(width: 10, height: 10).shadow(color: JTheme.cyan, radius: 6)
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                        Text("Top-down map from decoded server chunks (32×32 blocks around the player). The 3D first-person renderer is not part of V0.1.0.")
                            .font(.caption2).foregroundStyle(.secondary)
                    }
                    JCard(title: "Vitals", icon: "heart.fill") {
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                            StatTile(label: "Health", value: "\(Int(s.health))/20", icon: "heart.fill", tint: .red)
                            StatTile(label: "Food", value: "\(s.food)/20", icon: "fork.knife", tint: .orange)
                            StatTile(label: "Mined", value: "\(s.blocksMined)", icon: "cube.fill")
                            StatTile(label: "Chunks", value: "\(s.loadedChunks)", icon: "square.grid.3x3.fill")
                            StatTile(label: "Hostiles near", value: "\(s.nearbyMobs)", icon: "exclamationmark.triangle.fill", tint: .yellow)
                            StatTile(label: "Tick cost", value: String(format: "%.2f ms", s.tickMillis), icon: "timer")
                        }
                        Text("Activity: \(s.activity)").font(.callout)
                        Text("XYZ \(Int(s.position.x)) / \(Int(s.position.y)) / \(Int(s.position.z)) · \(s.dimension.replacingOccurrences(of: "minecraft:", with: ""))")
                            .font(.caption.monospaced())
                        Text("Network ↓ \(formatBytes(Int64(s.traffic.received))) ↑ \(formatBytes(Int64(s.traffic.sent))) · \(s.decisions) planner decisions")
                            .font(.caption2).foregroundStyle(.secondary)
                        if !s.nearbyPlayers.isEmpty {
                            Text("Nearby: " + s.nearbyPlayers.map(\.name).joined(separator: ", ")).font(.caption)
                        }
                    }
                    JCard(title: "Server chat", icon: "bubble.left.and.bubble.right.fill") {
                        ForEach(Array(s.lastChat.suffix(15).enumerated()), id: \.offset) { _, line in
                            Text(line).font(.caption.monospaced())
                        }
                        HStack {
                            TextField("Say as \(s.name)…", text: $chat).textFieldStyle(.roundedBorder)
                            Button("Send") { agents.say(profileID, chat); chat = "" }.disabled(chat.isEmpty)
                        }
                    }
                    JCard(title: "JPE engine log", icon: "terminal.fill") {
                        ForEach(Array(s.log.suffix(25).enumerated()), id: \.offset) { _, line in
                            Text(line).font(.system(size: 10, design: .monospaced)).foregroundStyle(.secondary)
                        }
                    }
                } else {
                    ContentUnavailableView("Not online", systemImage: "wifi.slash")
                }
            }
            .padding()
        }
        .navigationTitle("Live POV")
        .jarvisBackground()
    }
}
