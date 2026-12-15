import SwiftUI

struct SeasonsView: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        List {
            Section {
                ForEach(model.seasons, id: \.self) { s in
                    NavigationLink { SeasonDetailView(seasonId: s["id"].string ?? "") } label: {
                        HStack {
                            StatusDot(state: s["status"].string ?? "")
                            VStack(alignment: .leading) {
                                Text(s["name"].text).bold()
                                Text("\(s["preset"].string == "oneblock-earth-s1" ? "One Block Earth" : "Lifesteal") · \(s["roster"].array.count) AI players · \(s["status"].text)").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                }
            }
            Section {
                AsyncButton(action: {
                    await model.call("season.createLifestealS1", ["serverId": model.settings["activeServerId"]])
                    await model.refreshAll()
                }) { Label("Create LIFESTEAL SMP — SEASON 1", systemImage: "heart.circle") }
            } footer: {
                Text("Creates the founding roster (Asher, Kai, Rowan, Theo, Jasper) and the season journal. Hearts are tracked from the server; the Lifesteal plugin or datapack must be installed on the server.")
            }
            Section {
                AsyncButton(action: {
                    await model.call("season.createOneBlockEarthS1", ["serverId": model.settings["activeServerId"]])
                    await model.refreshAll()
                }) { Label("Create ONE BLOCK EARTH — SEASON 1", systemImage: "cube") }
            } footer: {
                Text("Cooperative survival from one regenerating block in a void world. The server must run the ZMF One Block Earth datapack (in the server package); the app reads phase and age from the server and never edits the world itself. Existing player profiles are kept; roles are architect, inventor, farmer, miner and economist, with you as an optional human citizen.")
            }
        }
        .navigationTitle("SMP Seasons")
        .task { await model.refreshAll() }
    }
}

struct SeasonDetailView: View {
    @EnvironmentObject var model: AppModel
    let seasonId: String
    @State private var journal: [JSONValue] = []
    @State private var recap: String?
    @State private var newEventTitle = ""
    @State private var newEventDate = Date().addingTimeInterval(3600)
    @State private var newEventType = "openingEvent"
    @State private var newEventMinutes = 60

    var season: JSONValue { model.seasons.first { $0["id"].string == seasonId } ?? .null }

    var body: some View {
        List {
            Section("Season") {
                KeyValueRow(key: "Status", value: season["status"].text)
                KeyValueRow(key: "Server", value: model.servers.first { $0["id"] == season["serverId"] }?["name"].text ?? "none")
                KeyValueRow(key: "Humans", value: season["humans"].array.map(\.text).joined(separator: ", "))
                Text(season["rules"]["lifesteal"]["note"].string ?? season["rules"]["note"].string ?? "").font(.caption).foregroundStyle(.secondary)
            }
            Section("Roster") {
                ForEach(season["roster"].array, id: \.self) { id in
                    let p = model.players.first { $0["id"] == id } ?? .null
                    HStack {
                        StatusDot(state: model.clientStates[id.string ?? ""]?["state"].string ?? "offline")
                        Text(p["characterName"].text).bold()
                        if let job = season["roles"][p["characterName"].string ?? ""]["profession"].string { Text(job).font(.caption).foregroundStyle(.secondary) }
                        Spacer()
                        Text(p["accountId"].isNull ? "no account" : "account ✓").font(.caption).foregroundStyle(p["accountId"].isNull ? .orange : .secondary)
                    }
                }
            }
            Section {
                switch season["status"].string ?? "" {
                case "running":
                    AsyncButton(action: { await model.call("season.pause", ["seasonId": .string(seasonId)]); await model.refreshAll() }) { Label("Pause season (AI stops acting)", systemImage: "pause") }
                    AsyncButton(role: .destructive, action: { await model.call("season.end", ["seasonId": .string(seasonId)], timeout: 60); await model.refreshAll() }) { Label("End season (finale, log out)", systemImage: "flag.checkered") }
                case "paused":
                    AsyncButton(action: { await model.call("season.resume", ["seasonId": .string(seasonId)]); await model.refreshAll() }) { Label("Resume season", systemImage: "play") }
                default:
                    AsyncButton(action: launch) { Label("Launch season", systemImage: "flag.fill") }
                }
                ForEach(model.launchSteps.filter { $0["seasonId"].string == seasonId }.suffix(20), id: \.self) { s in
                    HStack(alignment: .top) {
                        Image(systemName: s["ok"].bool == false ? "xmark.circle.fill" : "checkmark.circle.fill")
                            .foregroundStyle(s["ok"].bool == false ? .red : .green)
                        VStack(alignment: .leading) {
                            Text(s["id"].string ?? s["playerId"].text).bold().font(.callout)
                            Text(s["detail"].string ?? s["state"].string ?? s.compactJSON).font(.caption)
                        }
                    }
                }
            } header: { Text("Launch") } footer: {
                Text("Launch checks permission, server status, protocol compatibility, accounts and capacity, then logs players in one at a time. Any failed check stops the launch.")
            }
            Section("Scheduled events") {
                ForEach(season["events"].array, id: \.self) { e in
                    Text("\(e["type"].text): \(e["title"].text) — \(e["at"].text) (\(e["durationMin"].text) min)").font(.caption)
                }
                TextField("Event title", text: $newEventTitle)
                Picker("Type", selection: $newEventType) {
                    ForEach(["openingEvent", "meeting", "tournament", "finale"], id: \.self) { Text($0) }
                }
                DatePicker("Starts", selection: $newEventDate)
                Stepper("\(newEventMinutes) minutes", value: $newEventMinutes, in: 15...480, step: 15)
                AsyncButton(action: addEvent) { Label("Add event (players come online for it)", systemImage: "calendar.badge.plus") }.disabled(newEventTitle.isEmpty)
            }
            Section("Season journal") {
                ForEach(journal, id: \.self) { e in
                    VStack(alignment: .leading) {
                        Text(e["text"].string ?? e["type"].text).font(.callout)
                        Text("\(clockTime(e["t"].double)) · \(e["type"].text) · source: \(e["source"].text)").font(.caption2).foregroundStyle(.secondary)
                    }
                }
                AsyncButton(action: loadJournal) { Text("Reload journal") }
            }
            Section("Recap") {
                AsyncButton(action: { recap = await model.call("season.recap", ["seasonId": .string(seasonId)])?["text"].string }) { Label("Generate written recap", systemImage: "doc.text") }
                if let recap {
                    Text(recap).font(.caption.monospaced()).textSelection(.enabled)
                    ShareLink(item: recap) { Label("Share recap", systemImage: "square.and.arrow.up") }
                }
            }
        }
        .navigationTitle(season["name"].text)
        .task { await loadJournal() }
    }

    private func launch() async {
        model.launchSteps.removeAll { $0["seasonId"].string == seasonId }
        await model.call("season.launch", ["seasonId": .string(seasonId)], timeout: 900)
        await model.refreshAll()
        await loadJournal()
    }

    private func loadJournal() async {
        journal = (await model.call("season.journal", ["seasonId": .string(seasonId), "limit": 200])?.array ?? []).reversed()
    }

    private func addEvent() async {
        let iso = ISO8601DateFormatter().string(from: newEventDate)
        let ev: JSONValue = ["type": .string(newEventType), "title": .string(newEventTitle), "at": .string(iso), "durationMin": JSONValue(newEventMinutes), "players": []]
        await model.call("season.save", ["id": .string(seasonId), "events": .array(season["events"].array + [ev])])
        newEventTitle = ""
        await model.refreshAll()
    }
}
