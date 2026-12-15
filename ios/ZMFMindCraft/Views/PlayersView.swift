import SwiftUI

struct PlayersView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        List {
            ForEach(model.players, id: \.self) { p in
                let id = p["id"].string ?? ""
                let st = model.clientStates[id]?["state"].string ?? model.dashboard["clients"].array.first { $0["playerId"].string == id }?["state"].string ?? "offline"
                NavigationLink { PlayerDetailView(playerId: id) } label: {
                    HStack {
                        StatusDot(state: st)
                        VStack(alignment: .leading) {
                            Text(p["characterName"].text).bold()
                            Text(p["personality"].text).font(.caption).lineLimit(1).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text(model.agentStatus[id]?["action"]["name"].string ?? st).font(.caption)
                    }
                }
            }
            Section {
                AsyncButton(action: { await model.call("players.save", ["characterName": "New Player"]); await model.refreshAll() }) {
                    Label("Add AI player", systemImage: "person.badge.plus")
                }
                AsyncButton(action: connectAll) { Label("Connect all assigned players", systemImage: "play.circle") }
            } footer: {
                Text("Players log in one at a time with a delay between logins. The default limit is five; more can be allowed in Settings once your device handles it.")
            }
        }
        .navigationTitle("AI Players")
        .task { await model.refreshAll() }
        .refreshable { await model.refreshAll() }
    }

    private func connectAll() async {
        let ids = model.players.filter { !$0["accountId"].isNull && $0["enabled"].bool != false }.compactMap { $0["id"].string }
        if ids.isEmpty { model.errorMessage = "Assign a Microsoft account to at least one player first."; return }
        await model.call("clients.connectSelected", ["playerIds": JSONValue(strings: ids)], timeout: 600)
        await model.refreshAll()
    }
}

struct PlayerDetailView: View {
    @EnvironmentObject var model: AppModel
    let playerId: String
    @State private var draft: JSONValue = .null
    @State private var sayText = ""
    @State private var actionName = "idle"
    @State private var actionArgs: [String: String] = [:]
    @State private var lastResult: JSONValue = .null

    static let traits = ["intelligence", "pvpSkill", "buildingSkill", "survivalSkill", "exploration", "sociability", "loyalty", "riskTolerance", "leadership", "negotiation"]
    static let alignments = ["lawful good", "neutral good", "chaotic good", "lawful neutral", "true neutral", "chaotic neutral", "lawful evil", "neutral evil", "chaotic evil"]

    var profile: JSONValue { model.players.first { $0["id"].string == playerId } ?? .null }
    var status: JSONValue { model.agentStatus[playerId] ?? .null }
    var client: JSONValue { model.clientStates[playerId] ?? .null }

