import SwiftUI

// MARK: Tailor studio, outfits and shop

/// Prompt-to-garment designs sewn by AI tailors on the server, saved outfits synced to AI and
/// human players, and the period shop. Garments exist only as real items on the server.
struct TailorStudioView: View {
    @EnvironmentObject var model: AppModel
    @State private var tailoring: JSONValue = .null
    @State private var designs: [JSONValue] = []
    @State private var outfits: [JSONValue] = []
    @State private var shop: JSONValue = .null
    @State private var orders: [JSONValue] = []
    @State private var prompt = ""
    @State private var tier = ""
    @State private var useModel = true
    @State private var tailor = ""
    @State private var outfitName = ""
    @State private var slotChoice: [String: String] = [:]
    @State private var syncTargets = ""
    @State private var buyer = ""
    @State private var result: String?

    private let slots = ["head", "chest", "legs", "feet"]
    var onlinePlayers: [JSONValue] { model.players.filter { model.clientStates[$0["id"].string ?? ""]?["state"].string == "spawned" } }

    /// Garment choices for one slot: shop presets ("p:<id>") and custom designs ("c:<designId>").
    private struct Choice: Hashable { let tag: String; let label: String }
    private func choices(_ slot: String) -> [Choice] {
        let presets = shop["items"].array.filter { $0["slot"].string == slot }.map { Choice(tag: "p:" + ($0["id"].string ?? ""), label: $0["name"].text) }
        let custom = designs.filter { $0["slot"].string == slot }.map { Choice(tag: "c:" + ($0["id"].string ?? ""), label: "\($0["name"].text) (custom)") }
        return presets + custom
    }

