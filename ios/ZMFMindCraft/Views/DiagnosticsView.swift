import SwiftUI

struct DiagnosticsView: View {
    @EnvironmentObject var model: AppModel
    @State private var diag: JSONValue = .null
    @State private var inference: JSONValue = .null
    @State private var logFilter = ""

    var body: some View {
        List {
            Section("Engine") {
                KeyValueRow(key: "State", value: model.engineState.label)
                KeyValueRow(key: "Engine", value: model.engineInfo["version"].text)
                KeyValueRow(key: "Node", value: model.engineInfo["node"].text + (model.engineInfo["jitless"].bool == true ? " (jitless)" : ""))
                KeyValueRow(key: "Bridge port", value: "127.0.0.1:\(model.bridge.port)")
                KeyValueRow(key: "Keychain token entries", value: "\(model.keychain.count())")
                KeyValueRow(key: "Device", value: "\(ProcessInfo.processInfo.operatingSystemVersionString) · \(ProcessInfo.processInfo.activeProcessorCount) cores · \(ProcessInfo.processInfo.physicalMemory / 1_073_741_824) GB")
                KeyValueRow(key: "Thermal", value: "\(model.thermal)")
                if LlamaEngine.runningOnSimulator { Text("Running in the iOS Simulator: inference uses the CPU and performance numbers do not represent an iPhone.").font(.caption).foregroundStyle(.orange) }
            }
            Section("Minecraft 26.4 compatibility evidence") {
                Text(model.capabilities["primaryTarget"].compactJSON).font(.caption.monospaced())
                Text("Supported protocol versions: \(model.capabilities["supportedVersions"].array.suffix(6).map(\.text).joined(separator: ", "))…").font(.caption)
                ForEach(diag["live"].object.sorted { $0.key < $1.key }, id: \.key) { entry in
                    Text("Live on \(entry.key): \(entry.value.compactJSON)").font(.caption)
                }
            }
            Section("Clients") {
                ForEach(diag["clients"].array, id: \.self) { c in
                    VStack(alignment: .leading) {
                        HStack { StatusDot(state: c["state"].string ?? ""); Text(model.playerName(c["playerId"].string)).bold() }
                        Text(c.compactJSON).font(.caption2.monospaced()).lineLimit(5)
                    }
                }
            }
            Section("Inference") { Text(inference.prettyJSON).font(.caption2.monospaced()) }
            Section("Logs") {
                TextField("Filter", text: $logFilter)
                ShareLink(item: model.logs.map { "\(clockTime($0["t"].double)) [\($0["level"].text)] \($0["scope"].text): \($0["msg"].text)" }.joined(separator: "\n")) {
                    Label("Export logs", systemImage: "square.and.arrow.up")
                }
                ForEach(model.logs.reversed().filter { logFilter.isEmpty || $0["msg"].text.localizedCaseInsensitiveContains(logFilter) }.prefix(300), id: \.self) { l in
                    Text("\(clockTime(l["t"].double)) \(l["scope"].text): \(l["msg"].text)")
                        .font(.caption2.monospaced())
                        .foregroundStyle(l["level"].string == "error" ? .red : (l["level"].string == "warn" ? .orange : .primary))
                }
            }
        }
        .navigationTitle("Diagnostics")
        .task { await load() }
        .refreshable { await load() }
    }

    private func load() async {
        diag = await model.call("clients.diagnostics") ?? .null
        inference = await model.call("inference.status") ?? .null
        if let older = await model.call("logs.recent", ["n": 300]), model.logs.count < 50 { model.logs = older.array }
    }
}
