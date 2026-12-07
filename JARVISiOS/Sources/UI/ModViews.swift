import SwiftUI
import UniformTypeIdentifiers

struct ModWorkshopView: View {
    @StateObject private var mods = ModManager.shared
    @EnvironmentObject var store: AppStore
    @State private var query = ""
    @State private var type = "plugin"
    @State private var importing = false
    @State private var versionsFor: ModrinthHit?

    var body: some View {
        List {
            Section("Search Modrinth (\(MCVersion.name))") {
                Picker("Type", selection: $type) {
                    Text("Plugins").tag("plugin"); Text("Mods").tag("mod"); Text("Data packs").tag("datapack")
                    Text("Resource packs").tag("resourcepack"); Text("Modpacks").tag("modpack")
                }.pickerStyle(.segmented)
                HStack {
                    TextField("e.g. simple voice chat, geyser", text: $query).textInputAutocapitalization(.never)
                    Button("Search") { Task { await mods.search(query, type: type, loader: loaderFilter) } }.disabled(mods.busy)
                }
                if mods.busy { ProgressView() }
                if let m = mods.message { Text(m).font(.caption) }
                ForEach(mods.results) { hit in
                    Button { versionsFor = hit } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(hit.title).font(.headline)
                            Text(hit.description).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                            Text("by \(hit.author) · \(hit.downloads) downloads · license \(hit.license ?? "?") · client \(hit.client_side ?? "?") / server \(hit.server_side ?? "?")")
                                .font(.caption2).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            Section("Other sources") {
                Button { importing = true } label: { Label("Import from Files (JAR, ZIP, MCPACK, MCADDON, MCWORLD, MRPACK)", systemImage: "folder") }
                Text("CurseForge: download the file in Safari, then import it here (CurseForge's API requires a private key). GitHub: download a release asset, then import.")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Section("Installed (\(mods.installed.count))") {
                ForEach(mods.installed) { m in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(m.name).font(.headline)
                            Spacer()
                            Toggle("", isOn: Binding(get: { m.enabled }, set: { mods.setEnabled(m, $0) })).labelsHidden()
                        }
                        Text("\(m.kind.title) · \(m.version) · \(m.source)").font(.caption)
                        Text("\(m.kind.side) · license \(m.license) · SHA-256 \(m.sha256.prefix(12))… \(m.verifiedHash ? "(publisher hash verified)" : "(no publisher hash)")")
                            .font(.caption2).foregroundStyle(.secondary)
                        ForEach(mods.warnings(for: m, server: store.defaultServer), id: \.self) { w in
                            Label(w, systemImage: "exclamationmark.triangle.fill").font(.caption2).foregroundStyle(.yellow)
                        }
                    }
                    .swipeActions { Button("Remove", role: .destructive) { mods.remove(m) } }
                }
            }
        }
        .navigationTitle("Mod Workshop")
        .jarvisBackground()
        .fileImporter(isPresented: $importing, allowedContentTypes: [.data, .zip], allowsMultipleSelection: true) { result in
            if case .success(let urls) = result { urls.forEach { mods.importFile($0) } }
        }
        .sheet(item: $versionsFor) { hit in ModVersionsSheet(hit: hit, loader: loaderFilter) }
    }

    private var loaderFilter: String? {
        guard let s = store.defaultServer else { return nil }
        switch s.config.software {
        case .paper: return type == "plugin" ? "paper" : nil
        case .fabric: return "fabric"
        case .neoforge: return "neoforge"
        default: return nil
        }
    }
}

struct ModVersionsSheet: View {
    let hit: ModrinthHit
    let loader: String?
    @StateObject private var mods = ModManager.shared
    @State private var versions: [ModrinthVersion] = []
    @State private var loading = true
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                if loading { ProgressView() }
                if !loading && versions.isEmpty { Text("No versions for \(MCVersion.name)\(loader.map { " / \($0)" } ?? "").") }
                ForEach(versions) { v in
                    Button {
                        Task { await mods.install(hit, version: v); dismiss() }
                    } label: {
                        VStack(alignment: .leading) {
                            Text("\(v.name) (\(v.version_number))")
                            Text("\(v.loaders.joined(separator: ", ")) · \(v.game_versions.suffix(3).joined(separator: ", ")) · \(v.dependencies.filter { $0.dependency_type == "required" }.count) required deps")
                                .font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .navigationTitle(hit.title)
            .task { versions = await mods.versions(of: hit.project_id, loader: loader); loading = false }
        }
    }
}

struct ModForgeView: View {
    @EnvironmentObject var store: AppStore
    @State private var prompt = "Create a Christmas update that adds candy cane tools, presents, decorative trees, snowball competitions and new village traditions."
    @State private var projects = ModForge.all()
    @State private var message: String?
    @State private var share: ShareItem?
    @State private var pendingInstall: ForgeProject?

