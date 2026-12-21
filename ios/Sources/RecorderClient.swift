import Foundation
import SwiftUI
import UIKit
import Photos

// MARK: - Models (match ZMF Companion's /api/live/*)

struct LStatus: Decodable {
    let ffmpeg: Bool
    let os: String?
    let preset: String
    let audioDevice: String?
    let viewers: Int?
    let name: String?
    let version: String?
}

struct LDevices: Decodable {
    let devices: [String]
    let selected: String?
}

enum RecorderError: LocalizedError {
    case notConfigured, badKey, http(Int, String?), offline(String), noCompanion
    var errorDescription: String? {
        switch self {
        case .notConfigured: return "Add your PC's address and access key first."
        case .badKey: return "The access key doesn't match. Scan the QR code shown by ZMF Companion on your PC."
        case .http(let c, let m): return m ?? "The PC answered with error \(c)."
        case .offline(let m): return "Can't reach ZMF Companion (\(m)). Is it open on your PC, and is Tailscale on for both devices?"
        case .noCompanion: return "Something answered on that port, but it isn't ZMF Companion."
        }
    }
}

// MARK: - Client

/// Talks to ZMF Companion on the PC, which streams the PC's screen and sound to this iPhone.
@MainActor
final class RecorderClient: ObservableObject {
    @AppStorage("host") var host: String = ""
    @AppStorage("key") var key: String = ""
    @AppStorage("recPort") var port: Int = 8766
    @AppStorage("recKey") var recKey: String = ""

    @Published var status: LStatus?
    @Published var lastError: String?

    private let session: URLSession = {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 10
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    var effectiveKey: String {
        let k = recKey.trimmingCharacters(in: .whitespacesAndNewlines)
        return (k.isEmpty ? key : k).trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
    }

    var configured: Bool { !host.trimmingCharacters(in: .whitespaces).isEmpty && effectiveKey.count >= 8 }

    func url(_ path: String, _ query: [URLQueryItem] = []) -> URL? {
        var c = URLComponents()
        c.scheme = "http"
        c.host = host.trimmingCharacters(in: .whitespacesAndNewlines)
        c.port = port
        c.path = path
        if !query.isEmpty { c.queryItems = query }
        return c.url
    }

    func authorized(_ path: String, _ query: [URLQueryItem] = []) -> URLRequest? {
        guard configured, let u = url(path, query) else { return nil }
        var r = URLRequest(url: u)
        r.setValue(effectiveKey, forHTTPHeaderField: "X-ZMF-Key")
        return r
    }

    private func request(_ path: String, method: String = "GET", json: [String: Any]? = nil,
                         timeout: TimeInterval? = nil) async throws -> Data {
        guard var r = authorized(path) else { throw RecorderError.notConfigured }
        r.httpMethod = method
        if let timeout { r.timeoutInterval = timeout }
        if let json {
            r.httpBody = try? JSONSerialization.data(withJSONObject: json)
            r.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        do {
            let (data, resp) = try await session.data(for: r)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            if code == 401 { throw RecorderError.badKey }
            if code != 200 {
                let msg = (try? JSONSerialization.jsonObject(with: data) as? [String: Any])?["error"] as? String
                throw RecorderError.http(code, msg)
            }
            return data
        } catch let e as RecorderError {
            throw e
        } catch {
            throw RecorderError.offline(error.localizedDescription)
        }
    }

    @discardableResult
    func refresh() async -> LStatus? {
        do {
            let s = try JSONDecoder().decode(LStatus.self, from: try await request("/api/live/status"))
            status = s
            lastError = nil
            return s
        } catch {
            lastError = error.localizedDescription
            return nil
        }
    }

    /// Checks the address and key, for the Connect screen.
    func test() async -> String? {
        do {
            guard let u = url("/api/ping") else { throw RecorderError.notConfigured }
            let (d, _) = try await session.data(from: u)
            let ping = try? JSONSerialization.jsonObject(with: d) as? [String: Any]
            guard ping?["app"] as? String == "zmf-companion" else { throw RecorderError.noCompanion }
            _ = try await request("/api/live/status")
            return nil
        } catch let e as RecorderError {
            return e.localizedDescription
        } catch {
            return RecorderError.offline(error.localizedDescription).localizedDescription
        }
    }

    func updateSettings(_ s: [String: Any]) async {
        do {
            status = try JSONDecoder().decode(LStatus.self, from: try await request("/api/live/settings", method: "POST", json: s))
        } catch { lastError = error.localizedDescription }
    }

    func devices() async -> LDevices? {
        guard let d = try? await request("/api/live/devices", timeout: 15) else { return nil }
        return try? JSONDecoder().decode(LDevices.self, from: d)
    }

    /// Handles zmfdirector://pair?host=…&rport=…&key=… from the QR code ZMF Companion shows.
    /// Returns true if it was a pairing link.
    func pair(with link: URL) -> Bool {
        guard link.scheme == "zmfdirector", link.host == "pair",
              let items = URLComponents(url: link, resolvingAgainstBaseURL: false)?.queryItems else { return false }
        func v(_ n: String) -> String? { items.first { $0.name == n }?.value?.trimmingCharacters(in: .whitespacesAndNewlines) }
        if let h = v("host"), !h.isEmpty { host = h }
        if let p = v("rport").flatMap(Int.init) { port = p }
        if let k = v("key")?.uppercased(), k.count >= 8 {
            let current = key.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if current.isEmpty || current == k {
                key = k
                recKey = ""
            } else {
                recKey = k // the mod uses a different key; keep both
            }
        }
        return true
    }
}

// MARK: - Photos and CapCut

enum Gallery {
    enum SaveError: LocalizedError {
        case denied
        var errorDescription: String? {
            "Photos access is off. Turn it on in Settings › ZMF Director › Photos, or use Share instead."
        }
    }

    /// Saves a video to the iPhone's Photos library.
    static func saveVideo(_ url: URL) async throws {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { throw SaveError.denied }
        try await PHPhotoLibrary.shared().performChanges {
            PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: url)
        }
    }
}

enum CapCut {
    /// Opens CapCut (your new video is at the top of Recents), or its App Store page if it isn't installed.
    @MainActor static func open() {
        guard let app = URL(string: "capcut://") else { return }
        UIApplication.shared.open(app) { ok in
            if !ok, let store = URL(string: "https://apps.apple.com/app/id1500855883") {
                UIApplication.shared.open(store)
            }
        }
    }
}

extension Int64 {
    var fileSize: String { ByteCountFormatter.string(fromByteCount: self, countStyle: .file) }
}

extension Double {
    var clock: String {
        let s = Int(self.rounded(.down))
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                         : String(format: "%02d:%02d", s / 60, s % 60)
    }
}
