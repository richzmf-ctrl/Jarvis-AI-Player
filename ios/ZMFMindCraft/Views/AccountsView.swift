import SwiftUI

struct AccountsView: View {
    @EnvironmentObject var model: AppModel
    @State private var adding = false
    @State private var label = ""
    @State private var mode = "azure"
    @State private var assignFor: JSONValue?

    var clientIdSet: Bool { !(model.settings["auth"]["azureClientId"].string ?? "").isEmpty }

    var body: some View {
        List {
            Section {
                ForEach(model.accounts, id: \.self) { a in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            StatusDot(state: a["status"].string ?? "")
                            Text(a["name"].text).bold()
                            Spacer()
                            Text(a["status"].text).font(.caption).foregroundStyle(.secondary)
                        }
                        Text("Label: \(a["label"].text) · UUID \(a["uuid"].text.prefix(8))…").font(.caption).foregroundStyle(.secondary)
                        Text("Assigned to: \(a["assignedPlayerId"].isNull ? "nobody" : model.playerName(a["assignedPlayerId"].string)) · sign-in: \(a["authMode"].text)")
                            .font(.caption)
                        Text("Last verified \(relativeTime(a["lastVerifiedAt"].double))").font(.caption2).foregroundStyle(.secondary)
                        HStack {
                            AsyncButton(action: { await model.call("accounts.verify", ["id": a["id"]], timeout: 60); await model.refreshAll() }) { Text("Verify") }
                            if a["status"].string != "active" {
                                AsyncButton(action: { await model.call("accounts.reauthenticate", ["id": a["id"]], timeout: 960); model.deviceCode = nil; await model.refreshAll() }) { Text("Sign in again") }
                            }
                            Button("Assign") { assignFor = a }
                            Spacer()
                            AsyncButton(role: .destructive, action: { await model.call("accounts.remove", ["id": a["id"]]); await model.refreshAll() }) { Text("Remove") }
                        }.buttonStyle(.bordered).font(.caption)
                    }
                }
                if model.accounts.isEmpty { Text("No accounts yet.").foregroundStyle(.secondary) }
            } header: { Text("Minecraft Java accounts") } footer: {
                Text("Each AI player needs its own legitimately owned Minecraft Java Edition account. Tokens are stored only in this iPhone's Keychain. Duplicate accounts are rejected and ownership is checked with Minecraft services.")
            }
            Section("Add account") {
                TextField("Label (optional)", text: $label)
                Picker("Sign-in client", selection: $mode) {
                    Text("Your Azure app (recommended)").tag("azure")
                    Text("Upstream Prismarine client").tag("live")
                }
                if mode == "azure" && !clientIdSet {
                    Text("Set your Azure application (client) ID in Settings first. Microsoft must approve the app for Minecraft services before Java sign-in works.")
                        .font(.caption).foregroundStyle(.orange)
                }
                if mode == "live" {
                    Text("Uses the public client ID that the open-source Prismarine libraries use. It is not ZMF's own registration; Microsoft may limit or block it.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                AsyncButton(action: add) { Label("Sign in with Microsoft", systemImage: "person.badge.plus") }
                    .disabled(mode == "azure" && !clientIdSet)
            }
            Section {
                AsyncButton(role: .destructive, action: {
                    for a in model.accounts { await model.call("accounts.remove", ["id": a["id"]]) }
                    try? model.keychain.deleteAll()
                    await model.refreshAll()
                }) { Text("Remove all accounts and Keychain tokens") }
            }
        }
        .navigationTitle("Microsoft Accounts")
        .confirmationDialog("Assign account", isPresented: Binding(get: { assignFor != nil }, set: { if !$0 { assignFor = nil } })) {
            ForEach(model.players, id: \.self) { p in
                Button(p["characterName"].text) {
                    let acc = assignFor
                    Task { await model.call("accounts.assign", ["accountId": acc?["id"] ?? .null, "playerId": p["id"]]); await model.refreshAll() }
                }
            }
        }
        .task { await model.refreshAll() }
    }

    private func add() async {
        _ = await model.call("accounts.add", ["label": .string(label), "mode": .string(mode)], timeout: 960)
        model.deviceCode = nil
        label = ""
        await model.refreshAll()
    }
}