    var body: some View {
        Form {
            Section("Live") {
                KeyValueRow(key: "Connection", value: client["state"].string ?? "offline")
                if let h = client["health"].double { KeyValueRow(key: "Health / food", value: "\(Int(h)) / \(client["food"].text)") }
                if !client["position"].isNull {
                    KeyValueRow(key: "Position", value: "\(Int(client["position"]["x"].double ?? 0)), \(Int(client["position"]["y"].double ?? 0)), \(Int(client["position"]["z"].double ?? 0))")
                }
                KeyValueRow(key: "Doing", value: status["action"]["name"].string ?? status["mode"].text)
                if let t = status["lastDecision"]["thought"].string { Text("“\(t)”").font(.callout).italic() }
                KeyValueRow(key: "Decided by", value: "J.A.R.V.I.S. \(status["decisionsBy"]["jarvis"].int ?? 0) · rules \(status["decisionsBy"]["rules"].int ?? 0)")
                if let e = status["lastError"].string { Text(e).font(.caption).foregroundStyle(.red) }
                if let k = client["lastKick"]["reason"].string { Text("Last kick: \(k)").font(.caption).foregroundStyle(.orange) }
                HStack {
                    AsyncButton(action: { await model.call("clients.connect", ["playerId": .string(playerId)], timeout: 300) }) { Text("Connect") }
                    AsyncButton(action: { await model.call("clients.disconnect", ["playerId": .string(playerId)], timeout: 30) }) { Text("Disconnect") }
                    AsyncButton(action: { await model.call(status["paused"].bool == true ? "agents.resume" : "agents.pause", ["playerId": .string(playerId)]) }) {
                        Text(status["paused"].bool == true ? "Resume AI" : "Pause AI")
                    }
                }.buttonStyle(.bordered)
            }
            Section("Talk & act") {
                HStack {
                    TextField("Say in chat (no commands)", text: $sayText)
                    AsyncButton(action: { await model.call("agents.say", ["playerId": .string(playerId), "text": .string(sayText)]); sayText = "" }) { Image(systemName: "paperplane.fill") }
                        .disabled(sayText.isEmpty || sayText.hasPrefix("/"))
                }
                AsyncButton(action: { lastResult = await model.call("agents.think", ["playerId": .string(playerId)], timeout: 200) ?? .null }) {
                    Label("Think now", systemImage: "brain")
                }
                Picker("Action", selection: $actionName) {
                    ForEach(model.capabilities["actions"].array.compactMap { $0["name"].string }, id: \.self) { Text($0) }
                }
                let def = model.capabilities["actions"].array.first { $0["name"].string == actionName } ?? .null
                if let desc = def["desc"].string { Text(desc).font(.caption).foregroundStyle(.secondary) }
                ForEach(def["params"].array, id: \.self) { prm in
                    let n = prm["name"].string ?? ""
                    TextField("\(n) (\(prm["type"].text))\(prm["optional"].bool == true ? " optional" : "")",
                              text: Binding(get: { actionArgs[n] ?? "" }, set: { actionArgs[n] = $0 }))
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                }
                AsyncButton(action: { await runAction(def) }) { Label("Run validated action", systemImage: "play.fill") }
                if !lastResult.isNull { Text(lastResult.compactJSON).font(.caption.monospaced()).lineLimit(6) }
            }
            if !draft.isNull { profileEditor }
            Section {
                NavigationLink("Memories & relationships") { MemoryView(playerId: playerId) }
                AsyncButton(action: { await model.call("players.save", draft); await model.refreshAll() }) { Text("Save profile") }
                AsyncButton(role: .destructive, action: { await model.call("players.remove", ["id": .string(playerId)]); await model.refreshAll() }) { Text("Delete player") }
            }
        }
        .navigationTitle(profile["characterName"].text)
        .onAppear { if draft.isNull { draft = profile } }
    }

    private func str(_ k: String) -> Binding<String> {
        Binding(get: { draft[k].string ?? "" }, set: { draft = draft.merging([k: .string($0)]) })
    }

    @ViewBuilder private var profileEditor: some View {
        Section("Identity") {
            TextField("Character name (display only)", text: str("characterName"))
            TextField("Personality", text: str("personality"), axis: .vertical).lineLimit(2...5)
            TextField("Backstory", text: str("backstory"), axis: .vertical).lineLimit(2...6)
            TextField("Ambitions", text: str("ambitions"), axis: .vertical)
            Picker("Moral alignment", selection: str("moralAlignment")) { ForEach(Self.alignments, id: \.self) { Text($0) } }
            TextField("Exploration preferences", text: str("explorationPreferences"))
            TextField("Social preferences", text: str("socialPreferences"))
            TextField("Custom instructions", text: str("customPrompt"), axis: .vertical).lineLimit(2...6)
        }
        Section("Traits (0–10)") {
            ForEach(Self.traits, id: \.self) { t in
                HStack {
                    Text(t).frame(width: 120, alignment: .leading).font(.callout)
                    Slider(value: Binding(get: { draft["traits"][t].double ?? 5 }, set: { v in
                        draft = draft.merging(["traits": draft["traits"].merging([t: .number(v.rounded())])])
                    }), in: 0...10, step: 1)
                    Text(draft["traits"][t].text).monospacedDigit().frame(width: 24)
                }
            }
        }
        Section("Behaviour") {
            Stepper("Think every \(draft["reasoningIntervalSec"].int ?? 45) s", value: Binding(get: { draft["reasoningIntervalSec"].int ?? 45 }, set: { draft = draft.merging(["reasoningIntervalSec": JSONValue($0)]) }), in: 10...600, step: 5)
            VStack(alignment: .leading) {
                Text("Chattiness \(Int((draft["chatty"].double ?? 0.5) * 100))%")
                Slider(value: Binding(get: { draft["chatty"].double ?? 0.5 }, set: { draft = draft.merging(["chatty": .number($0)]) }), in: 0...1)
            }
            Toggle("Enabled", isOn: Binding(get: { draft["enabled"].bool ?? true }, set: { draft = draft.merging(["enabled": .bool($0)]) }))
        }
    }

