import Foundation

enum ModKind: String, Codable, CaseIterable {
    case javaMod, plugin, datapack, resourcePack, behaviorPack, addon, world, modpack, unknown
    var title: String {
        switch self {
        case .javaMod: return "Java mod (JAR)"
        case .plugin: return "Server plugin (JAR)"
        case .datapack: return "Data pack"
        case .resourcePack: return "Resource pack"
        case .behaviorPack: return "Bedrock behavior/resource pack (.mcpack)"
        case .addon: return "Bedrock add-on (.mcaddon)"
        case .world: return "Bedrock world (.mcworld)"
        case .modpack: return "Modpack manifest"
        case .unknown: return "Unknown"
        }
    }
    var side: String {
        switch self {
        case .plugin, .datapack: return "Server-side"
        case .resourcePack: return "Client-side (server can push)"
        case .javaMod: return "Depends on mod (see source metadata)"
        case .behaviorPack, .addon, .world: return "Bedrock"
        default: return "—"
        }
    }
}

struct InstalledMod: Codable, Identifiable, Hashable {
    var id = UUID()
    var name: String
    var fileName: String
    var kind: ModKind
    var source: String
    var version: String
    var license: String
    var loaders: [String]
    var gameVersions: [String]
    var clientSide: String
    var serverSide: String
    var sha256: String
    var verifiedHash: Bool
    var enabled: Bool = true
    var dependencies: [String] = []
    var added = Date()

    var url: URL { AppPaths.mods.appendingPathComponent(fileName + (enabled ? "" : ".disabled")) }
}

struct ModrinthHit: Codable, Identifiable, Hashable {
    var id: String { project_id }
    let project_id: String
    let slug: String
    let title: String
    let description: String
    let author: String
    let downloads: Int
    let license: String?
    let client_side: String?
    let server_side: String?
    let project_type: String
    let icon_url: String?
    let categories: [String]?
}

struct ModrinthFile: Codable, Hashable {
    let url: String
    let filename: String
    let primary: Bool
    let size: Int
    let hashes: [String: String]
}

struct ModrinthDependency: Codable, Hashable {
    let project_id: String?
    let version_id: String?
    let dependency_type: String
}

struct ModrinthVersion: Codable, Identifiable, Hashable {
    let id: String
    let name: String
    let version_number: String
    let loaders: [String]
    let game_versions: [String]
    let files: [ModrinthFile]
    let dependencies: [ModrinthDependency]
}

/// JARVIS Mod Workshop: Modrinth API integration, local imports, hash verification,
/// dependency resolution and compatibility warnings. Files are stored; nothing is executed on iOS.
@MainActor
final class ModManager: ObservableObject {
    static let shared = ModManager()

    @Published private(set) var installed: [InstalledMod] = []
    @Published private(set) var results: [ModrinthHit] = []
    @Published private(set) var busy = false
    @Published var message: String?

    private let api = URL(string: "https://api.modrinth.com/v2")!
    private let userAgent = "jarvis-smp-studio/\(JARVISLimits.version) (iOS app)"

    private init() { reload() }

    func reload() {
        installed = Database.shared.loadDocuments("mods", as: InstalledMod.self)
    }

    private func persist(_ m: InstalledMod) {
        Database.shared.run("INSERT OR REPLACE INTO mods (id, json, created) VALUES (?, ?, ?)",
                            [.text(m.id.uuidString), .text(String(data: (try? JSONEncoder.jarvis.encode(m)) ?? Data(), encoding: .utf8) ?? "{}"),
                             .real(m.added.timeIntervalSince1970)])
        if let i = installed.firstIndex(where: { $0.id == m.id }) { installed[i] = m } else { installed.append(m) }
    }

    private func request(_ path: String, query: [URLQueryItem]) async throws -> Data {
        var comps = URLComponents(url: api.appendingPathComponent(path), resolvingAgainstBaseURL: false)!
        comps.queryItems = query
        var req = URLRequest(url: comps.url!)
        req.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        let (data, resp) = try await URLSession.shared.data(for: req)
        if let http = resp as? HTTPURLResponse, http.statusCode != 200 {
            throw NSError(domain: "Modrinth", code: http.statusCode, userInfo: [NSLocalizedDescriptionKey: "Modrinth returned HTTP \(http.statusCode)"])
        }
        return data
    }

