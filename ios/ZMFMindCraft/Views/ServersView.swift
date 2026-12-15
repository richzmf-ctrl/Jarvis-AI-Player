import SwiftUI

struct ServersView: View {
    @EnvironmentObject var model: AppModel
    @State private var editing: JSONValue?

    var body: some View {
        List {
            Section {
                ForEach(model.servers, id: \.self) { s in
                    let active = model.settings["activeServerId"].string == s["id"].string
                    Button { editing = s } label: {
                        VStack(alignment: .leading, spacing: 4) {
                            HStack {
                                StatusDot(state: s["lastStatus"]["online"].bool == true ? "online" : "offline")
                                Text(s["name"].text).bold()
                                if active { Text("ACTIVE").font(.caption2.bold()).foregroundStyle(Color.zmfAccent) }
                            }
                            Text(s["address"].text + (s["port"].isNull ? "" : ":\(s["port"].text)")).font(.callout).foregroundStyle(.secondary)
                            if !s["lastStatus"].isNull {
                                Text(s["lastStatus"]["compat"]["label"].text).font(.caption)
                            }
                            if !(s["permission"]["ownerApproved"].bool ?? false) || !(s["permission"]["hostAllowsBots"].bool ?? false) {
                                Label("Owner/host permission not confirmed — players will not connect", systemImage: "exclamationmark.triangle")
                                    .font(.caption).foregroundStyle(.orange)
                            }
                        }
                    }.foregroundStyle(.primary)
                    .swipeActions {
                        Button(role: .destructive) { Task { await model.call("servers.remove", ["id": s["id"]]); await model.refreshAll() } } label: { Label("Remove", systemImage: "trash") }
                        Button { Task { await model.call("servers.select", ["id": s["id"]]); await model.refreshAll() } } label: { Label("Use", systemImage: "checkmark") }.tint(.green)
                    }
                }
            } footer: {
                Text("Java Edition servers with online-mode authentication. ZMF reads the protocol number, not the version label, to decide compatibility.")
            }
        }
        .navigationTitle("Servers")
        .toolbar { Button { editing = ["name": "", "address": ""] } label: { Image(systemName: "plus") } }
        .sheet(item: Binding(get: { editing.map(Editable.init) }, set: { editing = $0?.value })) { e in
            ServerEditor(server: e.value) { editing = nil }
        }
        .task { await model.refreshAll() }
    }
}

struct Editable: Identifiable {
    let value: JSONValue
    var id: String { value["id"].string ?? "new" }
}

struct ServerEditor: View {
    @EnvironmentObject var model: AppModel
    let server: JSONValue
    let done: () -> Void
    @State private var name = ""
    @State private var address = ""
    @State private var port = ""
    @State private var serverType = "paper"
    @State private var hosting = "self"
    @State private var rules = ""
    @State private var modNotes = ""
    @State private var ownerApproved = false
    @State private var hostAllowsBots = false
    @State private var pvpAllowed = false
    @State private var probe: JSONValue = .null
    @State private var saved: JSONValue = .null