    var body: some View {
        List {
            Section {
                Text("Age: \(tailoring["age"]["name"].text)").font(.callout)
                ForEach(tailoring["tiers"].array, id: \.self) { t in
                    KeyValueRow(key: t["name"].text, value: "tool: \(t["tool"].text)")
                }
                ForEach(tailoring["locked"].array, id: \.self) { t in
                    HStack { Text(t["name"].text); Spacer(); UnavailableBadge(text: "Locked in this age") }
                }
                if let n = tailoring["note"].string { Text(n).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("Sewing in this age") }

            Section {
                TextField("Describe the garment (e.g. a deep blue wool tunic)", text: $prompt, axis: .vertical)
                Picker("Method", selection: $tier) {
                    Text("Best available").tag("")
                    ForEach(tailoring["tiers"].array, id: \.self) { t in Text(t["name"].text).tag(t["id"].string ?? "") }
                }
                Toggle("Use the local model (on this device)", isOn: $useModel)
                    .disabled(tailoring["modelReady"].bool != true)
                if tailoring["modelReady"].bool != true { Text("No model loaded: the keyword reader is used.").font(.caption).foregroundStyle(.secondary) }
                AsyncButton(action: {
                    var p: [String: JSONValue] = ["prompt": .string(prompt), "useModel": .bool(useModel)]
                    if !tier.isEmpty { p["tier"] = .string(tier) }
                    if let d = await model.call("wardrobe.design", .object(p), timeout: 120) {
                        result = d["duplicateOf"].isNull ? "Designed \(d["name"].text) (\(d["color"].text), \(d["tierName"].text))." : "Same slot and colour as an existing design: \(d["name"].text)."
                        if let n = d["modelNote"].string { result = (result ?? "") + " " + n }
                        await load()
                    }
                }) { Label("Design", systemImage: "wand.and.stars") }.disabled(prompt.trimmingCharacters(in: .whitespaces).isEmpty)
            } header: { Text("Custom design") } footer: {
                Text("Colours are planned from period dyes. The design is only a pattern until an AI tailor sews it on the server.")
            }

            Section {
                if designs.isEmpty { Text("No designs yet.").foregroundStyle(.secondary) }
                ForEach(designs, id: \.self) { d in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Circle().fill(Color(hex: d["color"].string)).frame(width: 14, height: 14)
                            Text(d["name"].text).font(.headline)
                            Spacer()
                            Text(d["slot"].text).font(.caption).foregroundStyle(.secondary)
                        }
                        Text("\(d["tierName"].text) · \(d["age"]["name"].text) · materials: \(d["materials"].object.sorted { $0.key < $1.key }.map { "\($0.value.text) \($0.key)" }.joined(separator: ", "))").font(.caption2).foregroundStyle(.secondary)
                        HStack {
                            AsyncButton(action: {
                                var p: [String: JSONValue] = ["designId": d["id"]]
                                if !tailor.isEmpty { p["playerId"] = .string(tailor) }
                                if let o = await model.call("wardrobe.sew", .object(p)) { result = "Sewing order \(o["id"].text) given to \(o["tailor"].text)." }
                                await load()
                            }) { Text("Sew") }.buttonStyle(.borderedProminent)
                            AsyncButton(role: .destructive, action: {
                                _ = await model.call("wardrobe.deleteDesign", ["id": d["id"]])
                                await load()
                            }) { Text("Delete") }.buttonStyle(.bordered)
                        }.font(.caption)
                    }
                }
                Picker("Tailor", selection: $tailor) {
                    Text("Jasper or first online").tag("")
                    ForEach(onlinePlayers, id: \.self) { p in Text(p["characterName"].text).tag(p["id"].string ?? "") }
                }
            } header: { Text("Designs") }

            Section {
                TextField("Outfit name", text: $outfitName)
                ForEach(slots, id: \.self) { s in
                    Picker(s.capitalized, selection: Binding(get: { slotChoice[s] ?? "" }, set: { slotChoice[s] = $0 })) {
                        Text("Nothing").tag("")
                        ForEach(choices(s), id: \.tag) { c in Text(c.label).tag(c.tag) }
                    }
                }
                AsyncButton(action: {
                    var slotRefs: [String: JSONValue] = [:]
                    for (s, v) in slotChoice where !v.isEmpty {
                        let id = String(v.dropFirst(2))
                        slotRefs[s] = v.hasPrefix("c:") ? ["type": "custom", "designId": .string(id)] : ["type": "preset", "id": .string(id)]
                    }
                    if await model.call("wardrobe.saveOutfit", ["name": .string(outfitName), "slots": .object(slotRefs)]) != nil {
                        outfitName = ""; slotChoice = [:]; await load()
                    }
                }) { Label("Save outfit", systemImage: "tray.and.arrow.down") }.disabled(outfitName.isEmpty)
            } header: { Text("New outfit") }

            Section {
                if outfits.isEmpty { Text("No saved outfits.").foregroundStyle(.secondary) }
                TextField("Players (comma separated; AI and human names)", text: $syncTargets).textInputAutocapitalization(.never)
                ForEach(outfits, id: \.self) { o in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(o["name"].text).font(.headline)
                        Text(slots.compactMap { s in o["slots"][s].isNull ? nil : "\(s): \(o["slots"][s]["id"].string ?? o["slots"][s]["designId"].text)" }.joined(separator: " · ")).font(.caption2).foregroundStyle(.secondary)
                        HStack {
                            AsyncButton(action: {
                                let names = syncTargets.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                                guard !names.isEmpty else { result = "Enter the players to dress."; return }
                                if let r = await model.call("wardrobe.sync", ["outfitId": o["id"], "players": JSONValue(strings: names)], timeout: 300) {
                                    result = r.object.sorted { $0.key < $1.key }.map { pair -> String in
                                        let name = pair.key, v = pair.value
                                        return v["ai"].bool == true
                                            ? "\(name): wearing \(v["worn"].array.count), missing \(v["missing"].array.map(\.text).joined(separator: ", ").ifEmpty("none"))"
                                            : "\(name): delivered \(v["delivered"].array.count), missing \(v["missing"].array.count)\(v["note"].string.map { " — " + $0 } ?? "")"
                                    }.joined(separator: "\n")
                                }
                                await load()
                            }) { Text("Sync to players") }.buttonStyle(.borderedProminent)
                            AsyncButton(role: .destructive, action: { _ = await model.call("wardrobe.deleteOutfit", ["id": o["id"]]); await load() }) { Text("Delete") }.buttonStyle(.bordered)
                        }.font(.caption)
                    }
                }
            } header: { Text("Wardrobe") } footer: {
                Text("AI players put on garments they own or are handed by another AI; missing garments become sewing orders. Humans receive garments from an AI courier in game and put them on themselves.")
            }

