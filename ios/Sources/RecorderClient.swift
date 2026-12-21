import Foundation
import SwiftUI
import UIKit
import Photos

// MARK: - Models (match ZMF Companion's /api/rec/*)

struct RStatus: Decodable {
    let recording: Bool
    let ffmpeg: Bool
    let encoder: String
    let fps: Int
    let quality: String
    let audio: Bool
    let audioDevice: String?
    let lastError: String
    let lastId: String?
    let id: String?
    let processing: [String]
    let elapsed: Double?
    let startedAt: Double?
    let bytes: Int64?
    let recAudio: String?
    let name: String?
    let version: String?
    let os: String?
}

struct RRecording: Decodable, Identifiable, Hashable {
    let id: String
    let name: String?
    let size: Int64
    let duration: Double
    let encoder: String?
    let audio: String?
    let ready: Bool
    let error: String?

    var date: Date? { RRecording.idFormat.date(from: id) }
    var title: String {
        if let name, !name.isEmpty { return name }
        guard let date else { return id }
        return date.formatted(date: .abbreviated, time: .shortened)
    }

    static let idFormat: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd_HH-mm-ss"
        return f
    }()
}

struct RDevices: Decodable {
    let devices: [String]
    let selected: String
    let audio: Bool
}

enum RecorderError: LocalizedError {
    case notConfigured, badKey, http(Int, String?), offline(String), noCompanion
    var errorDescription: String? {
        switch self {
        case .notConfigured: return "Add your PC's address and access key first."
        case .badKey: return "The recorder's access key doesn't match. Scan the QR code shown by ZMF Companion on your PC."
        case .http(let c, let m): return m ?? "The PC answered with error \(c)."
        case .offline(let m): return "Can't reach ZMF Companion (\(m)). Is it open on your PC, and is Tailscale on for both devices?"
        case .noCompanion: return "Something answered on that port, but it isn't ZMF Companion."
        }
    }
}

// MARK: - Client

/// Talks to ZMF Companion on the PC: start/stop recording and fetch the finished MP4s.
@MainActor
final class RecorderClient: ObservableObject {
    @AppStorage("host") var host: String = ""
    @AppStorage("key") var key: String = ""
    @AppStorage("recPort") var port: Int = 8766
    @AppStorage("recKey") var recKey: String = ""

    @Published var status: RStatus?
    @Published var statusAt = Date()
    @Published var recordings: [RRecording] = []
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

    func url(_ path: String, _ query: [URLQueryItem] = [], withKey: Bool = false) -> URL? {
        var c = URLComponents()
        c.scheme = "http"
        c.host = host.trimmingCharacters(in: .whitespacesAndNewlines)
        c.port = port
        c.path = path
        var q = query
        if withKey { q.append(URLQueryItem(name: "key", value: effectiveKey)) }
        if !q.isEmpty { c.queryItems = q }
        return c.url
    }

