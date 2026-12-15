import SwiftUI

// ONE BLOCK UNIVERSE (V0.3.0). Every number on these screens comes from the engine, which reads the
// server: requested speeds are shown next to measured ones, planned colonies are never drawn as
// built, and citizen counts are split into rendered (Tier A), saved records (Tier B) and head
// counts (Tier C).

func multiplierText(_ v: Double?) -> String {
    guard let v else { return "—" }
    if v == 0 { return "paused" }
    return v.rounded() == v ? "\(Int(v))×" : String(format: "%.2g×", v)
}

private func stageColor(_ s: String?) -> Color {
    switch s {
    case "settlement": return .green
    case "habitat": return .teal
    case "landed": return .orange
    case "planned": return .gray
    default: return .secondary
    }
}

/// The Universe tab: the civilization dashboard and every V0.3.0 tool.
struct UniverseControlCenterView: View {
    @EnvironmentObject var model: AppModel
    @State private var census: JSONValue = .null
    @State private var cosmosMap: [JSONValue] = []
    @State private var note: String?

    var universeSeason: JSONValue? { model.seasons.first { $0["preset"].string == "oneblock-universe-s1" } }

    var body: some View {
        List {
            Section {
                if let s = universeSeason {
                    KeyValueRow(key: "Season", value: s["name"].text)
                    KeyValueRow(key: "Status", value: s["status"].text)
                    NavigationLink { SeasonsView() } label: { Label("Launch or manage in Seasons", systemImage: "flag.checkered") }
                } else {
                    Text("No Universe season yet. Creating one adds the five founders' profiles (existing profiles and worlds are kept) and an empty draft season. Nothing is launched until you press Launch in Seasons.")
                        .font(.callout).foregroundStyle(.secondary)
                    AsyncButton(action: {
                        var p: [String: JSONValue] = [:]
                        if let sid = model.settings["activeServerId"].string { p["serverId"] = .string(sid) }
                        if await model.call("season.createOneBlockUniverseS1", .object(p)) != nil {
                            note = "Created the draft season. Choose a server and launch it from Seasons."
                            await model.refreshAll()
                        }
                    }) { Label("Create ONE BLOCK UNIVERSE — Season 1", systemImage: "sparkles") }
                }
                if let note { Text(note).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("Season") }

            Section {
                let f = census["founders"], h = census["humans"], c = census["citizens"]
                KeyValueRow(key: "Founders (AI accounts)", value: "\(f["total"].text) · \(f["online"].text) online")
                KeyValueRow(key: "Humans", value: "\(h["known"].text) known · \(h["online"].text) online")
                KeyValueRow(key: "Citizens rendered (Tier A)", value: c["tierA"].text)
                KeyValueRow(key: "Citizen records (Tier B)", value: c["tierB"].text)
                KeyValueRow(key: "Head count only (Tier C)", value: c["tierC"].text)
                KeyValueRow(key: "Households", value: census["households"].text)
                if let n = c["note"].string { Text(n).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("Civilization") }

            Section {
                let sp = model.speedState
                KeyValueRow(key: "Mode", value: sp["modes"][sp["mode"].string ?? ""]["name"].string ?? sp["mode"].text)
                KeyValueRow(key: "World requested / applied", value: "\(multiplierText(sp["requested"]["world"].double)) / \(multiplierText(sp["applied"]["world"].double))")
                KeyValueRow(key: "World measured", value: multiplierText(sp["achievedWorld"].double))
                NavigationLink { SpeedView() } label: { Label("Universal Chronos speed", systemImage: "speedometer") }
            } header: { Text("Speed") }

            Section {
                ForEach(cosmosMap.filter { $0["status"].string != "catalog" }, id: \.self) { b in
                    HStack {
                        Text(b["name"].text)
                        Spacer()
                        Text(b["colonyStage"].string.map { $0.capitalized } ?? (b["status"].string == "home" ? "Home" : b["status"].text.capitalized))
                            .font(.caption.bold()).foregroundStyle(stageColor(b["colonyStage"].string ?? b["status"].string))
                    }
                }
                NavigationLink { CosmosView() } label: { Label("Cosmos atlas & colonies", systemImage: "moon.stars") }
            } header: { Text("Universe map") } footer: {
                Text("A body shows a colony stage only after the server recorded it. Planned bodies stay grey.")
            }

            Section("Tools") {
                NavigationLink { FamilyView() } label: { Label("Families, citizens & family tree", systemImage: "figure.2.and.child.holdinghands") }
                NavigationLink { WorkModeView() } label: { Label("Build While I'm at Work", systemImage: "briefcase") }
                NavigationLink { TailorStudioView() } label: { Label("Tailor studio, outfits & shop", systemImage: "scissors") }
                NavigationLink { ServerToolsView() } label: { Label("Server tools (RCON console)", systemImage: "terminal") }
                NavigationLink { BackupsView() } label: { Label("Backups & restore", systemImage: "externaldrive.badge.timemachine") }
                NavigationLink { HomeRuntimeView() } label: {
                    HStack {
                        Label("Home runtime (Windows PC)", systemImage: "desktopcomputer")
                        Spacer()
                        StatusDot(state: model.remoteConnected ? "online" : "offline")
                    }
                }
            }
        }
        .navigationTitle("One Block Universe")
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        census = await model.call("life.census") ?? census
        cosmosMap = (await model.call("cosmos.map"))?.array ?? cosmosMap
    }
}

// MARK: Universal Chronos

struct SpeedView: View {
    @EnvironmentObject var model: AppModel
    @State private var mode = "strict"
    @State private var requested: [String: Double] = ["world": 1, "construction": 1, "ai": 1, "citizens": 1]
    @State private var humanCap = 1.0
    @State private var autoThrottle = true
    @State private var loaded = false
    @State private var sampleNote: String?

    private let subsystems = ["world", "construction", "ai", "citizens"]
    var sp: JSONValue { model.speedState }
    var multipliers: [Double] {
        let m = sp["multipliers"].array.compactMap(\.double)
        return m.isEmpty ? [0, 0.25, 0.5, 1, 2, 3, 5, 10, 20, 50, 100] : m
    }

    var body: some View {
        Form {
            Section {
                Picker("Mode", selection: $mode) {
                    Text("Strict Survival").tag("strict")
                    Text("Engineering Survival").tag("engineering")
                    Text("Civilization Fast Forward").tag("fastforward")
                }
                if let n = sp["modes"][mode]["note"].string { Text(n).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("Mode") }

            Section {
                ForEach(subsystems, id: \.self) { k in
                    Picker(k.capitalized, selection: Binding(get: { requested[k] ?? 1 }, set: { requested[k] = $0 })) {
                        ForEach(multipliers, id: \.self) { m in Text(multiplierText(m)).tag(m) }
                    }
                    if let d = sp["subsystems"][k].string { Text(d).font(.caption2).foregroundStyle(.secondary) }
                }
                Picker("While a human is online", selection: $humanCap) {
                    Text("0.25×").tag(0.25)
                    Text("0.5×").tag(0.5)
                    Text("1× (normal)").tag(1.0)
                }
                Toggle("Auto-throttle when the server can't keep up", isOn: $autoThrottle)
                AsyncButton(action: {
                    let r: JSONValue = .object(requested.mapValues { JSONValue($0) })
                    if let v = await model.call("speed.set", ["mode": .string(mode), "requested": r, "humanCap": JSONValue(humanCap), "autoThrottle": .bool(autoThrottle)]) {
                        model.speedState = v
                    }
                }) { Label("Apply requested speeds", systemImage: "play.circle") }
                AsyncButton(action: { if let v = await model.call("speed.restore") { model.speedState = v } }) {
                    Label("Restore normal speed (1×)", systemImage: "arrow.uturn.backward")
                }
            } header: { Text("Requested target rates") } footer: {
                Text(sp["honesty"].string ?? "Requested rates are targets, not guarantees.")
            }

            Section {
                ForEach(subsystems, id: \.self) { k in
                    KeyValueRow(key: k.capitalized, value: "\(multiplierText(sp["requested"][k].double)) requested · \(multiplierText(sp["applied"][k].double)) applied")
                }
                KeyValueRow(key: "World measured on the server", value: multiplierText(sp["achievedWorld"].double))
                if let t = sp["throttledTo"].double { KeyValueRow(key: "Auto-throttled to", value: multiplierText(t)) }
                KeyValueRow(key: "Humans online", value: sp["humansOnline"].array.map(\.text).joined(separator: ", ").ifEmpty("none"))
                ForEach(sp["reasons"].array.map(\.text), id: \.self) { Text($0).font(.caption).foregroundStyle(.orange) }
                if let e = sp["lastError"].string { Text(e).font(.caption).foregroundStyle(.red) }
                let m = sp["measured"]
                if !m.isNull {
                    KeyValueRow(key: "Server target rate", value: "\(m["targetRate"].text) ticks/s")
                    KeyValueRow(key: "Work per tick", value: "\(m["msPerTick"].text) ms")
                    if m["behind"].bool == true { Text("The server reports it can't keep up.").font(.caption).foregroundStyle(.orange) }
                }
                AsyncButton(action: {
                    if let v = await model.call("speed.sample") { sampleNote = "Measured \(multiplierText(v["achieved"].double))"; if let s = await model.call("speed.state") { model.speedState = s } }
                }) { Label("Measure now (/tick query)", systemImage: "gauge") }
                if let sampleNote { Text(sampleNote).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("Applied and measured") } footer: {
                Text("Needs RCON to a server you administer (Server tools). Aternos has no RCON, so the world runs at normal speed there. While a human player is online the world is held at the limit above, because Minecraft clients follow the server's tick rate. Faster speeds never create items or buildings: every placed block still comes from an inventory.")
            }
        }
        .navigationTitle("Universal Chronos")
        .task {
            if let s = await model.call("speed.state") { model.speedState = s }
            guard !loaded else { return }
            loaded = true
            mode = sp["mode"].string ?? "strict"
            for k in subsystems { requested[k] = sp["requested"][k].double ?? 1 }
            humanCap = sp["humanCap"].double ?? 1
            autoThrottle = sp["autoThrottle"].bool ?? true
        }
    }
}

extension String {
    func ifEmpty(_ s: String) -> String { isEmpty ? s : self }
}

// MARK: Cosmos

struct CosmosView: View {
    @EnvironmentObject var model: AppModel
    @State private var atlas: JSONValue = .null
    @State private var colonies: [JSONValue] = []
    @State private var newName = "Tranquility Base"
    @State private var newBody = "moon"
    @State private var checkPlayer = ""
    @State private var result: String?

    var onlinePlayers: [JSONValue] { model.players.filter { model.clientStates[$0["id"].string ?? ""]?["state"].string == "spawned" } }

    var body: some View {
        List {
            Section {
                if colonies.isEmpty { Text("No colonies yet.").foregroundStyle(.secondary) }
                ForEach(colonies, id: \.self) { c in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(c["name"].text).font(.headline)
                            Spacer()
                            Text(c["stage"].text.capitalized).font(.caption.bold()).foregroundStyle(stageColor(c["stage"].string))
                        }
                        Text("\(c["body"].text.capitalized) · landings: \(c["landed"].object.keys.sorted().joined(separator: ", ").ifEmpty("none")) · habitat: \(c["habitat"].isNull ? "not verified" : "verified by \(c["habitat"]["checkedBy"].text)")")
                            .font(.caption).foregroundStyle(.secondary)
                        HStack {
                            AsyncButton(action: {
                                if let r = await model.call("colony.checkLandings", ["colonyId": c["id"]]) { result = "Landings recorded by the server: \(r["landings"].text). Stage: \(r["colony"]["stage"].text)." }
                                await load()
                            }) { Text("Read landings") }.buttonStyle(.bordered)
                            AsyncButton(action: {
                                guard let pid = (checkPlayer.isEmpty ? onlinePlayers.first?["id"].string : checkPlayer) else { result = "An AI player must be online on the Moon."; return }
                                if let r = await model.call("colony.checkHabitat", ["colonyId": c["id"], "playerId": .string(pid)]) {
                                    result = r["advanced"].bool == true ? "Stage advanced to \(r["to"].text)." : "Not advanced: \(r["reason"].string ?? "requirements not met") (next: \(r["next"]["needs"].text))"
                                }
                                await load()
                            }) { Text("Check habitat") }.buttonStyle(.bordered)
                        }.font(.caption)
                    }
                }
                if let result { Text(result).font(.caption).foregroundStyle(.secondary) }
                if !onlinePlayers.isEmpty {
                    Picker("Inspector", selection: $checkPlayer) {
                        Text("First online").tag("")
                        ForEach(onlinePlayers, id: \.self) { p in Text(p["characterName"].text).tag(p["id"].string ?? "") }
                    }
                }
            } header: { Text("Colonies") } footer: {
                Text(atlas["stages"].array.map { "\($0["name"].text): \($0["needs"].text)" }.joined(separator: "\n"))
            }

            Section {
                TextField("Colony name", text: $newName)
                Picker("Body", selection: $newBody) {
                    ForEach(atlas["bodies"].array.filter { $0["status"].string == "accessible" }, id: \.self) { b in Text(b["name"].text).tag(b["id"].string ?? "") }
                }
                AsyncButton(action: {
                    if await model.call("colony.found", ["body": .string(newBody), "name": .string(newName)]) != nil { await load() }
                }) { Label("Plan colony", systemImage: "mappin.and.ellipse") }
            } header: { Text("Plan a colony") } footer: {
                Text("Only bodies with a playable region can host a colony. In V0.3.0 that is the Moon test region; everything else is a catalog entry.")
            }

            Section {
                ForEach(atlas["bodies"].array, id: \.self) { b in
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(b["name"].text).font(.subheadline.bold())
                            Text("class \(b["class"].text)").font(.caption2.bold()).padding(.horizontal, 5).background(Color.blue.opacity(0.2), in: Capsule())
                            Spacer()
                            Text(b["status"].text).font(.caption).foregroundStyle(b["status"].string == "accessible" ? .green : .secondary)
                        }
                        Text([b["type"].string, b["radiusKm"].double.map { "radius \(Int($0)) km" }, b["gravityMs2"].double.map { "g \($0) m/s²" }, b["meanTempC"].double.map { "mean \(Int($0)) °C" }].compactMap { $0 }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }
            } header: { Text("Atlas") } footer: {
                Text((atlas["classes"].object.sorted { $0.key < $1.key }.map { "\($0.key): \($0.value.text)" } + [atlas["note"].text]).joined(separator: "\n"))
            }

            Section("Travel") {
                ForEach(atlas["travelModes"].array, id: \.self) { t in
                    VStack(alignment: .leading) {
                        HStack {
                            Text(t["name"].text)
                            Spacer()
                            if t["available"].bool == true { Text("available").font(.caption.bold()).foregroundStyle(.green) } else { UnavailableBadge(text: "Not available in V0.3.0") }
                        }
                        Text("class \(t["class"].text) · \(t["note"].text)").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }

            Section("Sources") {
                ForEach(atlas["sources"].array, id: \.self) { s in
                    VStack(alignment: .leading) {
                        Text(s["title"].string ?? s["name"].text).font(.caption.bold())
                        if let u = s["url"].string { Text(u).font(.caption2).foregroundStyle(.secondary).textSelection(.enabled) }
                    }
                }
            }
        }
        .navigationTitle("Cosmos")
        .refreshable { await load() }
        .task { await load() }
    }

    private func load() async {
        if atlas.isNull { atlas = await model.call("cosmos.atlas") ?? .null }
        colonies = (await model.call("colony.list"))?.array ?? colonies
    }
}

// MARK: Families

struct FamilyView: View {
    @EnvironmentObject var model: AppModel
    @State private var census: JSONValue = .null
    @State private var tree: JSONValue = .null
    @State private var proposals: [JSONValue] = []
    @State private var events: [JSONValue] = []
    @State private var options: JSONValue = .null
    @State private var propName = ""
    @State private var propMembers = ""
    @State private var childName = ""
    @State private var homeX = ""
    @State private var homeY = ""
    @State private var homeZ = ""
    @State private var selectedHousehold = ""
    @State private var result: String?

    var humans: [String] {
        let fromSeason = model.activeSeason?["humans"].array.compactMap { $0.string } ?? []
        return fromSeason.isEmpty ? model.settings["humans"].array.compactMap { $0.string } : fromSeason
    }

    var body: some View {
        List {
            Section {
                let c = census["citizens"]
                KeyValueRow(key: "Founders", value: census["founders"]["total"].text)
                KeyValueRow(key: "Households", value: census["households"].text)
                KeyValueRow(key: "Tier A (rendered mannequins)", value: c["tierA"].text)
                KeyValueRow(key: "Tier B (saved records)", value: c["tierB"].text)
                KeyValueRow(key: "Tier C (head count)", value: c["tierC"].text)
                KeyValueRow(key: "Remembered", value: census["remembered"].text)
                AsyncButton(action: {
                    if let r = await model.call("life.render", timeout: 120) {
                        let list = r["citizens"].array
                        let ok = list.filter { $0["rendered"].bool == true }.count
                        let reasons = Set(list.compactMap { $0["reason"].string }).joined(separator: "; ")
                        result = "\(ok) of \(list.count) citizens confirmed in the world by the server.\(reasons.isEmpty ? "" : " Not rendered: " + reasons)"
                    }
                    await load()
                }) { Label("Render citizens near their homes", systemImage: "person.crop.square") }
            } header: { Text("Census") } footer: {
                Text("Citizens are server-side mannequins with no Minecraft account. Only Tier A citizens exist as entities; the rest are records. Children are students only and are never given dangerous work.")
            }

            Section {
                ForEach(proposals.filter { $0["status"].string == "open" }, id: \.self) { p in
                    VStack(alignment: .leading, spacing: 4) {
                        Text(p["name"].string ?? "Household").font(.headline)
                        Text("Members: \(p["members"].array.map(\.text).joined(separator: ", ")) · accepted: \(p["accepted"].array.map(\.text).joined(separator: ", ").ifEmpty("nobody yet"))").font(.caption)
                        ForEach(p["members"].array.compactMap(\.string).filter { humans.contains($0) && !p["accepted"].array.compactMap(\.string).contains($0) }, id: \.self) { h in
                            HStack {
                                Text("\(h):").font(.caption)
                                AsyncButton(action: { await answer(p, h, true) }) { Text("Accept") }.buttonStyle(.borderedProminent)
                                AsyncButton(action: { await answer(p, h, false) }) { Text("Decline") }.buttonStyle(.bordered)
                            }
                        }
                    }
                }
                TextField("Household name", text: $propName)
                TextField("Members (comma separated)", text: $propMembers).textInputAutocapitalization(.never)
                AsyncButton(action: {
                    let members = propMembers.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                    if await model.call("life.propose", ["name": .string(propName), "members": JSONValue(strings: members)]) != nil {
                        result = "Proposal sent. AI members answer for themselves in game; a household forms only when every member accepts."
                        await load()
                    }
                }) { Label("Propose household", systemImage: "house") }
            } header: { Text("Households by consent") }

            Section {
                ForEach(tree["households"].array, id: \.self) { h in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(h["name"].text).font(.headline)
                        Text("Adults: \(h["adults"].array.map(\.text).joined(separator: ", "))").font(.caption)
                        Text("Children: \(h["children"].array.map(\.text).joined(separator: ", ").ifEmpty("none"))").font(.caption)
                        Text(h["home"].isNull ? "No home set" : "Home at \(h["home"]["x"].text) \(h["home"]["y"].text) \(h["home"]["z"].text)").font(.caption).foregroundStyle(.secondary)
                    }
                }
                if !tree["households"].array.isEmpty {
                    Picker("Household", selection: $selectedHousehold) {
                        Text("Choose…").tag("")
                        ForEach(tree["households"].array, id: \.self) { h in Text(h["name"].text).tag(h["id"].string ?? "") }
                    }
                    HStack {
                        TextField("x", text: $homeX).keyboardType(.numbersAndPunctuation)
                        TextField("y", text: $homeY).keyboardType(.numbersAndPunctuation)
                        TextField("z", text: $homeZ).keyboardType(.numbersAndPunctuation)
                    }
                    AsyncButton(action: {
                        guard let x = Double(homeX), let y = Double(homeY), let z = Double(homeZ), !selectedHousehold.isEmpty else { result = "Choose a household and enter whole-number coordinates."; return }
                        if await model.call("life.setHome", ["householdId": .string(selectedHousehold), "x": JSONValue(x), "y": JSONValue(y), "z": JSONValue(z)]) != nil { await load() }
                    }) { Label("Set home", systemImage: "mappin") }
                    TextField("Child's name (optional)", text: $childName)
                    AsyncButton(action: {
                        guard !selectedHousehold.isEmpty else { result = "Choose a household."; return }
                        if let r = await model.call("life.welcome", ["householdId": .string(selectedHousehold), "name": .string(childName)]) {
                            result = "Welcomed \(r["citizen"]["name"].text). Beds seen: \(r["beds"].text). Food set aside: \(r["reservation"]["count"].text) \(r["reservation"]["item"].text)."
                            await load()
                        }
                    }) { Label("Welcome a child citizen", systemImage: "figure.and.child.holdinghands") }
                }
            } header: { Text("Households") } footer: {
                Text("Welcoming a child needs a home with a free bed (an online AI player checks the beds on the server) and a food reserve taken from real stored food.")
            }

            Section("Family tree") {
                ForEach(tree["nodes"].array, id: \.self) { n in
                    let guardians = tree["edges"].array.filter { $0["type"].string == "guardian" && $0["to"].string == n["id"].string }.map { $0["from"].text }
                    HStack {
                        VStack(alignment: .leading) {
                            Text(n["id"].text)
                            Text([n["kind"].string, n["stage"].string, n["profession"].string, n["tier"].string.map { "tier \($0)" }].compactMap { $0 }.joined(separator: " · ")).font(.caption).foregroundStyle(.secondary)
                            if !guardians.isEmpty { Text("Guardians: \(guardians.joined(separator: ", "))").font(.caption2).foregroundStyle(.secondary) }
                        }
                        Spacer()
                        StatusDot(state: n["status"].string == "active" ? "active" : "offline")
                    }
                }
            }

            Section {
                Toggle("Immortal Founders", isOn: Binding(get: { options["immortalFounders"].bool ?? true }, set: { v in Task { await setOption(["immortalFounders": .bool(v)]) } }))
                Picker("Natural lifespan (citizens)", selection: Binding(get: { options["naturalLifespanDays"].int ?? 0 }, set: { v in Task { await setOption(["naturalLifespanDays": JSONValue(v)]) } })) {
                    Text("Off").tag(0)
                    Text("120 game days").tag(120)
                    Text("365 game days").tag(365)
                    Text("1000 game days").tag(1000)
                }
                AsyncButton(action: {
                    if let ch = await model.call("life.advance") { result = "\(ch.array.count) life changes recorded." }
                    await load()
                }) { Label("Advance life stages now", systemImage: "forward") }
            } header: { Text("Options") } footer: {
                Text("Life stages follow the server's game day. With a lifespan set, an elder citizen departs peacefully and is remembered in the chronicle.")
            }

            if let result { Section { Text(result).font(.callout) } }

            Section("Recent life events") {
                ForEach(Array(events.suffix(30).reversed()), id: \.self) { e in
                    Text(e["text"].text).font(.caption)
                }
            }
        }
        .navigationTitle("Families")
        .refreshable { await load() }
        .task { await load() }
    }

    private func answer(_ p: JSONValue, _ h: String, _ accept: Bool) async {
        if let r = await model.call("life.answer", ["proposalId": p["id"], "name": .string(h), "accept": .bool(accept)]) {
            result = "Proposal is now \(r["status"].text)."
        }
        await load()
    }

    private func setOption(_ o: [String: JSONValue]) async {
        if let v = await model.call("life.options", .object(o)) { options = v }
    }

    private func load() async {
        census = await model.call("life.census") ?? census
        tree = await model.call("life.tree") ?? tree
        proposals = (await model.call("life.proposals"))?.array ?? proposals
        events = (await model.call("life.events", ["limit": 60]))?.array ?? events
        if options.isNull { options = await model.call("life.options") ?? .null }
    }
}

// MARK: Work Mode

struct WorkModeView: View {
    @EnvironmentObject var model: AppModel
    @State private var info: JSONValue = .null
    @State private var hours = 8
    @State private var runtime = "iphone"
    @State private var gatherItem = "oak_log"
    @State private var gatherCount = 64
    @State private var gather = true
    @State private var build = false
    @State private var buildTitle = "Earth tile"
    @State private var farm = true
    @State private var sew = false
    @State private var explore = false
    @State private var history: [JSONValue] = []

    var session: JSONValue { info["session"] }

    var body: some View {
        List {
            if session.isNull {
                Section {
                    Stepper("Hours: \(hours)", value: $hours, in: 1...24)
                    Picker("Runs on", selection: $runtime) {
                        Text("This iPhone").tag("iphone")
                        Text("Home runtime (Windows)").tag("windows")
                    }
                    Toggle("Gather", isOn: $gather)
                    if gather {
                        TextField("Item id", text: $gatherItem).textInputAutocapitalization(.never)
                        Stepper("Count: \(gatherCount)", value: $gatherCount, in: 1...2304, step: 16)
                    }
                    Toggle("Build project", isOn: $build)
                    if build { TextField("Project title", text: $buildTitle) }
                    Toggle("Tend farms", isOn: $farm)
                    Toggle("Finish sewing orders", isOn: $sew)
                    Toggle("Survey nearby land", isOn: $explore)
                    AsyncButton(action: {
                        var goals: [JSONValue] = []
                        if gather { goals.append(["kind": "gather", "item": .string(gatherItem), "count": JSONValue(gatherCount)]) }
                        if build { goals.append(["kind": "build", "title": .string(buildTitle)]) }
                        if farm { goals.append(["kind": "farm"]) }
                        if sew { goals.append(["kind": "sew"]) }
                        if explore { goals.append(["kind": "explore"]) }
                        _ = await model.call("work.start", ["hours": JSONValue(hours), "runtime": .string(runtime), "goals": .array(goals)])
                        await load()
                    }) { Label("Start Work Mode", systemImage: "briefcase.fill") }
                } header: { Text("BUILD WHILE I'M AT WORK") } footer: {
                    Text(runtime == "iphone"
                         ? "iOS suspends apps in the background. On iPhone, AI players only work while ZMF is open on screen (plugged in, Auto-Lock off) and during brief background time. For a full work day, use the home runtime on a Windows PC."
                         : "The Windows runtime works while the PC is awake and the runtime is open. Pair it under Home runtime.")
                }
            } else {
                Section {
                    KeyValueRow(key: "Started", value: clockTime(session["startedAt"].double))
                    KeyValueRow(key: "Planned until", value: clockTime(session["until"].double))
                    KeyValueRow(key: "Runs on", value: session["runtime"].string == "windows" ? "Home runtime" : "iPhone")
                    Text(session["limits"].text).font(.caption).foregroundStyle(.secondary)
                    NavigationLink { WorkReportView(report: model.workReport) } label: { Label("Report so far", systemImage: "doc.text") }
                    AsyncButton(action: {
                        if let r = await model.call("work.stop") { model.workReport = r }
                        await load()
                    }) { Label("Stop and write the Return Home report", systemImage: "house.fill") }
                } header: { Text("Work Mode running") }
            }
            if !model.workReport.isNull {
                Section { NavigationLink { WorkReportView(report: model.workReport) } label: { Label("Latest Return Home report", systemImage: "doc.richtext") } }
            }
            Section("History") {
                ForEach(Array(history.reversed()), id: \.self) { r in
                    NavigationLink { WorkReportView(report: r) } label: {
                        VStack(alignment: .leading) {
                            Text("\(clockTime(r["window"]["from"].double)) – \(clockTime(r["window"]["to"].double))")
                            Text("\(r["blocksPlaced"].text) blocks · \(r["jobsCompleted"].array.count) jobs · gaps \(r["coverage"]["gapMinutes"].text) min").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle("Work Mode")
        .refreshable { await load() }
        .task {
            if model.remoteConnected { runtime = "windows" }
            await load()
        }
    }

    private func load() async {
        info = await model.call("work.goals") ?? info
        if !info["session"].isNull, let r = await model.call("work.report") { model.workReport = r }
        history = (await model.call("work.history"))?.array ?? history
    }
}

struct WorkReportView: View {
    let report: JSONValue
    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Window", value: "\(clockTime(report["window"]["from"].double)) – \(clockTime(report["window"]["to"].double))")
                KeyValueRow(key: "Status", value: report["reason"].text)
                KeyValueRow(key: "Blocks placed", value: report["blocksPlaced"].text)
                KeyValueRow(key: "Covered", value: "\(report["coverage"]["totalMinutes"].text) min, of which \(report["coverage"]["gapMinutes"].text) min without data")
            } header: { Text("Return Home") } footer: { Text(report["basis"].text) }
            Section("Gaps (nothing is attributed to these)") {
                ForEach(report["coverage"]["gaps"].array, id: \.self) { g in
                    Text("\(clockTime(g["from"].double)) – \(clockTime(g["to"].double)): \(g["reason"].text)").font(.caption)
                }
            }
            Section("Jobs completed") {
                ForEach(report["jobsCompleted"].array, id: \.self) { j in
                    VStack(alignment: .leading) {
                        Text(j["title"].text)
                        Text("by \(j["by"].text)\(j["evidence"].isNull ? "" : " · verified")").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            Section("Resource changes (server inventories)") {
                ForEach(report["resources"].object.sorted { abs($0.value.double ?? 0) > abs($1.value.double ?? 0) }, id: \.key) { pair in
                    KeyValueRow(key: pair.key, value: (pair.value.double ?? 0) > 0 ? "+\(pair.value.text)" : pair.value.text)
                }
            }
            Section("Highlights") {
                ForEach(report["highlights"].array, id: \.self) { h in
                    Text("\(clockTime(h["t"].double)) · \(h["text"].text)").font(.caption)
                }
            }
            Section { Text(report["limits"].text).font(.caption).foregroundStyle(.secondary) }
        }
        .navigationTitle("Work report")
    }
}