            Section {
                Text(shop["note"].text).font(.caption).foregroundStyle(.secondary)
                TextField("Buyer (your name or an AI player)", text: $buyer).textInputAutocapitalization(.never)
                ForEach(shop["items"].array + shop["custom"].array, id: \.self) { it in
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Circle().fill(Color(hex: it["color"].string)).frame(width: 12, height: 12)
                            Text(it["name"].text)
                            Spacer()
                            Text(it["price"].isNull ? "barter" : "\(it["price"].text) \(shop["currency"]["minor"].text)").font(.caption.monospacedDigit())
                        }
                        let stock = it["stock"].array
                        if stock.isEmpty {
                            Text("Nobody holds one: sew or craft it first.").font(.caption2).foregroundStyle(.secondary)
                        } else {
                            ForEach(stock, id: \.self) { s in
                                HStack {
                                    Text("\(s["holder"].text) has \(s["count"].text)").font(.caption2)
                                    Spacer()
                                    if let price = it["price"].int, !buyer.isEmpty {
                                        AsyncButton(action: {
                                            if let o = await model.call("wardrobe.buy", ["key": it["id"], "seller": s["holder"], "buyer": .string(buyer), "priceMinor": JSONValue(price)], timeout: 240) {
                                                result = "Order \(o["id"].text): \(o["status"].text) — \(o["history"].array.last?["note"].text ?? "")"
                                            }
                                            await load()
                                        }) { Text("Buy").font(.caption) }.buttonStyle(.bordered)
                                    }
                                }
                            }
                        }
                    }
                }
            } header: { Text("Shop (\(shop["currency"]["name"].string ?? "no coins yet"))") } footer: {
                Text("All currency is fictional. A purchase is recorded only after the server reports both the payment and the garment being picked up.")
            }

            Section("Orders") {
                ForEach(Array(orders.reversed()), id: \.self) { o in
                    VStack(alignment: .leading) {
                        Text("\(o["kind"].text): \(o["item"].string ?? o["key"].text)")
                        Text("\(o["status"].text)\(o["history"].array.last.map { " · " + $0["note"].text } ?? "")").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }

            if let result { Section { Text(result).font(.callout) } }
        }
        .navigationTitle("Tailor studio")
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        tailoring = await model.call("wardrobe.tailoring") ?? tailoring
        designs = (await model.call("wardrobe.designs"))?.array ?? designs
        outfits = (await model.call("wardrobe.outfits"))?.array ?? outfits
        shop = await model.call("wardrobe.shop") ?? shop
        orders = (await model.call("wardrobe.orders"))?.array ?? orders
    }
}

extension Color {
    /// "#rrggbb" or a number; grey when missing.
    init(hex: String?) {
        let s = (hex ?? "").trimmingCharacters(in: CharacterSet(charactersIn: "#"))
        guard let v = UInt32(s, radix: 16), s.count == 6 else { self = .gray; return }
        self = Color(red: Double((v >> 16) & 0xff) / 255, green: Double((v >> 8) & 0xff) / 255, blue: Double(v & 0xff) / 255)
    }
}

// MARK: Server tools

/// RCON for servers the user administers. The Java server itself cannot run on iPhone (iOS has no
/// Java runtime and does not allow long-running servers), so the app manages a server that runs on
/// a PC, a Mac or a host: packages come from the GitHub release.
struct ServerToolsView: View {
    @EnvironmentObject var model: AppModel
    @State private var serverId = ""
    @State private var enabled = false
    @State private var host = ""
    @State private var port = "25575"
    @State private var administrator = false
    @State private var password = ""
    @State private var command = ""
    @State private var console: [String] = []
    @State private var status: String?

    var server: JSONValue? { model.servers.first { $0["id"].string == serverId } }

