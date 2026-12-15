import SwiftUI

/// ONE BLOCK EARTH control center. Everything shown here comes from the engine, which reads the
/// server (phase, age, inventories, placed blocks). Planned things are labelled as planned.
struct EarthControlCenterView: View {
    @EnvironmentObject var model: AppModel
    @State private var info: JSONValue = .null
    @State private var refreshNote: String?

    var state: JSONValue { model.oneBlockState.isNull ? info["state"] : model.oneBlockState }

    var body: some View {
        List {
            Section {
                if state["phaseName"].string == nil && state["ageName"].string == nil {
                    Text("No report from the server yet. Launch a One Block Earth season, or ask an online player to request the status.").font(.callout).foregroundStyle(.secondary)
                } else {
                    KeyValueRow(key: "One Block phase", value: state["phaseName"].text)
                    KeyValueRow(key: "Blocks broken", value: state["breaks"].text)
                    KeyValueRow(key: "Civilization age", value: state["ageName"].text)
                    KeyValueRow(key: "History track", value: state["trackId"].text)
                    KeyValueRow(key: "Reported", value: "\(relativeTime(state["updatedAt"].double)) · \(state["source"].text)")
                }
                AsyncButton(action: {
                    let ok = await model.call("oneblock.refresh")
                    refreshNote = ok?.bool == true ? "Asked the server; the reply arrives in a moment." : "No AI player is online to ask the server."
                    try? await Task.sleep(nanoseconds: 1_500_000_000)
                    info = await model.call("oneblock.state") ?? info
                }) { Label("Ask the server for the current state", systemImage: "arrow.clockwise") }
                if let refreshNote { Text(refreshNote).font(.caption).foregroundStyle(.secondary) }
            } header: { Text("World") } footer: {
                Text("Phase and age are set by the ZMF datapack on the server and reported in chat; the app never advances them.")
            }
            Section("Earth") {
                NavigationLink { SeasonsView() } label: { Label("Seasons (create and launch)", systemImage: "flag.checkered") }
                NavigationLink { GlobeView() } label: { Label("Globe & regions", systemImage: "globe.europe.africa") }
                NavigationLink { MilestonesView() } label: { Label("Earth milestones", systemImage: "flag.2.crossed") }
            }
            Section("Civilization") {
                NavigationLink { AgesTimelineView() } label: { Label("Chronos Ages timeline", systemImage: "hourglass") }
                NavigationLink { CivilizationView() } label: { Label("Government & elections", systemImage: "building.columns") }
                NavigationLink { ChronicleView() } label: { Label("The Chronicle", systemImage: "book.closed") }
                NavigationLink { PopulationView() } label: { Label("Population", systemImage: "person.3.sequence") }
            }
            Section("Resources") {
                NavigationLink { EncyclopediaView() } label: { Label("InfiniteHarvest encyclopedia", systemImage: "leaf") }
                NavigationLink { FarmsView() } label: { Label("Farms", systemImage: "square.grid.3x3.fill") }
                NavigationLink { ResourcesView() } label: { Label("ResourceIQ & jobs", systemImage: "shippingbox") }
                NavigationLink { EconomyView() } label: { Label("Economy Earth", systemImage: "dollarsign.circle") }
                NavigationLink { WardrobeView() } label: { Label("Wardrobe Through Time", systemImage: "tshirt") }
                NavigationLink { TailorStudioView() } label: { Label("Tailor studio, outfits & shop", systemImage: "scissors") }
            }
        }
        .navigationTitle("Earth Control Center")
        .task { info = await model.call("oneblock.state") ?? .null }
    }
}

// MARK: Globe

private func statusColor(_ s: String) -> Color {
    switch s {
    case "verified": return .green
    case "under-construction": return .orange
    case "surveyed": return .blue
    default: return .gray
    }
}

/// Orthographic globe drawn from latitude/longitude. Region dots are coloured by build status. No
/// coastline dataset is bundled, so only the graticule is drawn.
struct GlobeView: View {
    @EnvironmentObject var model: AppModel
    @State private var data: JSONValue = .null
    @State private var lon0 = 10.0
    @State private var lat0 = 25.0
    @State private var dragStart: (Double, Double)?

