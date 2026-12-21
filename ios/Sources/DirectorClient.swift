import Foundation
import SwiftUI
import UIKit
import CoreLocation

// MARK: - Models (match the mod's /api/state)

struct DSubject: Decodable, Identifiable, Hashable {
    let id: String
    let uuid: String
    let name: String
    let player: Bool
    let x: Double
    let y: Double
    let z: Double
    let dim: String
    let lat: Double
    let lon: Double
    let feeling: String
    let feelingColor: String
    let behavior: String
    let stasis: Bool
    let color: String
    let activity: String?
    let realBody: Bool?
    let hotbar: [String]?

    var coordinate: CLLocationCoordinate2D { .init(latitude: lat, longitude: lon) }
    var tint: Color { Color.minecraft(color) }
}

struct DCamera: Decodable, Identifiable, Hashable {
    let id: String
    let label: String
    let subject: String
    let kind: String
    let last: Double
}

struct DState: Decodable {
    let series: String
    let subtitle: String
    let world: String
    let time: Double
    let director: Bool
    let hold: String
    let status: String
    let subjects: [DSubject]
    let cameras: [DCamera]
}

enum DirectorError: LocalizedError {
    case notConfigured, badKey, http(Int), offline(String)
    var errorDescription: String? {
        switch self {
        case .notConfigured: return "Add your PC's address and access key."
        case .badKey: return "The access key doesn't match. Copy it from the green message in Minecraft chat."
        case .http(let c): return "The PC answered with error \(c)."
        case .offline(let m): return "Can't reach your PC (\(m)). Is Minecraft running, and is Tailscale on for both devices?"
        }
    }
}

// MARK: - Client

@MainActor
final class DirectorClient: ObservableObject {
    @AppStorage("host") var host: String = ""
    @AppStorage("port") var port: Int = 8765
    @AppStorage("key") var key: String = ""

    @Published var state: DState?
    @Published var lastError: String?

    private let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 8
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    var configured: Bool { !host.trimmingCharacters(in: .whitespaces).isEmpty && key.count >= 8 }

    func url(_ path: String, _ query: [URLQueryItem] = []) -> URL? {
        var c = URLComponents()
        c.scheme = "http"
        c.host = host.trimmingCharacters(in: .whitespacesAndNewlines)
        c.port = port
        c.path = path
        if !query.isEmpty { c.queryItems = query }
        return c.url
    }

    func requestData(_ path: String, _ query: [URLQueryItem] = [], method: String = "GET", body: Data? = nil) async throws -> Data {
        try await request(path, query, method: method, body: body)
    }

    private func request(_ path: String, _ query: [URLQueryItem] = [], method: String = "GET", body: Data? = nil) async throws -> Data {
        guard configured, let u = url(path, query) else { throw DirectorError.notConfigured }
        var r = URLRequest(url: u)
        r.httpMethod = method
        r.setValue(key.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(), forHTTPHeaderField: "X-ZMF-Key")
        if let body { r.httpBody = body; r.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        do {
            let (data, resp) = try await session.data(for: r)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            if code == 401 { throw DirectorError.badKey }
            if code != 200 { throw DirectorError.http(code) }
            return data
        } catch let e as DirectorError {
            throw e
        } catch {
            throw DirectorError.offline(error.localizedDescription)
        }
    }

    @discardableResult
    func refresh() async -> DState? {
        do {
            let s = try JSONDecoder().decode(DState.self, from: try await request("/api/state"))
            state = s
            lastError = nil
            return s
        } catch {
            lastError = error.localizedDescription
            return nil
        }
    }

    func frame(_ cam: String, at t: Int64? = nil) async -> UIImage? {
        let q = [URLQueryItem(name: "cam", value: cam), URLQueryItem(name: "t", value: t.map(String.init) ?? "latest")]
        guard let d = try? await request("/api/frame", q) else { return nil }
        return UIImage(data: d)
    }

    func timeline(_ cam: String, minutes: Int) async throws -> [Int64] {
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        let q = [URLQueryItem(name: "cam", value: cam),
                 URLQueryItem(name: "from", value: String(now - Int64(minutes) * 60_000)),
                 URLQueryItem(name: "to", value: String(now))]
        return try JSONDecoder().decode([Int64].self, from: try await request("/api/timeline", q))
    }

    func setDirector(on: Bool? = nil, hold: String? = nil) async {
        var body: [String: Any] = [:]
        if let on { body["on"] = on }
        if let hold { body["hold"] = hold }
        guard let data = try? JSONSerialization.data(withJSONObject: body) else { return }
        if let d = try? await request("/api/director", method: "POST", body: data),
           let s = try? JSONDecoder().decode(DState.self, from: d) { state = s }
    }

    func builds(subject: String, radius: Int = 24) async throws -> BuildsPayload {
        let q = [URLQueryItem(name: "subject", value: subject), URLQueryItem(name: "r", value: String(radius))]
        return try JSONDecoder().decode(BuildsPayload.self, from: try await request("/api/builds", q))
    }
}

struct ChecklistItem: Decodable, Hashable {
    let text: String
    let done: Bool
    let current: Bool
    let later: Bool
}

struct AutopilotState: Decodable {
    let on: Bool
    let goal: String
    let goalText: String
    let rules: [String]
    let understood: [String]
    let doing: String
    let checklist: [ChecklistItem]
    let log: [String]
}

extension DirectorClient {
    func autopilot() async -> AutopilotState? {
        guard let d = try? await requestData("/api/autopilot") else { return nil }
        return try? JSONDecoder().decode(AutopilotState.self, from: d)
    }

    func setAutopilot(on: Bool? = nil, goal: String? = nil, rules: [String]? = nil) async -> AutopilotState? {
        var body: [String: Any] = [:]
        if let on { body["on"] = on }
        if let goal { body["goal"] = goal }
        if let rules { body["rules"] = rules }
        guard let data = try? JSONSerialization.data(withJSONObject: body),
              let d = try? await requestData("/api/autopilot", method: "POST", body: data) else { return nil }
        return try? JSONDecoder().decode(AutopilotState.self, from: d)
    }

    @discardableResult
    func assign(subject: String, goal: String) async -> Bool {
        guard let data = try? JSONSerialization.data(withJSONObject: ["subject": subject, "goal": goal]) else { return false }
        return (try? await requestData("/api/assign", method: "POST", body: data)) != nil
    }
}

struct BuildsPayload: Decodable {
    let origin: [Int]?
    let r: Int?
    let count: Int?
    let voxels: [Int]
}

// MARK: - Minecraft colour names

extension Color {
    static func minecraft(_ name: String) -> Color {
        switch name {
        case "dark_green": return Color(red: 0.0, green: 0.55, blue: 0.25)
        case "green": return Color(red: 0.33, green: 1.0, blue: 0.33)
        case "dark_purple": return Color(red: 0.55, green: 0.2, blue: 0.8)
        case "light_purple": return Color(red: 1.0, green: 0.4, blue: 1.0)
        case "gold": return Color(red: 1.0, green: 0.67, blue: 0.0)
        case "yellow": return Color(red: 1.0, green: 1.0, blue: 0.33)
        case "aqua": return Color(red: 0.33, green: 1.0, blue: 1.0)
        case "blue": return Color(red: 0.35, green: 0.45, blue: 1.0)
        case "red": return Color(red: 1.0, green: 0.33, blue: 0.33)
        case "gray": return Color(white: 0.67)
        default: return .white
        }
    }
}