    private func request(_ path: String, _ query: [URLQueryItem] = [], method: String = "GET",
                         json: [String: Any]? = nil, timeout: TimeInterval? = nil) async throws -> Data {
        guard configured, let u = url(path, query) else { throw RecorderError.notConfigured }
        var r = URLRequest(url: u)
        r.httpMethod = method
        if let timeout { r.timeoutInterval = timeout }
        r.setValue(effectiveKey, forHTTPHeaderField: "X-ZMF-Key")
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
    func refresh() async -> RStatus? {
        do {
            let s = try JSONDecoder().decode(RStatus.self, from: try await request("/api/rec/status"))
            status = s
            statusAt = Date()
            lastError = nil
            return s
        } catch {
            lastError = error.localizedDescription
            return nil
        }
    }

    func refreshList() async {
        if let d = try? await request("/api/rec/list"),
           let list = try? JSONDecoder().decode([RRecording].self, from: d) {
            recordings = list
        }
    }

    /// Checks the address and key, for the Connect screen.
    func test() async -> String? {
        do {
            guard let u = url("/api/ping") else { throw RecorderError.notConfigured }
            let (d, _) = try await session.data(from: u)
            let ping = try? JSONSerialization.jsonObject(with: d) as? [String: Any]
            guard ping?["app"] as? String == "zmf-companion" else { throw RecorderError.noCompanion }
            _ = try await request("/api/rec/status")
            return nil
        } catch let e as RecorderError {
            return e.localizedDescription
        } catch {
            return RecorderError.offline(error.localizedDescription).localizedDescription
        }
    }

    private func applyStatus(_ d: Data) {
        if let s = try? JSONDecoder().decode(RStatus.self, from: d) {
            status = s
            statusAt = Date()
        }
    }

    func start(title: String) async {
        do {
            applyStatus(try await request("/api/rec/start", method: "POST", json: ["title": title], timeout: 20))
            lastError = nil
        } catch { lastError = error.localizedDescription }
    }

    func stop() async {
        do {
            applyStatus(try await request("/api/rec/stop", method: "POST", timeout: 30))
            lastError = nil
        } catch { lastError = error.localizedDescription }
        await refreshList()
    }

    func delete(_ id: String) async {
        do {
            let d = try await request("/api/rec/delete", method: "POST", json: ["id": id])
            if let list = try? JSONDecoder().decode([RRecording].self, from: d) { recordings = list }
        } catch { lastError = error.localizedDescription }
    }

    func rename(_ id: String, to name: String) async {
        if let d = try? await request("/api/rec/rename", method: "POST", json: ["id": id, "name": name]),
           let list = try? JSONDecoder().decode([RRecording].self, from: d) { recordings = list }
    }

    func updateSettings(_ s: [String: Any]) async {
        do {
            applyStatus(try await request("/api/rec/settings", method: "POST", json: s))
        } catch { lastError = error.localizedDescription }
    }

    func devices() async -> RDevices? {
        guard let d = try? await request("/api/rec/devices", timeout: 15) else { return nil }
        return try? JSONDecoder().decode(RDevices.self, from: d)
    }

    func snapshot() async -> UIImage? {
        guard let d = try? await request("/api/rec/snapshot", timeout: 15) else { return nil }
        return UIImage(data: d)
    }

    func thumbURL(_ id: String) -> URL? { url("/api/rec/thumb", [URLQueryItem(name: "id", value: id)], withKey: true) }
    func fileURL(_ id: String) -> URL? { url("/api/rec/file", [URLQueryItem(name: "id", value: id)], withKey: true) }

    /// Downloads a recording to a temporary file with progress.
    func download(_ rec: RRecording, progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        guard configured, let u = url("/api/rec/file", [URLQueryItem(name: "id", value: rec.id)]) else {
            throw RecorderError.notConfigured
        }
        var r = URLRequest(url: u)
        r.setValue(effectiveKey, forHTTPHeaderField: "X-ZMF-Key")
        let safe = rec.title.replacingOccurrences(of: "/", with: "-").replacingOccurrences(of: ":", with: ".")
        let dest = FileManager.default.temporaryDirectory.appendingPathComponent("ZMF \(safe).mp4")
        return try await FileDownload.run(r, to: dest, progress: progress)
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

// MARK: - Downloading

/// A download with progress, that keeps going for a while if you switch apps.
final class FileDownload: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let dest: URL
    private let progress: @Sendable (Double) -> Void
    private var continuation: CheckedContinuation<URL, Error>?
    private var finished = false

    private init(dest: URL, progress: @escaping @Sendable (Double) -> Void) {
        self.dest = dest
        self.progress = progress
    }

    static func run(_ request: URLRequest, to dest: URL, progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        let d = FileDownload(dest: dest, progress: progress)
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 60
        config.timeoutIntervalForResource = 60 * 60 * 3
        let session = URLSession(configuration: config, delegate: d, delegateQueue: nil)
        let bg = await UIApplication.shared.beginBackgroundTask(withName: "ZMF download")
        defer {
            session.finishTasksAndInvalidate()
            Task { @MainActor in UIApplication.shared.endBackgroundTask(bg) }
        }
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { c in
                d.continuation = c
                session.downloadTask(with: request).resume()
            }
        } onCancel: {
            session.invalidateAndCancel()
        }
    }

    private func complete(_ r: Result<URL, Error>) {
        guard !finished else { return }
        finished = true
        continuation?.resume(with: r)
        continuation = nil
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        guard totalBytesExpectedToWrite > 0 else { return }
        progress(Double(totalBytesWritten) / Double(totalBytesExpectedToWrite))
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let code = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 0
        if code == 401 { complete(.failure(RecorderError.badKey)); return }
        guard code == 200 else { complete(.failure(RecorderError.http(code, nil))); return }
        do {
            try? FileManager.default.removeItem(at: dest)
            try FileManager.default.moveItem(at: location, to: dest)
            complete(.success(dest))
        } catch {
            complete(.failure(error))
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error { complete(.failure(RecorderError.offline(error.localizedDescription))) }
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
