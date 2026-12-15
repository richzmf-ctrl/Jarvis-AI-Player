import SwiftUI

/// Chronos: schedules decide when each AI player is online. Runs only while the app is active;
/// iOS does not allow unrestricted background execution, and ZMF does not try to work around that.
struct SchedulingView: View {
    @EnvironmentObject var model: AppModel
    @State private var preview: JSONValue = .null

    var body: some View {
        List {
            Section {
                Toggle("Chronos scheduling", isOn: Binding(get: { model.settings["chronosEnabled"].bool ?? false }, set: { v in
                    Task { await model.call("chronos.setEnabled", ["enabled": .bool(v)]); await model.refreshAll() }
                }))
                AsyncButton(action: { preview = await model.call("chronos.preview", [:]) ?? .null }) { Label("Preview who should be online now", systemImage: "eye") }
                AsyncButton(action: { await model.call("chronos.evaluate", [:], timeout: 600) }) { Label("Apply schedule now", systemImage: "play.circle") }
            } footer: {
                Text("Schedules are applied while ZMF MindCraft is open. When the app is in the background iOS suspends it, so scheduled logins happen the next time you open the app.")
            }
            if !preview.isNull {
                Section("Right now") {
                    ForEach(preview.object.sorted { $0.key < $1.key }, id: \.key) { entry in
                        HStack {
                            StatusDot(state: entry.value["online"].bool == true ? "online" : "offline")
                            Text(model.playerName(entry.key)).bold()
                            Spacer()
                            Text(entry.value["reason"].text).font(.caption)
                        }
                    }
                }
            }
            ForEach(model.players, id: \.self) { p in
                NavigationLink { ScheduleEditor(player: p) } label: {
                    VStack(alignment: .leading) {
                        Text(p["characterName"].text).bold()
                        Text(summary(p["schedule"])).font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
        .navigationTitle("Scheduling")
        .task { await model.refreshAll() }
    }

    private func summary(_ s: JSONValue) -> String {
        switch s["mode"].string ?? "always" {
        case "manual": return "Manual only"
        case "windows": return "\(s["windows"].array.count) weekly window(s)" + (s["randomSessions"]["enabled"].bool == true ? ", random sessions" : "")
        default: return "Always online while the app is open"
        }
    }
}

struct ScheduleEditor: View {
    @EnvironmentObject var model: AppModel
    let player: JSONValue
    @State private var schedule: JSONValue = .null
    @State private var newStart = "18:00"
    @State private var newEnd = "21:00"
    @State private var newDays: Set<Int> = [1, 2, 3, 4, 5]
    @Environment(\.dismiss) private var dismiss
    static let dayNames = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]

    var body: some View {
        Form {
            Picker("Mode", selection: Binding(get: { schedule["mode"].string ?? "always" }, set: { schedule = schedule.merging(["mode": .string($0)]) })) {
                Text("Always").tag("always"); Text("Weekly windows").tag("windows"); Text("Manual").tag("manual")
            }
            if schedule["mode"].string == "windows" {
                Section("Windows") {
                    ForEach(Array(schedule["windows"].array.enumerated()), id: \.offset) { item in
                        let i = item.offset
                        let w = item.element
                        HStack {
                            Text(w["days"].array.compactMap { $0.int }.map { Self.dayNames[$0 % 7] }.joined(separator: " "))
                            Spacer()
                            Text("\(w["start"].text)–\(w["end"].text)")
                        }.swipeActions { Button(role: .destructive) { removeWindow(i) } label: { Text("Delete") } }
                    }
                    HStack {
                        ForEach(0..<7, id: \.self) { d in
                            Text(Self.dayNames[d].prefix(2)).font(.caption)
                                .padding(5).background(newDays.contains(d) ? Color.zmfAccent : Color.zmfCard, in: Circle())
                                .onTapGesture { if newDays.contains(d) { newDays.remove(d) } else { newDays.insert(d) } }
                        }
                    }
                    HStack { TextField("Start HH:MM", text: $newStart); TextField("End HH:MM", text: $newEnd) }
                    Button("Add window") { addWindow() }.disabled(newDays.isEmpty)
                }
                Section("Random sessions inside windows") {
                    Toggle("Enabled", isOn: rs("enabled", false))
                    Stepper("\(schedule["randomSessions"]["perDay"].int ?? 1) per day", value: rsInt("perDay", 1), in: 1...6)
                    Stepper("Min \(schedule["randomSessions"]["minMinutes"].int ?? 30) min", value: rsInt("minMinutes", 30), in: 10...240, step: 10)
                    Stepper("Max \(schedule["randomSessions"]["maxMinutes"].int ?? 120) min", value: rsInt("maxMinutes", 120), in: 10...480, step: 10)
                }
            }
            Section("Override") {
                Button("Force online for 2 hours") { setOverride("online") }
                Button("Force offline for 2 hours") { setOverride("offline") }
                Button("Clear override") { schedule = schedule.merging(["override": .null]) }
                if !schedule["override"].isNull { Text("Override: \(schedule["override"]["state"].text) until \(clockTime(schedule["override"]["until"].double))").font(.caption) }
            }
            AsyncButton(action: {
                await model.call("players.save", ["id": player["id"], "schedule": schedule]); await model.refreshAll(); dismiss()
            }) { Text("Save schedule") }
        }
        .navigationTitle(player["characterName"].text)
        .onAppear { if schedule.isNull { schedule = player["schedule"].isNull ? ["mode": "always", "windows": []] : player["schedule"] } }
    }

    private func rs(_ k: String, _ d: Bool) -> Binding<Bool> {
        Binding(get: { schedule["randomSessions"][k].bool ?? d }, set: { schedule = schedule.merging(["randomSessions": schedule["randomSessions"].merging([k: .bool($0)])]) })
    }
    private func rsInt(_ k: String, _ d: Int) -> Binding<Int> {
        Binding(get: { schedule["randomSessions"][k].int ?? d }, set: { schedule = schedule.merging(["randomSessions": schedule["randomSessions"].merging([k: JSONValue($0)])]) })
    }
    private func valid(_ s: String) -> Bool { s.range(of: #"^([01]\d|2[0-3]):[0-5]\d$"#, options: .regularExpression) != nil }
    private func addWindow() {
        guard valid(newStart), valid(newEnd) else { model.errorMessage = "Use 24-hour HH:MM times."; return }
        let w: JSONValue = ["days": .array(newDays.sorted().map { JSONValue($0) }), "start": .string(newStart), "end": .string(newEnd)]
        schedule = schedule.merging(["windows": .array(schedule["windows"].array + [w])])
    }
    private func removeWindow(_ i: Int) {
        var w = schedule["windows"].array; if i < w.count { w.remove(at: i) }
        schedule = schedule.merging(["windows": .array(w)])
    }
    private func setOverride(_ state: String) {
        schedule = schedule.merging(["override": ["state": .string(state), "until": .number((Date().timeIntervalSince1970 + 7200) * 1000)]])
    }
}
