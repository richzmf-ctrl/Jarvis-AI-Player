import SwiftUI

/// Plugin and mod awareness. ZMF speaks the vanilla Java protocol; it does not install anything on
/// servers and does not claim compatibility with mods it has not been tested against.
struct PluginsView: View {
    @EnvironmentObject var model: AppModel

    var activeServer: JSONValue { model.servers.first { $0["id"] == model.settings["activeServerId"] } ?? .null }

    var body: some View {
        List {
            Section("Verified") {
                row("Vanilla Java 26.4 protocol", "Packet tests and an in-repo 26.4 multiplayer integration test (loopback server). Live public-server testing is tracked per server in Diagnostics.", ok: true)
                row("Lifesteal plugins/datapacks", "Hearts read from the server's max-health attribute and death/elimination chat messages. Works with any implementation that changes real max health.", ok: true)
                row("Resource packs", "Server resource-pack requests are accepted so players can join servers that require them. Packs are not rendered.", ok: true)
            }
            Section("Not verified") {
                row("Paper / Purpur / Spigot plugins", "Most plugins work with vanilla clients, but custom GUIs, chest menus and anti-cheat behaviour are untested.", ok: false)
                row("Fabric / NeoForge / Forge mods", "Modded servers that require client mods are not supported. Server-side-only mods may work but are unverified.", ok: false)
                row("Geyser (Bedrock players)", "Bedrock players can join a Java server through Geyser; AI players stay on Java. Not tested end-to-end.", ok: false)
            }
            Section("Active server") {
                KeyValueRow(key: "Server", value: activeServer["name"].text)
                KeyValueRow(key: "Software", value: activeServer["lastStatus"]["software"].text)
                KeyValueRow(key: "Reports mods", value: activeServer["lastStatus"]["modded"].bool == true ? "yes" : "no / unknown")
                Text(activeServer["modNotes"].string ?? "No plugin notes. Add them in Servers so the AI knows the server's rules.").font(.caption)
            }
            Section {
                HStack { Text("Install plugins on a server from the app"); Spacer(); UnavailableBadge() }
                HStack { Text("Client-side mods for AI players"); Spacer(); UnavailableBadge() }
            } footer: { Text("Server operators manage plugins with their own tools. ZMF never uses operator privileges.") }
        }
        .navigationTitle("Plugins & Mods")
    }

    private func row(_ title: String, _ detail: String, ok: Bool) -> some View {
        HStack(alignment: .top) {
            Image(systemName: ok ? "checkmark.seal.fill" : "questionmark.circle").foregroundStyle(ok ? .green : .orange)
            VStack(alignment: .leading) { Text(title).bold(); Text(detail).font(.caption).foregroundStyle(.secondary) }
        }
    }
}