    func search(_ text: String, type: String, gameVersion: String = MCVersion.name, loader: String?) async {
        busy = true
        defer { busy = false }
        var facets = [["project_type:\(type)"], ["versions:\(gameVersion)"]]
        if let loader, type == "mod" || type == "plugin" { facets.append(["categories:\(loader)"]) }
        let facetJSON = String(data: (try? JSONSerialization.data(withJSONObject: facets)) ?? Data(), encoding: .utf8) ?? "[]"
        do {
            let data = try await request("search", query: [.init(name: "query", value: text), .init(name: "facets", value: facetJSON),
                                                           .init(name: "limit", value: "25")])
            struct R: Codable { let hits: [ModrinthHit] }
            results = try JSONDecoder().decode(R.self, from: data).hits
            message = results.isEmpty ? "No results for \(gameVersion)." : nil
        } catch {
            message = error.localizedDescription
        }
    }

    func versions(of projectID: String, loader: String?, gameVersion: String = MCVersion.name) async -> [ModrinthVersion] {
        var q = [URLQueryItem(name: "game_versions", value: "[\"\(gameVersion)\"]")]
        if let loader { q.append(.init(name: "loaders", value: "[\"\(loader)\"]")) }
        guard let data = try? await request("project/\(projectID)/version", query: q) else { return [] }
        return (try? JSONDecoder().decode([ModrinthVersion].self, from: data)) ?? []
    }

    /// Downloads the primary file, verifies its SHA-512 against Modrinth, then resolves required dependencies.
    func install(_ hit: ModrinthHit, version: ModrinthVersion, depth: Int = 0) async {
        guard depth < 4 else { return }
        guard let file = version.files.first(where: { $0.primary }) ?? version.files.first, let url = URL(string: file.url) else {
            message = "No downloadable file."; return
        }
        busy = true
        defer { busy = false }
        do {
            var req = URLRequest(url: url)
            req.setValue(userAgent, forHTTPHeaderField: "User-Agent")
            let (tmp, _) = try await URLSession.shared.download(for: req)
            let dest = AppPaths.mods.appendingPathComponent(file.filename)
            try? FileManager.default.removeItem(at: dest)
            try FileManager.default.moveItem(at: tmp, to: dest)
            let sha512 = FileTools.sha512(of: dest)
            let verified = sha512 != nil && sha512 == file.hashes["sha512"]
            guard verified else {
                try? FileManager.default.removeItem(at: dest)
                message = "Checksum mismatch for \(file.filename) – file deleted."
                return
            }
            let kind: ModKind = hit.project_type == "datapack" ? .datapack : hit.project_type == "resourcepack" ? .resourcePack :
                (hit.project_type == "plugin" || version.loaders.contains(where: { ["paper", "spigot", "bukkit", "purpur"].contains($0) })) ? .plugin : .javaMod
            var mod = InstalledMod(name: hit.title, fileName: file.filename, kind: kind, source: "Modrinth (\(hit.slug))",
                                   version: version.version_number, license: hit.license ?? "unknown", loaders: version.loaders,
                                   gameVersions: version.game_versions, clientSide: hit.client_side ?? "unknown",
                                   serverSide: hit.server_side ?? "unknown", sha256: FileTools.sha256(of: dest) ?? "", verifiedHash: true)
            let required = version.dependencies.filter { $0.dependency_type == "required" }
            mod.dependencies = required.compactMap { $0.project_id }
            persist(mod)
            message = "Installed \(hit.title) \(version.version_number) (SHA-512 verified)."
            for dep in required {
                guard let pid = dep.project_id, !installed.contains(where: { $0.source.contains(pid) || $0.name == pid }) else { continue }
                if let data = try? await request("project/\(pid)", query: []),
                   let depHit = try? JSONDecoder().decode(ModrinthProject.self, from: data).asHit,
                   let v = await versions(of: pid, loader: version.loaders.first).first {
                    await install(depHit, version: v, depth: depth + 1)
                }
            }
        } catch {
            message = error.localizedDescription
        }
    }