    var body: some View {
        NavigationStack {
            Form {
                Section("Server") {
                    TextField("Name", text: $name)
                    TextField("Address (e.g. play.example.net)", text: $address).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("Port (blank = SRV / 25565)", text: $port).keyboardType(.numberPad)
                    Picker("Software", selection: $serverType) {
                        ForEach(["paper", "purpur", "spigot", "vanilla", "fabric", "neoforge", "forge", "other"], id: \.self) { Text($0) }
                    }
                    Picker("Hosting", selection: $hosting) {
                        ForEach(["self", "aternos", "exaroton", "dedicated", "other"], id: \.self) { Text($0) }
                    }
                    if let note = model.capabilities["hostingNotes"][hosting].string { Text(note).font(.caption).foregroundStyle(.secondary) }
                }
                Section {
                    Toggle("The server owner approved autonomous AI players", isOn: $ownerApproved)
                    Toggle("The hosting provider's rules allow them", isOn: $hostAllowsBots)
                    Toggle("PvP between AI players is allowed", isOn: $pvpAllowed)
                } header: { Text("Permission (required)") } footer: {
                    Text("AI players connect only when the first two are confirmed. ZMF honours kicks, bans and allowlists, never starts or keeps hosted servers awake, and uses no cheats or operator powers.")
                }
                Section("Rules & mods") {
                    TextField("Server rules the AI should follow", text: $rules, axis: .vertical).lineLimit(2...6)
                    TextField("Plugins / mods / datapacks (e.g. Lifesteal plugin)", text: $modNotes, axis: .vertical).lineLimit(1...4)
                }
                Section("Connection test") {
                    AsyncButton(action: testConnection) { Label("Save & test", systemImage: "antenna.radiowaves.left.and.right") }
                    if !probe.isNull {
                        KeyValueRow(key: "Online", value: probe["online"].text)
                        KeyValueRow(key: "Version label", value: probe["versionName"].text)
                        KeyValueRow(key: "Protocol", value: probe["protocol"].text)
                        KeyValueRow(key: "Software", value: probe["software"].text)
                        KeyValueRow(key: "Latency", value: "\(probe["latencyMs"].text) ms")
                        KeyValueRow(key: "Players", value: "\(probe["players"]["online"].text)/\(probe["players"]["max"].text)")
                        Text(probe["compat"]["label"].text).bold()
                        ForEach(probe["compat"]["details"].array, id: \.self) { Text($0.text).font(.caption) }
                        if let err = probe["error"].string { Text(err).font(.caption).foregroundStyle(.red) }
                        if probe["modded"].bool == true { Text("Server reports mods. Mod compatibility is not verified; vanilla-protocol actions only.").font(.caption).foregroundStyle(.orange) }
                    }
                }
            }
            .navigationTitle(server["id"].isNull ? "Add server" : "Edit server")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: done) }
                ToolbarItem(placement: .confirmationAction) {
                    AsyncButton(action: { if await save() != nil { done() } }) { Text("Save") }.disabled(address.isEmpty)
                }
            }
            .onAppear(perform: load)
        }
    }

    private func load() {
        name = server["name"].string ?? ""
        address = server["address"].string ?? ""
        port = server["port"].isNull ? "" : server["port"].text
        serverType = server["serverType"].string ?? "paper"
        hosting = server["hosting"].string ?? "self"
        rules = server["rules"].string ?? ""
        modNotes = server["modNotes"].string ?? ""
        ownerApproved = server["permission"]["ownerApproved"].bool ?? false
        hostAllowsBots = server["permission"]["hostAllowsBots"].bool ?? false
        pvpAllowed = server["permission"]["pvpAllowed"].bool ?? false
        probe = server["lastStatus"]
    }

    private func save() async -> JSONValue? {
        var o: [String: JSONValue] = [
            "name": .string(name.isEmpty ? address : name), "address": .string(address.trimmingCharacters(in: .whitespaces)),
            "port": Int(port).map { JSONValue($0) } ?? .null, "serverType": .string(serverType), "hosting": .string(hosting),
            "rules": .string(rules), "modNotes": .string(modNotes),
            "permission": ["ownerApproved": .bool(ownerApproved), "hostAllowsBots": .bool(hostAllowsBots), "pvpAllowed": .bool(pvpAllowed),
                           "confirmedAt": (ownerApproved && hostAllowsBots) ? server["permission"]["confirmedAt"] : .null]
        ]
        if let id = server["id"].string ?? saved["id"].string { o["id"] = .string(id) }
        guard let r = await model.call("servers.save", .object(o)) else { return nil }
        saved = r
        await model.refreshAll()
        return r
    }

    private func testConnection() async {
        guard let s = await save(), let id = s["id"].string else { return }
        probe = await model.call("servers.probe", ["id": .string(id)], timeout: 30) ?? .null
        await model.refreshAll()
    }
}