    var body: some View {
        List {
            Section {
                Canvas { ctx, size in
                    let r = min(size.width, size.height) / 2 - 6
                    let c = CGPoint(x: size.width / 2, y: size.height / 2)
                    ctx.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r)), with: .color(Color(red: 0.05, green: 0.12, blue: 0.25)))
                    func project(_ lat: Double, _ lon: Double) -> CGPoint? {
                        let φ = lat * .pi / 180, λ = lon * .pi / 180, φ0 = lat0 * .pi / 180, λ0 = lon0 * .pi / 180
                        let cosc = sin(φ0) * sin(φ) + cos(φ0) * cos(φ) * cos(λ - λ0)
                        if cosc < 0 { return nil }
                        let x = cos(φ) * sin(λ - λ0)
                        let y = cos(φ0) * sin(φ) - sin(φ0) * cos(φ) * cos(λ - λ0)
                        return CGPoint(x: c.x + r * x, y: c.y - r * y)
                    }
                    var grid = Path()
                    for lat in stride(from: -60.0, through: 60.0, by: 30.0) {
                        var first = true
                        for lon in stride(from: -180.0, through: 180.0, by: 3.0) {
                            if let p = project(lat, lon) { if first { grid.move(to: p); first = false } else { grid.addLine(to: p) } } else { first = true }
                        }
                    }
                    for lon in stride(from: -180.0, to: 180.0, by: 30.0) {
                        var first = true
                        for lat in stride(from: -90.0, through: 90.0, by: 3.0) {
                            if let p = project(lat, lon) { if first { grid.move(to: p); first = false } else { grid.addLine(to: p) } } else { first = true }
                        }
                    }
                    ctx.stroke(grid, with: .color(.white.opacity(0.18)), lineWidth: 0.6)
                    for reg in data["regions"].array {
                        guard let lat = reg["lat"].double, let lon = reg["lon"].double, let p = project(lat, lon) else { continue }
                        ctx.fill(Path(ellipseIn: CGRect(x: p.x - 5, y: p.y - 5, width: 10, height: 10)), with: .color(statusColor(reg["status"].string ?? "planned")))
                    }
                }
                .frame(height: 300)
                .gesture(DragGesture().onChanged { g in
                    if dragStart == nil { dragStart = (lon0, lat0) }
                    lon0 = (dragStart!.0 - Double(g.translation.width) / 2).truncatingRemainder(dividingBy: 360)
                    lat0 = max(-80, min(80, dragStart!.1 + Double(g.translation.height) / 2))
                }.onEnded { _ in dragStart = nil })
                HStack(spacing: 12) {
                    ForEach(["planned", "surveyed", "under-construction", "verified"], id: \.self) { s in
                        HStack(spacing: 4) { Circle().fill(statusColor(s)).frame(width: 8, height: 8); Text(s).font(.caption2) }
                    }
                }
            } footer: {
                Text("Drag to turn the globe. Status comes from the build ledger: “verified” means players placed the blocks from their inventories and the world shows them.")
            }
            Section("Regions") {
                ForEach(data["regions"].array, id: \.self) { reg in
                    NavigationLink { RegionDetailView(region: reg) } label: {
                        HStack {
                            Circle().fill(statusColor(reg["status"].string ?? "planned")).frame(width: 9, height: 9)
                            VStack(alignment: .leading) {
                                Text(reg["name"].text).bold()
                                Text("\(reg["status"].text) · \(Int((reg["fraction"].double ?? 0) * 100))% verified · \(reg["tiles"].text) tiles").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            Section("Construction mode") {
                ForEach(data["modes"].object.keys.sorted(), id: \.self) { k in
                    let m = data["modes"][k]
                    HStack {
                        VStack(alignment: .leading) { Text(m["name"].text); Text(m["text"].text).font(.caption).foregroundStyle(.secondary) }
                        Spacer()
                        if m["available"].bool != true { UnavailableBadge(text: "Not available in V0.3.0") }
                    }
                }
                KeyValueRow(key: "Placement", value: data["placement"].string == "true" ? "True positions (1 block = 1 m from 0°, 0°)" : "Atlas near spawn (distances between regions not true)")
            }
            Section("Data") { Text(data["attribution"].text).font(.caption2).foregroundStyle(.secondary) }
        }
        .navigationTitle("Globe")
        .task { data = await model.call("earth.regions") ?? .null }
    }
}

struct RegionDetailView: View {
    @EnvironmentObject var model: AppModel
    let initial: JSONValue
    @State private var live: JSONValue = .null
    @State private var bp: JSONValue = .null
    @State private var tx = 0
    @State private var tz = 0
    @State private var plan: JSONValue = .null
    @State private var builder: String?
    @State private var result: JSONValue = .null
    @State private var verifyNote: String?

    init(region: JSONValue) { initial = region }
    var region: JSONValue { live.isNull ? initial : live }
    var id: String { initial["id"].string ?? "" }

    func reload() async {
        if let all = await model.call("earth.regions"), let r = all["regions"].array.first(where: { $0["id"].string == id }) { live = r }
    }

    var body: some View {
        List {
            Section {
                if !bp.isNull { HeightmapPreview(bp: bp).frame(height: 260) }
                KeyValueRow(key: "Anchor", value: String(format: "%.4f°, %.4f°", region["lat"].double ?? 0, region["lon"].double ?? 0))
                KeyValueRow(key: "World position", value: "x \(region["world"]["x"].text), z \(region["world"]["z"].text)")
                KeyValueRow(key: "Elevation", value: "\(bp["elevation"]["minM"].text)–\(bp["elevation"]["maxM"].text) m (source \(bp["elevation"]["metresPerPixel"].text) m/pixel)")
                KeyValueRow(key: "Distortion at corner", value: String(format: "%.1e", bp["distortionAtCorner"].double ?? 0))
                Text(bp["water"].text).font(.caption).foregroundStyle(.secondary)
                if !bp["landmarks"].array.isEmpty { Text("Landmark sites: " + bp["landmarks"].array.map(\.text).joined(separator: ", ")).font(.caption) }
            } header: { Text(region["name"].text) }
            Section {
                KeyValueRow(key: "Status", value: region["status"].text)
                KeyValueRow(key: "Verified blocks", value: "\(region["verified"].text) of \(region["planned"].text)")
                if let verifyNote { Text(verifyNote).font(.caption).foregroundStyle(.secondary) }
                AsyncButton(action: { await model.call("earth.survey", ["id": .string(id)]); await reload() }) { Label("Mark as surveyed", systemImage: "scope") }
            } header: { Text("Progress") }
            Section {
                Stepper("Tile x: \(tx)", value: $tx, in: 0...7)
                Stepper("Tile z: \(tz)", value: $tz, in: 0...7)
                AsyncButton(action: { plan = await model.call("earth.planTile", ["id": .string(id), "tx": JSONValue(tx), "tz": JSONValue(tz), "playerId": JSONValue(builder)]) ?? .null }) { Label("Plan this tile", systemImage: "list.bullet.clipboard") }
                if !plan.isNull {
                    KeyValueRow(key: "Blocks", value: plan["blocks"].text)
                    ForEach(plan["materials"].object.keys.sorted(), id: \.self) { k in KeyValueRow(key: k.replacingOccurrences(of: "minecraft:", with: ""), value: plan["materials"][k].text) }
                    ForEach(plan["shortages"].array, id: \.self) { s in Text("Short: \(s["missing"].text) \(s["item"].text)").font(.caption).foregroundStyle(.orange) }
                    if !(plan["note"].string ?? "").isEmpty { Text(plan["note"].text).font(.caption).foregroundStyle(.secondary) }
                }
                Picker("Builder", selection: $builder) {
                    Text("Choose a player").tag(String?.none)
                    ForEach(model.players, id: \.self) { p in Text(p["characterName"].text).tag(p["id"].string) }
                }
                AsyncButton(action: {
                    guard let builder else { model.errorMessage = "Choose an online AI player to build."; return }
                    result = await model.call("earth.buildTile", ["id": .string(id), "tx": JSONValue(tx), "tz": JSONValue(tz), "playerId": .string(builder)], timeout: 3600) ?? .null
                    await reload()
                }) { Label("Build this tile in survival", systemImage: "hammer") }
                if !result.isNull {
                    KeyValueRow(key: "Placed", value: result["placed"].text)
                    KeyValueRow(key: "Finished", value: result["done"].text)
                    if let r = result["stopReason"].string { Text("Stopped: \(r)").font(.caption).foregroundStyle(.orange) }
                }
            } header: { Text("Strict survival construction") } footer: {
                Text("The builder places blocks from its own inventory; missing materials stop the build and become jobs. Nothing is placed by commands.")
            }
            Section("Data") { Text(bp["attribution"].text).font(.caption2).foregroundStyle(.secondary) }
        }
        .navigationTitle(region["name"].text)
        .task { bp = await model.call("earth.blueprint", ["id": .string(id), "step": 2]) ?? .null }
        .toolbar {
            AsyncButton(action: {
                guard let f = await model.call("earth.verify", ["playerId": JSONValue(builder)]) else { return }
                await reload()
                verifyNote = "Checked against the world: \(f["verified"].text) blocks present, \(f["missing"].text) missing (unloaded chunks are left as they were)."
            }) { Label("Verify", systemImage: "checkmark.shield") }
        }
    }
}

/// Top-down preview of a region blueprint: heights shaded, water blue, rock grey, sand yellow.
struct HeightmapPreview: View {
    let bp: JSONValue
    var body: some View {
        Canvas { ctx, size in
            let s = bp["samples"].array
            let n = (bp["size"].int ?? 128) / max(1, bp["step"].int ?? 1)
            guard n > 0, s.count >= 2 * n * n else { return }
            let ys = stride(from: 0, to: s.count, by: 2).compactMap { s[$0].double }
            let lo = ys.min() ?? 0, hi = max((ys.max() ?? 1), lo + 1)
            let cw = size.width / CGFloat(n), ch = size.height / CGFloat(n)
            let palette = bp["palette"].array.map { $0.string ?? "" }
            for j in 0..<n {
                for i in 0..<n {
                    let k = (j * n + i) * 2
                    let h = (s[k].double ?? lo) - lo
                    let t = h / (hi - lo)
                    let idx = s[k + 1].int ?? 0
                    let block = idx >= 0 && idx < palette.count ? palette[idx] : ""
                    let col: Color
                    if block.contains("water") { col = Color(red: 0.15, green: 0.35, blue: 0.75) }
                    else if block.contains("sand") { col = Color(red: 0.85, green: 0.8, blue: 0.55) }
                    else if block.contains("stone") || block.contains("gravel") { col = Color(white: 0.45 + 0.4 * t) }
                    else { col = Color(red: 0.2 + 0.4 * t, green: 0.45 + 0.35 * t, blue: 0.2 + 0.2 * t) }
                    ctx.fill(Path(CGRect(x: CGFloat(i) * cw, y: CGFloat(j) * ch, width: cw + 0.5, height: ch + 0.5)), with: .color(col))
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 8))
    }
}

struct MilestonesView: View {
    @EnvironmentObject var model: AppModel
    @State private var ms: [JSONValue] = []
    var body: some View {
        List(ms, id: \.self) { m in
            HStack(alignment: .top) {
                Image(systemName: m["reached"].bool == true ? "checkmark.seal.fill" : "circle").foregroundStyle(m["reached"].bool == true ? .green : .secondary)
                VStack(alignment: .leading) {
                    Text("\(m["id"].text). \(m["name"].text)").bold()
                    Text(m["text"].text).font(.caption).foregroundStyle(.secondary)
                    Text("Current: \(m["value"].text)").font(.caption2)
                }
            }
        }
        .navigationTitle("Earth milestones")
        .task { ms = (await model.call("earth.milestones"))?.array ?? [] }
    }
}

// MARK: Ages, civilization, chronicle, population

struct AgesTimelineView: View {
    @EnvironmentObject var model: AppModel
    @State private var data: JSONValue = .null
    var body: some View {
        List {
            ForEach(data["tracks"].array, id: \.self) { t in
                Section(t["name"].text) {
                    ForEach(t["ages"].array, id: \.self) { aid in
                        if let a = data["ages"].array.first(where: { $0["id"] == aid }) {
                            NavigationLink { AgeDetailView(age: a) } label: {
                                HStack {
                                    if data["current"]["age"] == aid { Image(systemName: "location.fill").foregroundStyle(Color.zmfAccent) }
                                    VStack(alignment: .leading) {
                                        Text(a["name"].text).bold()
                                        Text(dateText(a["dates"])).font(.caption).foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Section { Text("Ages advance on the server when the milestones are met in play. Dates after December 2026 do not exist in this timeline; alternate-history content is off unless enabled.").font(.caption).foregroundStyle(.secondary) }
        }
        .navigationTitle("Chronos Ages")
        .task { data = await model.call("ages.timeline") ?? .null }
    }
}

func dateText(_ d: JSONValue) -> String {
    func y(_ v: JSONValue) -> String { guard let n = v.int else { return "undated" }; return n < 0 ? "\(-n) BCE" : "\(n) CE" }
    if d["start"].isNull && d["end"].isNull { return d["note"].string ?? "undated" }
    return "\(y(d["start"])) – \(y(d["end"])) · \(d["precision"].text)"
}

struct AgeDetailView: View {
    let age: JSONValue
    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Dates", value: dateText(age["dates"]))
                if let n = age["dates"]["note"].string { Text(n).font(.caption).foregroundStyle(.secondary) }
                KeyValueRow(key: "Region", value: age["region"].text)
                KeyValueRow(key: "Layer", value: age["layer"].text)
                if !age["labels"].array.isEmpty { Text(age["labels"].array.map(\.text).joined(separator: " · ")).font(.caption).foregroundStyle(.orange) }
            }
            Section("Milestones to advance") {
                ForEach(age["milestones"].array, id: \.self) { m in KeyValueRow(key: m["label"].text, value: "≥ \(m["min"].text)") }
            }
            Section("Events") {
                ForEach(age["events"].array, id: \.self) { e in
                    VStack(alignment: .leading) { Text(e["name"].text); Text("\(e["when"].text) · \(e["certainty"].text)").font(.caption).foregroundStyle(.secondary) }
                }
            }
            Section("Sources") { ForEach(age["sources"].array, id: \.self) { Text($0.text).font(.caption) } }
        }
        .navigationTitle(age["name"].text)
    }
}

struct CivilizationView: View {
    @EnvironmentObject var model: AppModel
    @State private var v: JSONValue = .null
    @State private var candidates = ""
    @State private var office = "leader"
    @State private var law = ""

    var body: some View {
        List {
            Section("Government") {
                KeyValueRow(key: "Form", value: v["government"]["name"].text)
                ForEach(v["offices"].object.keys.sorted(), id: \.self) { k in KeyValueRow(key: k, value: v["offices"][k].text) }
                Menu("Change government") {
                    ForEach(v["governments"].array, id: \.self) { g in
                        Button(g["name"].text) { Task { await model.call("society.setGovernment", ["id": g["id"]]); await load() } }
                    }
                }
            }
            Section("Citizens & professions") {
                ForEach(v["citizens"].array, id: \.self) { c in
                    let name = c["name"].string ?? ""
                    KeyValueRow(key: name + (c["human"].bool == true ? " (human)" : ""), value: v["professions"][name].object.map { "\($0.key) \($0.value.text)" }.sorted().joined(separator: ", "))
                }
            }
            Section {
                ForEach(v["elections"].array, id: \.self) { e in
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(e["office"].text): \(e["candidates"].array.map(\.text).joined(separator: ", "))").bold()
                        Text("\(e["status"].text) · \(e["ballots"].object.count) ballots · \(e["method"].text)").font(.caption).foregroundStyle(.secondary)
                        if let w = e["result"]["winner"].string { Text("Winner: \(w)").font(.caption).foregroundStyle(.green) }
                        if e["status"].string == "open" {
                            HStack {
                                ForEach(e["candidates"].array, id: \.self) { c in
                                    Button("Vote \(c.text)") { Task { await model.call("society.vote", ["electionId": e["id"], "choice": c]); await load() } }.buttonStyle(.bordered)
                                }
                            }
                            Button("Close and count") { Task { await model.call("society.closeElection", ["electionId": e["id"]]); await load() } }
                        }
                    }
                }
                TextField("Office", text: $office)
                TextField("Candidates (comma separated)", text: $candidates)
                AsyncButton(action: {
                    let list = candidates.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
                    await model.call("society.callElection", ["office": .string(office), "candidates": JSONValue(strings: list)])
                    await load()
                }) { Label("Call an election", systemImage: "checkmark.rectangle.stack") }
            } header: { Text("Elections") } footer: {
                Text("AI players vote through their own decisions; your vote is cast as your human player. Results are counted from ballots only.")
            }
            Section {
                ForEach(v["laws"].array, id: \.self) { l in KeyValueRow(key: l["text"].text, value: l["status"].text) }
                TextField("Propose a law", text: $law)
                AsyncButton(action: {
                    if let r = await model.call("society.proposeLaw", ["text": .string(law)]), r["ok"].bool == false { model.errorMessage = r["reason"].text }
                    law = ""; await load()
                }) { Label("Propose", systemImage: "scroll") }
            } header: { Text("Laws") } footer: { Text("Laws that re-enact historical atrocities are refused.") }
        }
        .navigationTitle("Civilization")
        .task { await load() }
    }
    func load() async { v = await model.call("society.view") ?? v }
}

struct ChronicleView: View {
    @EnvironmentObject var model: AppModel
    @State private var entries: [JSONValue] = []
    @State private var snaps: [JSONValue] = []
    var body: some View {
        List {
            Section("Entries") {
                if entries.isEmpty { Text("Nothing recorded yet.").foregroundStyle(.secondary) }
                ForEach(entries.reversed(), id: \.self) { e in
                    VStack(alignment: .leading) {
                        Text(e["text"].text)
                        Text("\(clockTime(e["t"].double)) · \(e["type"].text) · \(e["source"].text)").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
            Section("Snapshots (stored as changes)") {
                ForEach(snaps, id: \.self) { s in KeyValueRow(key: "#\(s["i"].text) \(s["label"].text)", value: "\(relativeTime(s["t"].double)) · \(s["size"].text) bytes") }
            }
        }
        .navigationTitle("The Chronicle")
        .task {
            entries = (await model.call("chronicle.list", ["limit": 300]))?.array ?? []
            snaps = (await model.call("chronicle.timeline"))?.array ?? []
        }
    }
}

struct PopulationView: View {
    @EnvironmentObject var model: AppModel
    @State private var p: JSONValue = .null
    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Verified Microsoft accounts", value: p["activeAccounts"].text)
                KeyValueRow(key: "AI players online", value: p["online"].text)
                KeyValueRow(key: "Max on this device", value: p["maxClients"].text)
            }
            Section("Phases") {
                ForEach(p["phases"].array, id: \.self) { ph in
                    HStack {
                        VStack(alignment: .leading) { Text("\(ph["id"].text.capitalized): \(ph["players"].text) players").bold(); Text(ph["unlock"].text).font(.caption).foregroundStyle(.secondary) }
                        Spacer()
                        if (ph["players"].int ?? 0) > (p["activeAccounts"].int ?? 0) { Text("needs \((ph["players"].int ?? 0) - (p["activeAccounts"].int ?? 0)) more accounts").font(.caption2).foregroundStyle(.orange) }
                    }
                }
            }
            Section { Text(p["note"].text).font(.caption); Text(p["phoneNote"].text).font(.caption).foregroundStyle(.secondary) }
        }
        .navigationTitle("Population")
        .task { p = await model.call("population.plan") ?? .null }
    }
}

// MARK: Resources

struct EncyclopediaView: View {
    @EnvironmentObject var model: AppModel
    @State private var summary: JSONValue = .null
    @State private var q = ""
    @State private var status = ""
    @State private var items: [JSONValue] = []

    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Obtainable in survival", value: summary["counts"]["obtainable"].text)
                KeyValueRow(key: "Unreachable in this preset", value: summary["counts"]["unreachable"].text)
                KeyValueRow(key: "Creative-only", value: summary["counts"]["creativeOnly"].text)
                KeyValueRow(key: "Phase deadlocks", value: summary["progression"].array.isEmpty ? "none" : "\(summary["progression"].array.count)")
            } header: { Text("InfiniteHarvest") } footer: { Text("Computed from the official 26.4 recipe and loot data and the One Block phase table.") }
            Section("By phase") {
                ForEach(summary["byPhase"].array, id: \.self) { p in KeyValueRow(key: p["phase"].text, value: "+\(p["added"].text) → \(p["total"].text)") }
            }
            Section("Items") {
                Picker("Show", selection: $status) {
                    Text("All").tag(""); Text("Obtainable").tag("obtainable"); Text("Unreachable").tag("unreachable"); Text("Creative-only").tag("creative-only")
                }.pickerStyle(.segmented)
                TextField("Search items", text: $q).textInputAutocapitalization(.never).onSubmit { Task { await search() } }
                ForEach(items, id: \.self) { it in
                    NavigationLink { ItemEntryView(item: it["id"].string ?? "") } label: {
                        VStack(alignment: .leading) {
                            Text(it["name"].text)
                            Text("\(it["status"].text)\(it["firstPhase"].string.map { " · from \($0)" } ?? "")\(it["renewable"].bool == true ? " · renewable" : "")").font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle("Encyclopedia")
        .onChange(of: status) { Task { await search() } }
        .task { summary = await model.call("harvest.summary", timeout: 120) ?? .null; await search() }
    }
    func search() async { items = (await model.call("harvest.items", ["q": .string(q), "status": .string(status), "limit": 150]))?.array ?? [] }
}

struct ItemEntryView: View {
    @EnvironmentObject var model: AppModel
    let item: String
    @State private var e: JSONValue = .null
    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Status", value: e["status"].text)
                KeyValueRow(key: "Renewable here", value: e["renewable"].text)
                if !e["oneBlockPhases"].array.isEmpty { KeyValueRow(key: "One Block phases", value: e["oneBlockPhases"].array.map(\.text).joined(separator: ", ")) }
            }
            Section("How to get it") { HowToRows(node: e["howTo"], depth: 0) }
            Section("Sources") {
                ForEach(e["sources"].array, id: \.self) { s in
                    Text(sourceText(s)).font(.callout)
                }
            }
            if !e["uses"].array.isEmpty { Section("Used to make") { Text(e["uses"].array.map(\.text).joined(separator: ", ")).font(.caption) } }
        }
        .navigationTitle(e["name"].string ?? item)
        .task { e = await model.call("harvest.entry", ["item": .string(item)]) ?? .null }
    }
    func sourceText(_ s: JSONValue) -> String {
        switch s["kind"].string ?? "" {
        case "block": return "Break \(s["block"].text)" + (s["cond"].string.map { " (needs \($0.replacingOccurrences(of: "_", with: " ")))" } ?? "")
        case "mob": return "Dropped by \(s["mob"].text)"
        case "recipe": return "\(s["station"].text): " + s["inputs"].array.map { "\($0["n"].text)× \($0["any"].array.prefix(2).map(\.text).joined(separator: "/"))" }.joined(separator: " + ")
        default: return "\(s["kind"].text): \(s["note"].string ?? s["process"].text)"
        }
    }
}

struct HowToRows: View {
    let node: JSONValue
    let depth: Int
    var body: some View {
        if !node.isNull {
            VStack(alignment: .leading, spacing: 2) {
                Text(String(repeating: "  ", count: depth) + "• \(node["item"].text) — \(node["via"]["kind"].text)\(node["via"]["block"].string.map { " \($0)" } ?? "")\(node["via"]["mob"].string.map { " \($0)" } ?? "")")
                    .font(.caption.monospaced())
                if depth < 6 { ForEach(node["needs"].array, id: \.self) { HowToRows(node: $0, depth: depth + 1) } }
            }
        }
    }
}

struct FarmsView: View {
    @EnvironmentObject var model: AppModel
    @State private var designs: JSONValue = .null
    @State private var built: [JSONValue] = []
    var body: some View {
        List {
            Section("Built farms") {
                if built.isEmpty { Text("No farms built yet.").foregroundStyle(.secondary) }
                ForEach(built, id: \.self) { f in
                    HStack {
                        StatusDot(state: f["operational"].bool == true ? "ok" : "draft")
                        VStack(alignment: .leading) { Text(f["design"].text).bold(); Text("\(f["status"].text) · by \(f["builtBy"].text)").font(.caption).foregroundStyle(.secondary) }
                    }
                }
            }
            Section {
                ForEach(designs["farms"].array, id: \.self) { f in
                    NavigationLink { FarmDesignView(farm: f) } label: {
                        VStack(alignment: .leading) { Text(f["name"].text).bold(); Text(f["status"].text).font(.caption).foregroundStyle(f["status"].string == "verified-26.4" ? .green : .secondary) }
                    }
                }
            } header: { Text("Designs") } footer: { Text(designs["note"].text) }
            Section("Catalog (described only)") {
                ForEach(designs["catalog"].array, id: \.self) { c in HStack { Text(c["name"].text); Spacer(); UnavailableBadge(text: "Not built in V0.3.0") } }
            }
        }
        .navigationTitle("Farms")
        .task { designs = await model.call("farms.designs") ?? .null; built = (await model.call("farms.list"))?.array ?? [] }
    }
}

struct FarmDesignView: View {
    @EnvironmentObject var model: AppModel
    let farm: JSONValue
    @State private var x = 3
    @State private var y = 101
    @State private var z = 0
    @State private var plan: JSONValue = .null
    @State private var builder: String?
    @State private var result: JSONValue = .null
    var body: some View {
        List {
            Section {
                Text(farm["output"]["basis"].text).font(.caption)
                KeyValueRow(key: "Estimated output", value: "\(farm["output"]["perHour"].text)/hour (estimate)")
                KeyValueRow(key: "Space", value: farm["space"].text)
                ForEach(farm["steps"].array, id: \.self) { Text("• " + $0.text).font(.caption) }
            } header: { Text(farm["status"].text) }
            Section("Plan at a position") {
                Stepper("x \(x)", value: $x, in: -512...512); Stepper("y \(y)", value: $y, in: -64...319); Stepper("z \(z)", value: $z, in: -512...512)
                AsyncButton(action: { plan = await model.call("farms.plan", ["design": farm["id"], "x": JSONValue(x), "y": JSONValue(y), "z": JSONValue(z), "playerId": JSONValue(builder)]) ?? .null }) { Label("Check materials and support", systemImage: "checklist") }
                if !plan.isNull {
                    ForEach(plan["materials"].object.keys.sorted(), id: \.self) { k in KeyValueRow(key: k.replacingOccurrences(of: "minecraft:", with: ""), value: plan["materials"][k].text) }
                    KeyValueRow(key: "Unsupported blocks", value: plan["unsupported"].text)
                    Text(plan["checkedAgainst"].text).font(.caption).foregroundStyle(.secondary)
                }
            }
            Section {
                Picker("Builder", selection: $builder) {
                    Text("Choose a player").tag(String?.none)
                    ForEach(model.players, id: \.self) { p in Text(p["characterName"].text).tag(p["id"].string) }
                }
                AsyncButton(action: {
                    guard let builder else { model.errorMessage = "Choose an online AI player."; return }
                    result = await model.call("farms.build", ["playerId": .string(builder), "design": farm["id"], "x": JSONValue(x), "y": JSONValue(y), "z": JSONValue(z)], timeout: 1800) ?? .null
                }) { Label("Build from the player's inventory", systemImage: "hammer") }
                if !result.isNull { KeyValueRow(key: "Result", value: result["ok"].bool == true ? "finished (production shown under Built farms)" : "not finished"); Text(result["output"].text).font(.caption).foregroundStyle(.secondary) }
            } footer: { Text("The farm counts as operational only after the server shows it producing.") }
        }
        .navigationTitle(farm["name"].text)
    }
}

struct ResourcesView: View {
    @EnvironmentObject var model: AppModel
    @State private var ledger: JSONValue = .null
    @State private var jobs: [JSONValue] = []
    @State private var assign: [JSONValue] = []
    @State private var item = ""
    @State private var count = 16
    @State private var resolve: JSONValue = .null
    var body: some View {
        List {
            Section {
                ForEach(ledger["totals"].object.sorted { $0.value.double ?? 0 > $1.value.double ?? 0 }.prefix(60), id: \.key) { e in KeyValueRow(key: e.key, value: e.value.text) }
            } header: { Text("Team stock") } footer: { Text(ledger["basis"].text) }
            Section("Holders") { ForEach(ledger["holders"].array, id: \.self) { h in KeyValueRow(key: "\(h["name"].text) (\(h["kind"].text))", value: "\(h["items"].text) kinds · \(relativeTime(h["observedAt"].double))") } }
            Section("Reservations") { ForEach(ledger["reservations"].array, id: \.self) { r in KeyValueRow(key: "\(r["count"].text) \(r["item"].text) for \(r["by"].text)", value: r["status"].text) } }
            Section("Forecast (observed rates)") {
                ForEach(ledger["forecast"].array.filter { ($0["perHour"].double ?? 0) != 0 }.prefix(20), id: \.self) { f in KeyValueRow(key: f["item"].text, value: "\(f["perHour"].text)/h · stock \(f["stock"].text)") }
            }
            Section("Missing-resource check") {
                TextField("Item id (e.g. iron_ingot)", text: $item).textInputAutocapitalization(.never)
                Stepper("Count \(count)", value: $count, in: 1...512)
                AsyncButton(action: { resolve = await model.call("resources.resolve", ["item": .string(item), "count": JSONValue(count), "requester": "Zachary"], timeout: 120) ?? .null }) { Label("Find a way to get it", systemImage: "magnifyingglass") }
                ForEach(resolve["steps"].array, id: \.self) { s in Text("\(s["step"].text). \(s["check"].text)\(s["found"].isNull ? "" : ": \(s["found"].text)")\(s["reason"].string.map { " — \($0)" } ?? "")").font(.caption) }
                if !resolve.isNull { Text(resolve["resolved"].bool == true ? "Way found: \(resolve["by"].text)" : "Blocked").bold() }
            }
            Section("Job board") {
                ForEach(jobs, id: \.self) { j in KeyValueRow(key: "\(j["id"].text): \(j["title"].text)", value: "\(j["status"].text)\(j["claimedBy"].string.map { " · \($0)" } ?? "")") }
                AsyncButton(action: { assign = (await model.call("jobs.assign"))?.array ?? [] }) { Label("Suggest assignments", systemImage: "person.crop.circle.badge.checkmark") }
                ForEach(assign, id: \.self) { a in Text("\(a["job"].text) → \(a["player"].text)").font(.caption) }
            }
        }
        .navigationTitle("ResourceIQ")
        .refreshable { await load() }
        .task { await load() }
    }
    func load() async { ledger = await model.call("resources.ledger") ?? ledger; jobs = (await model.call("jobs.list", [:]))?.array ?? jobs }
}

struct EconomyView: View {
    @EnvironmentObject var model: AppModel
    @State private var v: JSONValue = .null
    var body: some View {
        List {
            Section {
                ForEach(v["currencies"].array.filter { ($0["supplyMinor"].int ?? 0) > 0 }, id: \.self) { c in KeyValueRow(key: c["name"].text, value: c["supplyText"].text) }
                if v["currencies"].array.allSatisfy({ ($0["supplyMinor"].int ?? 0) == 0 }) { Text("No coins seen in any observed inventory yet.").foregroundStyle(.secondary) }
            } header: { Text("Money in circulation") } footer: { Text(v["note"].text) }
            Section("Balances") {
                ForEach(v["balances"].object.keys.sorted(), id: \.self) { h in KeyValueRow(key: h, value: v["balances"][h].object.map { "\($0.key): \($0.value.text)" }.joined(separator: ", ")) }
            }
            Section("Conservation alerts") {
                if model.economyAnomalies.isEmpty { Text("None").foregroundStyle(.secondary) }
                ForEach(model.economyAnomalies, id: \.self) { a in Text("\(a["currency"].text): observed \(a["observed"].text), expected \(a["expected"].text)").font(.caption).foregroundStyle(.orange) }
            }
            Section("Currencies of the ages") {
                ForEach(v["currencies"].array, id: \.self) { c in KeyValueRow(key: c["name"].text, value: c["era"].text) }
            }
        }
        .navigationTitle("Economy Earth")
        .task { v = await model.call("economy.view") ?? .null }
    }
}

struct WardrobeView: View {
    @EnvironmentObject var model: AppModel
    @State private var cat: JSONValue = .null
    @State private var options: [JSONValue] = []
    @State private var who: String?
    @State private var occasion = "daily"
    @State private var outfit: JSONValue = .null
    var body: some View {
        List {
            Section {
                KeyValueRow(key: "Garment definitions", value: "\(cat["garmentDefinitions"].text) (target \(cat["target"].text))")
                KeyValueRow(key: "Designs", value: cat["designs"].text)
                Text(cat["note"].text).font(.caption).foregroundStyle(.secondary)
            }
            Section("Dress a player") {
                Picker("Player", selection: $who) {
                    Text("Choose").tag(String?.none)
                    ForEach(model.players, id: \.self) { p in Text(p["characterName"].text).tag(p["id"].string) }
                }
                Picker("Occasion", selection: $occasion) { ForEach(["daily", "work", "formal", "outdoor", "ceremony", "sleep"], id: \.self) { Text($0) } }
                AsyncButton(action: { if let who { outfit = await model.call("wardrobe.outfit", ["playerId": .string(who), "occasion": .string(occasion)]) ?? .null } }) { Label("Suggest from owned clothes", systemImage: "wand.and.stars") }
                ForEach(outfit["outfit"].object.keys.sorted(), id: \.self) { k in KeyValueRow(key: k, value: outfit["outfit"][k]["name"].text) }
                if !outfit.isNull && outfit["owned"].array.isEmpty { Text("This player owns no garments yet.").font(.caption).foregroundStyle(.secondary) }
            }
            Section("Tailor now (unlocked ages)") {
                ForEach(options.prefix(40), id: \.self) { o in
                    VStack(alignment: .leading) {
                        Text(o["name"].text).bold()
                        Text(o["craftable"].bool == true ? "materials in stock" : "missing " + o["missing"].array.map { "\($0["need"].text) \($0["item"].text)" }.joined(separator: ", ")).font(.caption).foregroundStyle(o["craftable"].bool == true ? .green : .secondary)
                    }
                }
            }
            Section("Collections") {
                ForEach(cat["collections"].array, id: \.self) { c in
                    VStack(alignment: .leading) { Text(c["name"].text).bold(); Text("\(c["designs"].text) designs · \(c["certainty"].text)").font(.caption).foregroundStyle(.secondary) }
                }
            }
        }
        .navigationTitle("Wardrobe")
        .task { cat = await model.call("wardrobe.catalog") ?? .null; options = (await model.call("wardrobe.tailorOptions"))?.array ?? [] }
    }
}