    var body: some View {
        Form {
            Section {
                Picker("Server", selection: $serverId) {
                    ForEach(model.servers, id: \.self) { s in Text(s["name"].text).tag(s["id"].string ?? "") }
                }
                if server?["hosting"].string == "aternos" {
                    Text("Aternos does not offer RCON. Speed control and citizen rendering are not available there; the world runs at normal speed.").font(.caption).foregroundStyle(.orange)
                }
            }
            Section {
                Toggle("RCON enabled on this server", isOn: $enabled)
                Toggle("I administer this server", isOn: $administrator)
                TextField("RCON host (blank = server address)", text: $host).textInputAutocapitalization(.never).autocorrectionDisabled()
                TextField("RCON port", text: $port).keyboardType(.numberPad)
                SecureField("RCON password (stored in the Keychain)", text: $password)
                AsyncButton(action: {
                    var p: [String: JSONValue] = ["serverId": .string(serverId), "enabled": .bool(enabled), "administrator": .bool(administrator), "port": JSONValue(Int(port) ?? 25575)]
                    if !host.isEmpty { p["host"] = .string(host) }
                    if !password.isEmpty { p["password"] = .string(password) }
                    if let r = await model.call("rcon.configure", .object(p)) {
                        password = ""
                        status = "Saved. Password in Keychain: \(r["passwordSaved"].bool == true ? "yes" : "no")."
                        await model.refreshAll()
                    }
                }) { Label("Save RCON settings", systemImage: "lock") }.disabled(serverId.isEmpty)
                AsyncButton(action: {
                    if let r = await model.call("rcon.test", ["serverId": .string(serverId)], timeout: 20) { status = "\(r["list"].text)\n\(r["tick"].text)" }
                }) { Label("Test connection", systemImage: "bolt.horizontal") }.disabled(serverId.isEmpty)
                AsyncButton(role: .destructive, action: {
                    if await model.call("rcon.forgetPassword", ["serverId": .string(serverId)]) != nil { status = "Password removed from the Keychain." }
                }) { Label("Forget password", systemImage: "key.slash") }.disabled(serverId.isEmpty)
                if let status { Text(status).font(.caption.monospaced()).textSelection(.enabled) }
            } header: { Text("RCON") } footer: {
                Text("Set enable-rcon=true, rcon.port and rcon.password in server.properties. Keep the RCON port closed to the internet (LAN or VPN only). The password never leaves this device's Keychain except to log in to your server, and AI players have no console access.")
            }
            Section {
                HStack {
                    TextField("command (e.g. list)", text: $command).textInputAutocapitalization(.never).autocorrectionDisabled().font(.callout.monospaced())
                    AsyncButton(action: {
                        let c = command
                        guard !c.isEmpty else { return }
                        if let r = await model.call("rcon.command", ["serverId": .string(serverId), "command": .string(c)], timeout: 30) {
                            console.append("> \(c)")
                            console.append(r["output"].text.ifEmpty("(no output)"))
                            command = ""
                        }
                    }) { Image(systemName: "return") }.disabled(serverId.isEmpty)
                }
                ForEach(Array(console.enumerated().reversed()), id: \.offset) { _, line in
                    Text(line).font(.caption.monospaced()).textSelection(.enabled)
                }
            } header: { Text("Administrator console") } footer: {
                Text("Commands you type here run with your administrator rights and are written to the chronicle.")
            }
            Section {
                Text("A Minecraft Java server cannot run on iPhone: iOS has no Java runtime and suspends background apps. Run the server from the release's ZMF-OneBlockUniverse-26.4-Server.zip on a PC, Mac or host you control, then manage it here.").font(.callout)
                NavigationLink { ServersView() } label: { Label("Server profiles", systemImage: "server.rack") }
            } header: { Text("Hosting") }
        }
        .navigationTitle("Server tools")
        .onAppear {
            if serverId.isEmpty { serverId = model.settings["activeServerId"].string ?? model.servers.first?["id"].string ?? "" }
            loadServer()
        }
        .onChange(of: serverId) { _, _ in loadServer() }
    }

    private func loadServer() {
        guard let r = server?["rcon"] else { return }
        enabled = r["enabled"].bool ?? false
        administrator = r["administrator"].bool ?? false
        host = r["host"].string ?? ""
        port = String(r["port"].int ?? 25575)
    }
}

// MARK: Backups

struct BackupsView: View {
    @EnvironmentObject var model: AppModel
    @State private var backups: [JSONValue] = []
    @State private var label = ""
    @State private var restoring: JSONValue?
    @State private var confirmText = ""
    @State private var status: String?

