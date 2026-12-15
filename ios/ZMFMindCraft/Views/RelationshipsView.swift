import SwiftUI

/// Social graph from each AI player's own memory (what that player believes, not ground truth).
struct RelationshipsView: View {
    @EnvironmentObject var model: AppModel
    @State private var memories: [String: JSONValue] = [:]

    var body: some View {
        List {
            Section {
                Text("Each row is how one AI player feels about another, from that player's private memory. Different players can disagree.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            ForEach(model.players, id: \.self) { p in
                let id = p["id"].string ?? ""
                let m = memories[id] ?? .null
                Section(p["characterName"].text) {
                    let rels = m["relationships"].object.sorted { ($0.value["affinity"].double ?? 0) > ($1.value["affinity"].double ?? 0) }
                    if rels.isEmpty { Text("No relationships yet.").font(.caption).foregroundStyle(.secondary) }
                    ForEach(rels, id: \.key) { entry in
                        let aff = entry.value["affinity"].double ?? 0
                        HStack {
                            Text(entry.key)
                            Spacer()
                            Text(entry.value["status"].text).font(.caption).foregroundStyle(statusColor(entry.value["status"].string))
                            Gauge(value: aff + 1, in: 0...2) { EmptyView() }
                                .gaugeStyle(.accessoryLinearCapacity).tint(aff >= 0 ? .green : .red).frame(width: 70)
                        }
                    }
                    let allies = m["alliances"].array.filter { $0["active"].bool != false }
                    if !allies.isEmpty { Text("Alliances: " + allies.map { $0["with"].text }.joined(separator: ", ")).font(.caption) }
                    if !m["betrayals"].array.isEmpty { Text("Betrayals remembered: \(m["betrayals"].array.count)").font(.caption).foregroundStyle(.red) }
                }
            }
        }
        .navigationTitle("Relationships")
        .task { await load() }
        .refreshable { await load() }
    }

    private func statusColor(_ s: String?) -> Color {
        switch s { case "ally", "friend": return .green; case "enemy", "rival", "war": return .red; default: return .secondary }
    }

    private func load() async {
        for p in model.players {
            guard let id = p["id"].string else { continue }
            if let m = await model.call("memory.get", ["playerId": .string(id)]) { memories[id] = m }
        }
    }
}
