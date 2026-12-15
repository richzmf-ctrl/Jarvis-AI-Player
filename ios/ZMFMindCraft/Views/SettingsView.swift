import SwiftUI

struct SettingsView: View {
    @EnvironmentObject var model: AppModel
    @State private var clientId = ""
    @State private var humans = ""
    @State private var povProfiles: JSONValue = .null

    var s: JSONValue { model.settings }

    var body: some View {
        Form {
            Section {
                TextField("Azure application (client) ID", text: $clientId).textInputAutocapitalization(.never).autocorrectionDisabled().font(.callout.monospaced())
                AsyncButton(action: { await patch(["auth": s["auth"].merging(["azureClientId": .string(clientId.trimmingCharacters(in: .whitespaces))])]) }) { Text("Save client ID") }
            } header: { Text("Microsoft sign-in") } footer: {
                Text("Register a public-client app in Microsoft Entra (Azure) with device-code flow enabled, then request Minecraft services API access from Microsoft. No client ID or secret ships inside the app. See docs/MICROSOFT_AUTH.md.")
            }
            Section("AI players") {
                Stepper("Max simultaneous players: \(s["maxClients"].int ?? 5)", value: intBinding("maxClients", 5), in: 1...12)
                if (s["maxClients"].int ?? 5) > 5 {
                    Text("More than five players has not been tested on a physical device. Expect heat and slower decisions.").font(.caption).foregroundStyle(.orange)
                }
                Stepper("Login spacing: \((s["loginSpacingMs"].int ?? 6000) / 1000) s", value: Binding(get: { (s["loginSpacingMs"].int ?? 6000) / 1000 }, set: { v in Task { await patch(["loginSpacingMs": JSONValue(v * 1000)]) } }), in: 2...60)
                Stepper("View distance: \(s["viewDistance"].int ?? 6) chunks", value: intBinding("viewDistance", 6), in: 2...12)
                VStack(alignment: .leading) {
                    Text("Reasoning frequency ×\(String(format: "%.1f", s["reasoningScale"].double ?? 1))")
                    Slider(value: Binding(get: { s["reasoningScale"].double ?? 1 }, set: { v in Task { await patch(["reasoningScale": .number((v * 10).rounded() / 10)]) } }), in: 0.5...3)
                    Text("Higher = think less often (cooler device, slower reactions).").font(.caption).foregroundStyle(.secondary)
                }
                TextField("Human players (comma separated)", text: $humans)
                    .onSubmit { Task { await patch(["humans": JSONValue(strings: humans.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty })]) } }
            }
            Section {
                Picker("POV profile", selection: Binding(get: { s["povProfile"].string ?? "BALANCED" }, set: { v in Task { await patch(["povProfile": .string(v)]) } })) {
                    ForEach(["ECO", "BALANCED", "QUALITY", "CINEMATIC"], id: \.self) { k in Text(povProfiles["profiles"][k]["name"].string ?? k.capitalized).tag(k) }
                }
                let prof = povProfiles["profiles"][s["povProfile"].string ?? "BALANCED"]
                if !prof.isNull {
                    Text("Mesh radius \(prof["meshRadius"].text) blocks · \(prof["povHz"].text) updates/s · target \(prof["targetFps"].text) fps · recording \(prof["recording"]["width"].text)×\(prof["recording"]["height"].text) at \(prof["recording"]["fps"].text) fps").font(.caption)
                    Text(prof["note"].text).font(.caption).foregroundStyle(.secondary)
                }
                Stepper("POV updates: \(s["povHz"].int ?? 8) per second", value: intBinding("povHz", 8), in: 2...20)
            } header: { Text("Live feeds") } footer: {
                Text("Frame rates are targets, not guarantees: turn on the frame counter in Live POV to see the measured rate on this device.")
            }
            Section {
                Picker("Earth placement", selection: Binding(get: { s["earthPlacement"].string ?? "atlas" }, set: { v in Task { await patch(["earthPlacement": .string(v)]) } })) {
                    Text("Atlas near spawn").tag("atlas")
                    Text("True positions").tag("true")
                }
            } header: { Text("One Block Earth") } footer: {
                Text("Atlas puts each region on a grid near spawn so players can reach it. True positions use 1 block = 1 m from 0° latitude, 0° longitude, which puts most regions millions of blocks away (beyond the world border for many). Cannot change after blocks have been placed.")
            }
            Section {
                Picker("When the app leaves the screen", selection: $model.backgroundPolicy) {
                    ForEach(AppModel.BackgroundPolicy.allCases) { Text($0.title).tag($0) }
                }
                Text(model.backgroundPolicy.detail).font(.caption).foregroundStyle(.secondary)
                Toggle("Reconnect players when I return", isOn: $model.autoReconnectOnResume)
            } header: { Text("Background behaviour") } footer: {
                Text("iOS does not allow apps to run indefinitely in the background. ZMF MindCraft does not use audio, location or other permissions to stay awake.")
            }
            Section("About") {
                KeyValueRow(key: "App", value: "ZMF MindCraft V\(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.2.0") “One Block Earth”")
                KeyValueRow(key: "Developer", value: "ZMF Technologies")
                KeyValueRow(key: "Engine", value: model.engineInfo["version"].text)
                Text("Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft. Built on MindCraft (MIT) and PrismarineJS (MIT). Third-party notices are bundled with the engine.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Settings")
        .task { povProfiles = await model.call("pov.profiles") ?? .null }
        .onAppear {
            clientId = s["auth"]["azureClientId"].string ?? ""
            humans = s["humans"].array.map(\.text).joined(separator: ", ")
        }
    }

    private func intBinding(_ k: String, _ d: Int) -> Binding<Int> {
        Binding(get: { s[k].int ?? d }, set: { v in Task { await patch([k: JSONValue(v)]) } })
    }

    private func patch(_ p: [String: JSONValue]) async {
        if let r = await model.call("settings.set", .object(p)) { model.settings = r }
    }
}