    var body: some View {
        List {
            Section("Describe your mod") {
                TextField("Describe the update…", text: $prompt, axis: .vertical).lineLimit(3...8)
                Button {
                    do {
                        let p = try ModForge.generate(prompt: prompt)
                        projects.insert(p, at: 0)
                        ModForge.saveAll(projects)
                        message = "Generated \(p.name): \(p.testsPassed)/\(p.testsTotal) automated checks passed."
                    } catch { message = error.localizedDescription }
                } label: { Label("Forge it", systemImage: "hammer.fill") }
                if let message { Text(message).font(.caption) }
                Text("V0.1.0 interprets descriptions with keyword rules (no on-device LLM yet) and builds a 1.21.4 data pack, a Bedrock behavior pack, a spec and an UNCOMPILED Fabric source package.")
                    .font(.caption2).foregroundStyle(.secondary)
            }
            ForEach(projects) { p in
                Section(p.name) {
                    Text("“\(p.prompt)”").font(.caption).foregroundStyle(.secondary)
                    ForEach(p.features, id: \.self) { f in Text("• \(f.name) (\(f.kind))").font(.callout) }
                    LabeledContent("Automated checks", value: "\(p.testsPassed)/\(p.testsTotal) passed")
                    LabeledContent("Fabric JAR", value: "Not compiled (needs JDK + Gradle)")
                    if let i = p.installedTo { LabeledContent("Installed to", value: i) }
                    Button("Share data pack + .mcpack + spec") {
                        let ns = p.namespace
                        share = ShareItem(urls: [p.folder.appendingPathComponent("\(ns)-datapack.zip"), p.folder.appendingPathComponent("\(ns).mcpack"),
                                                 p.folder.appendingPathComponent("SPEC.md"), p.folder.appendingPathComponent("TEST-RESULTS.txt")])
                    }
                    if store.defaultServer != nil {
                        Button("Install into default server package…") { pendingInstall = p }
                    }
                }
            }
        }
        .navigationTitle("Custom Mod Forge")
        .jarvisBackground()
        .sheet(item: $share) { ShareSheet(items: $0.urls) }
        .confirmationDialog("Install generated mod?", isPresented: Binding(get: { pendingInstall != nil }, set: { if !$0 { pendingInstall = nil } }),
                            titleVisibility: .visible) {
            Button("Back up world, then install") {
                guard let p = pendingInstall, let s = store.defaultServer else { return }
                do {
                    let dest = try ModForge.install(p, into: s)
                    if let i = projects.firstIndex(where: { $0.id == p.id }) { projects[i].installedTo = dest.path.replacingOccurrences(of: AppPaths.root.path, with: "Files") }
                    ModForge.saveAll(projects)
                    message = "Installed after backup. Run /reload on the server."
                } catch { message = error.localizedDescription }
                pendingInstall = nil
            }
            Button("Cancel", role: .cancel) { pendingInstall = nil }
        } message: { Text("JARVIS backs up the server package first, then copies the data pack into world/datapacks.") }
    }
}