    var body: some View {
        List {
            Section {
                TextField("Label (optional)", text: $label)
                AsyncButton(action: {
                    if let b = await model.call("backup.create", ["label": .string(label.isEmpty ? "manual" : label)]) { status = "Backup \(b["name"].text) created." }
                    label = ""
                    await load()
                }) { Label("Back up now", systemImage: "externaldrive.badge.plus") }
            } footer: { Text("Backups hold the civilization records (settings, players, seasons, families, colonies, economy, wardrobe). The Minecraft world itself is backed up on the server.") }
            Section("Backups") {
                if backups.isEmpty { Text("No backups yet.").foregroundStyle(.secondary) }
                ForEach(Array(backups.reversed()), id: \.self) { b in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(b["name"].text).font(.callout.monospaced())
                        Text("\(ByteCountFormatter.string(fromByteCount: Int64(b["bytes"].int ?? 0), countStyle: .file)) · \(b["parts"].array.count) parts").font(.caption).foregroundStyle(.secondary)
                        Button("Restore…") { confirmText = ""; restoring = b }.font(.caption)
                    }
                }
            }
            if let status { Section { Text(status).font(.callout) } }
        }
        .navigationTitle("Backups")
        .task { await load() }
        .sheet(item: Binding(get: { restoring.map(RestoreTarget.init) }, set: { if $0 == nil { restoring = nil } })) { t in
            NavigationStack {
                Form {
                    Section {
                        Text("Restoring replaces the current civilization with this backup. AI players are stopped and disconnected first, and the current state is saved as a 'before-restore' backup so it can be recovered.")
                        Text("Type the backup name to confirm:").font(.callout)
                        Text(t.name).font(.caption.monospaced()).textSelection(.enabled)
                        TextField("backup name", text: $confirmText).textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    Section {
                        AsyncButton(role: .destructive, action: {
                            if let r = await model.call("backup.restore", ["name": .string(t.name), "approve": true, "confirmName": .string(confirmText)], timeout: 120) {
                                status = "Restored \(t.name). Safety backup: \(r["safetyBackup"].text)."
                                restoring = nil
                                await model.refreshAll()
                                await load()
                            }
                        }) { Label("Restore this backup", systemImage: "arrow.counterclockwise") }.disabled(confirmText != t.name)
                    }
                }
                .navigationTitle("Restore")
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { restoring = nil } } }
            }
        }
    }

    private func load() async { backups = (await model.call("backup.list"))?.array ?? backups }
}

private struct RestoreTarget: Identifiable {
    let data: JSONValue
    var id: String { name }
    var name: String { data["name"].string ?? "" }
}

// MARK: Home runtime

/// Mode B: the ZMF Civilization Runtime on a Windows PC runs the engine and the AI players; the
/// iPhone controls it over an encrypted, paired link on the local network.
struct HomeRuntimeView: View {
    @EnvironmentObject var model: AppModel
    @State private var code = ""
    @State private var host = ""
    @State private var port = "47615"
    @State private var info: JSONValue = .null

    var body: some View {
        Form {
            Section {
                HStack { StatusDot(state: model.remoteConnected ? "online" : "offline"); Text(model.remoteState) }
                if model.remoteConnected {
                    KeyValueRow(key: "Engine", value: info["engine"].text)
                    KeyValueRow(key: "PC", value: "\(info["host"].text) · \(info["platform"].text)")
                    KeyValueRow(key: "Local model", value: info["model"]["ready"].bool == true ? "llama-server ready" : "not running")
                    if let l = info["limits"].string { Text(l).font(.caption).foregroundStyle(.secondary) }
                    Button("Disconnect") { model.disconnectRemote(forget: false) }
                    Button("Forget this PC", role: .destructive) { model.disconnectRemote(forget: true) }
                }
            } header: { Text("Status") } footer: {
                Text(model.remoteConnected ? "Every screen now controls the home runtime. Disconnect to use the engine on this iPhone." : "While not connected, ZMF uses the engine on this iPhone.")
            }
            if !model.remoteConnected {
                Section {
                    SecureField("Pairing code (ZMF1-…)", text: $code).textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField("PC address on your network (e.g. 192.168.1.20)", text: $host).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                    TextField("Port", text: $port).keyboardType(.numberPad)
                    AsyncButton(action: { await model.connectRemote(code: code, host: host, port: Int(port) ?? 47615) }) {
                        Label("Pair and connect", systemImage: "link")
                    }.disabled(code.isEmpty || host.isEmpty)
                    if !model.remoteHost.isEmpty {
                        AsyncButton(action: { await model.reconnectSavedRemote() }) { Label("Reconnect to \(model.remoteHost)", systemImage: "arrow.clockwise") }
                    }
                } header: { Text("Pair") } footer: {
                    Text("On the PC, run ZMF-CivilizationRuntime.exe; it prints the pairing code (or run it with --show-pairing). The code is stored in this iPhone's Keychain. The link is encrypted end to end with that code, and the runtime refuses anyone without it. Keep the port closed to the internet: use your home network or a VPN.")
                }
            }
        }
        .navigationTitle("Home runtime")
        .task {
            host = model.remoteHost
            port = String(model.remotePort)
            if model.remoteConnected { info = await model.call("runtime.info") ?? .null }
        }
        .onChange(of: model.remoteConnected) { _, now in
            if now { Task { info = await model.call("runtime.info") ?? .null } }
        }
    }
}
