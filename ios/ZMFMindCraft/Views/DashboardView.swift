import SwiftUI

struct DashboardView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var models: ModelManager

    var d: JSONValue { model.dashboard }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if model.emergencyStopped {
                    Card(title: "Emergency stop active", systemImage: "exclamationmark.octagon.fill") {
                        Text("All AI players were disconnected and automatic reconnection is blocked.").font(.callout)
                        AsyncButton(action: { await model.call("clients.clearEmergencyStop"); await model.refreshDashboard() }) {
                            Text("Clear emergency stop")
                        }.buttonStyle(.bordered)
                    }
                }
                Card(title: "Server", systemImage: "server.rack") {
                    if d["server"].isNull {
                        Text("No server selected. Add one in More → Servers.").foregroundStyle(.secondary)
                    } else {
                        KeyValueRow(key: d["server"]["name"].text, value: d["server"]["address"].text)
                        let st = d["server"]["status"]
                        if !st.isNull {
                            KeyValueRow(key: "Status", value: st["online"].bool == true ? "online · \(st["players"]["online"].text)/\(st["players"]["max"].text) players" : "offline / unreachable")
                            KeyValueRow(key: "Version", value: "\(st["versionName"].text) (protocol \(st["protocol"].text))")
                            KeyValueRow(key: "ZMF compatibility", value: st["compat"]["label"].string ?? st["compat"]["level"].text)
                        }
                    }
                    KeyValueRow(key: "World day", value: d["worldDay"].text)
                }
                Card(title: "AI players", systemImage: "person.3.fill") {
                    KeyValueRow(key: "Connected", value: "\(d["connected"].int ?? 0) of \(model.players.count)")
                    ForEach(d["clients"].array, id: \.self) { c in
                        let id = c["playerId"].string ?? ""
                        let a = model.agentStatus[id] ?? .null
                        HStack {
                            StatusDot(state: c["state"].string ?? "")
                            Text(c["name"].text).bold()
                            Spacer()
                            VStack(alignment: .trailing) {
                                Text(a["action"]["name"].string ?? a["mode"].string ?? c["state"].text).font(.callout)
                                if let src = a["action"]["source"].string { Text("by \(src)").font(.caption2).foregroundStyle(.secondary) }
                            }
                        }
                    }
                    HStack {
                        AsyncButton(action: { await model.call("agents.pauseAll") }) { Label("Pause AI", systemImage: "pause.fill") }
                        AsyncButton(action: { await model.call("agents.resumeAll") }) { Label("Resume AI", systemImage: "play.fill") }
                        Spacer()
                        AsyncButton(role: .destructive, action: { await model.call("clients.disconnectAll", timeout: 30) }) { Label("Log out all", systemImage: "rectangle.portrait.and.arrow.right") }
                    }.buttonStyle(.bordered).font(.callout)
                }
                Card(title: "Lifesteal standings", systemImage: "heart.fill") {
                    if model.standings.isEmpty {
                        Text("No server-confirmed heart data yet. Hearts are read from the server (max-health attribute and plugin messages), never simulated.")
                            .font(.callout).foregroundStyle(.secondary)
                    }
                    ForEach(model.standings.prefix(8), id: \.self) { s in
                        HStack {
                            Text(s["name"].text).bold()
                            if s["ai"].bool == true { Text("AI").font(.caption2).foregroundStyle(.secondary) }
                            if s["eliminated"].bool == true { Text("ELIMINATED").font(.caption2.bold()).foregroundStyle(.red) }
                            Spacer()
                            Text("\(s["kills"].int ?? 0)K / \(s["deaths"].int ?? 0)D").font(.caption).monospacedDigit()
                            HeartsView(hearts: s["hearts"].double)
                        }
                    }
                }
                Card(title: "J.A.R.V.I.S. local AI", systemImage: "cpu") {
                    KeyValueRow(key: "Model", value: models.loaded?.name ?? "none loaded")
                    let inf = d["inference"]
                    KeyValueRow(key: "Queue", value: "\(inf["queued"].array.count) waiting · \(inf["running"].isNull ? "idle" : "thinking for \(model.playerName(inf["running"]["agentId"].string))")")
                    KeyValueRow(key: "Speed", value: inf["stats"]["lastTokensPerSec"].isNull ? "—" : "\(inf["stats"]["lastTokensPerSec"].text) tokens/s")
                    KeyValueRow(key: "Thermal", value: "\(model.thermal)")
                    if models.loaded == nil {
                        Text("Without a model, players follow the rule-based survival planner (shown as “rules”) and do not chat.").font(.caption).foregroundStyle(.orange)
                    }
                }
                Card(title: "Recent events", systemImage: "list.bullet.rectangle") {
                    if d["recentEvents"].array.isEmpty { Text("Nothing yet.").foregroundStyle(.secondary) }
                    ForEach(d["recentEvents"].array.reversed().prefix(10), id: \.self) { e in
                        HStack(alignment: .top) {
                            Text(clockTime(e["t"].double)).font(.caption.monospacedDigit()).foregroundStyle(.secondary)
                            Text(e["text"].string ?? e["type"].text).font(.callout)
                        }
                    }
                }
                Card(title: "Device", systemImage: "iphone") {
                    KeyValueRow(key: "Engine memory", value: "\(d["engineMemoryMB"]["rss"].text) MB RSS")
                    KeyValueRow(key: "Recording", value: d["recording"].isNull ? "off" : "on")
                    Text("Five-player performance has not been measured on a physical iPhone yet. Watch thermal state and reduce players if the device heats up.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }.padding()
        }
        .navigationTitle("ZMF MindCraft")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button(role: .destructive) {
                    Task { await model.call("clients.emergencyStop") ; await model.refreshDashboard() }
                } label: { Label("Emergency stop", systemImage: "exclamationmark.octagon.fill") }.tint(.red)
            }
        }
        .refreshable { await model.refreshAll() }
    }
}