    private func runAction(_ def: JSONValue) async {
        var args: [String: JSONValue] = [:]
        for prm in def["params"].array {
            guard let n = prm["name"].string, let raw = actionArgs[n], !raw.isEmpty else { continue }
            switch prm["type"].string {
            case "int", "number": args[n] = Double(raw).map { .number($0) } ?? .string(raw)
            case "bool": args[n] = .bool(raw == "true" || raw == "yes")
            default: args[n] = .string(raw)
            }
        }
        lastResult = await model.call("agents.runAction", ["playerId": .string(playerId), "action": ["name": .string(actionName), "args": .object(args)]], timeout: 200) ?? .null
    }
}

struct MemoryView: View {
    @EnvironmentObject var model: AppModel
    let playerId: String
    @State private var mem: JSONValue = .null

    var body: some View {
        List {
            Section("Relationships") {
                ForEach(mem["relationships"].object.sorted { $0.key < $1.key }, id: \.key) { entry in
                    let r = entry.value
                    HStack {
                        Text(entry.key).bold()
                        Spacer()
                        Text(r["status"].text).font(.caption)
                        Text("affinity \(r["affinity"].text) · trust \(r["trust"].text)").font(.caption).monospacedDigit()
                    }
                }
            }
            Section("Objectives") { ForEach(mem["objectives"].array, id: \.self) { Text($0["text"].string ?? $0.text) } }
            Section("Known places (own knowledge only)") {
                ForEach(mem["places"].array, id: \.self) { p in
                    VStack(alignment: .leading) {
                        Text(p["name"].text).bold()
                        Text("\(p["x"].text), \(p["y"].text), \(p["z"].text) · source: \(p["source"].text)").font(.caption)
                    }
                }
            }
            Section("Alliances & betrayals") {
                ForEach(mem["alliances"].array + mem["betrayals"].array, id: \.self) { Text($0.compactJSON).font(.caption) }
            }
            Section("Battles & deaths") {
                ForEach(Array(mem["battles"].array.suffix(15)) + Array(mem["deaths"].array.suffix(15)), id: \.self) { Text($0.compactJSON).font(.caption) }
            }
            Section("Memory summaries") { ForEach(mem["summaries"].array, id: \.self) { Text($0["text"].string ?? $0.text).font(.callout) } }
            Section("Recent conversations") {
                ForEach(mem["conversations"].array.suffix(30), id: \.self) { c in
                    Text("\(c["from"].text): \(c["text"].text)").font(.caption)
                }
            }
            Section {
                AsyncButton(role: .destructive, action: { await model.call("memory.reset", ["playerId": .string(playerId)]); await load() }) { Text("Erase this player's memory") }
            }
        }
        .navigationTitle("Memory")
        .task { await load() }
    }

    private func load() async { mem = await model.call("memory.get", ["playerId": .string(playerId)]) ?? .null }
}