    /// Imports a local file (Files app / AirDrop). Classifies by extension and contents.
    func importFile(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let ext = url.pathExtension.lowercased()
        let kind: ModKind
        switch ext {
        case "jar": kind = .javaMod
        case "mcpack": kind = .behaviorPack
        case "mcaddon": kind = .addon
        case "mcworld": kind = .world
        case "mrpack": kind = .modpack
        case "zip": kind = url.lastPathComponent.lowercased().contains("resource") ? .resourcePack : .datapack
        default: kind = .unknown
        }
        let dest = AppPaths.mods.appendingPathComponent(url.lastPathComponent)
        do {
            try? FileManager.default.removeItem(at: dest)
            try FileManager.default.copyItem(at: url, to: dest)
            let mod = InstalledMod(name: url.deletingPathExtension().lastPathComponent, fileName: url.lastPathComponent, kind: kind,
                                   source: "Local import", version: "?", license: "unknown (check the mod's page)", loaders: [],
                                   gameVersions: [], clientSide: "unknown", serverSide: "unknown",
                                   sha256: FileTools.sha256(of: dest) ?? "", verifiedHash: false)
            persist(mod)
            message = "Imported \(mod.fileName) as \(kind.title). SHA-256 recorded; no publisher hash to verify against."
        } catch {
            message = error.localizedDescription
        }
    }

    func setEnabled(_ m: InstalledMod, _ enabled: Bool) {
        var copy = m
        let from = m.url
        copy.enabled = enabled
        try? FileManager.default.moveItem(at: from, to: copy.url)
        persist(copy)
    }

    func remove(_ m: InstalledMod) {
        try? FileManager.default.removeItem(at: m.url)
        Database.shared.run("DELETE FROM mods WHERE id = ?", [.text(m.id.uuidString)])
        installed.removeAll { $0.id == m.id }
    }

    /// Compatibility warnings against a target server profile.
    func warnings(for m: InstalledMod, server: ServerProfile?) -> [String] {
        var w: [String] = []
        if !m.gameVersions.isEmpty && !m.gameVersions.contains(MCVersion.name) { w.append("Not built for \(MCVersion.name).") }
        if m.kind == .javaMod { w.append("Desktop Java mods never run on iOS; install on the server or a desktop client.") }
        if let s = server {
            let loader = s.config.software.rawValue
            if (m.kind == .javaMod || m.kind == .plugin), !m.loaders.isEmpty, !m.loaders.contains(loader),
               !(loader == "paper" && m.loaders.contains(where: { ["spigot", "bukkit", "purpur", "folia"].contains($0) })) {
                w.append("Loader mismatch: mod supports \(m.loaders.joined(separator: ", ")), server runs \(s.config.software.title).")
            }
            if s.edition == .crossplay && m.kind == .javaMod && m.clientSide == "required" {
                w.append("Requires a client mod – Bedrock (Geyser) players cannot use it.")
            }
            if s.edition == .bedrock && [.javaMod, .plugin, .datapack].contains(m.kind) { w.append("Java content is not compatible with a Bedrock server.") }
            if s.edition == .java && [.behaviorPack, .addon].contains(m.kind) { w.append("Bedrock add-on is not compatible with a Java server.") }
        }
        for dep in m.dependencies where !installed.contains(where: { $0.source.contains(dep) }) {
            w.append("Missing required dependency (Modrinth project \(dep)).")
        }
        return w
    }
}

struct ModrinthProject: Codable {
    let id: String
    let slug: String
    let title: String
    let description: String
    let license: ModrinthLicense?
    let client_side: String?
    let server_side: String?
    let project_type: String
    let icon_url: String?
    let downloads: Int

    var asHit: ModrinthHit {
        ModrinthHit(project_id: id, slug: slug, title: title, description: description, author: "", downloads: downloads,
                    license: license?.id, client_side: client_side, server_side: server_side, project_type: project_type,
                    icon_url: icon_url, categories: nil)
    }
}

struct ModrinthLicense: Codable { let id: String }
