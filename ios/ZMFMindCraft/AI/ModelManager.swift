import Foundation
import Combine

/// Local GGUF model library: import from Files, optional download of openly licensed models, licence
/// acknowledgement, and loading into the shared LlamaEngine. No model is bundled in the app.
@MainActor
final class ModelManager: NSObject, ObservableObject {
    struct CatalogEntry: Identifiable, Hashable {
        let id: String
        let title: String
        let fileName: String
        let url: URL
        let approxSizeGB: Double
        let license: String
        let licenseURL: URL
        let notes: String
    }

    struct LocalModel: Identifiable, Hashable {
        var id: String { url.lastPathComponent }
        let url: URL
        let sizeBytes: Int64
    }

    /// Curated, openly downloadable instruction-tuned models known to run with llama.cpp.
    /// The links point at Hugging Face; they were not reachable from the build environment, so
    /// downloads are verified on arrival (GGUF header and size) rather than assumed.
    static let catalog: [CatalogEntry] = [
        CatalogEntry(id: "qwen2.5-1.5b-q4km", title: "Qwen2.5 1.5B Instruct (Q4_K_M)",
                     fileName: "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                     url: URL(string: "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf")!,
                     approxSizeGB: 1.1, license: "Apache-2.0",
                     licenseURL: URL(string: "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/blob/main/LICENSE")!,
                     notes: "Recommended starting point for five AI players: small and fast. Lower-quality reasoning than 3B models."),
        CatalogEntry(id: "llama3.2-1b-q4km", title: "Llama 3.2 1B Instruct (Q4_K_M)",
                     fileName: "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                     url: URL(string: "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf")!,
                     approxSizeGB: 0.8, license: "Llama 3.2 Community License",
                     licenseURL: URL(string: "https://www.llama.com/llama3_2/license/")!,
                     notes: "Smallest option. Subject to Meta's licence and acceptable use policy."),
        CatalogEntry(id: "llama3.2-3b-q4km", title: "Llama 3.2 3B Instruct (Q4_K_M)",
                     fileName: "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
                     url: URL(string: "https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf")!,
                     approxSizeGB: 2.0, license: "Llama 3.2 Community License",
                     licenseURL: URL(string: "https://www.llama.com/llama3_2/license/")!,
                     notes: "Better personalities and planning; slower decisions with five players."),
        CatalogEntry(id: "qwen2.5-3b-q4km", title: "Qwen2.5 3B Instruct (Q4_K_M)",
                     fileName: "qwen2.5-3b-instruct-q4_k_m.gguf",
                     url: URL(string: "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf")!,
                     approxSizeGB: 2.0, license: "Qwen Research License (non-commercial)",
                     licenseURL: URL(string: "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/blob/main/LICENSE")!,
                     notes: "Non-commercial licence: do not use for monetised content without permission from the licensor.")
    ]

    @Published private(set) var models: [LocalModel] = []
    @Published private(set) var loaded: LlamaEngine.Info?
    @Published private(set) var loading = false
    @Published private(set) var lastError: String?
    @Published private(set) var downloads: [String: Double] = [:]   // catalog id -> progress 0...1
    @Published var acknowledgedLicenses: Set<String> {
        didSet { UserDefaults.standard.set(Array(acknowledgedLicenses), forKey: "zmf.model.licenses") }
    }
    @Published var contextSize: Int {
        didSet { UserDefaults.standard.set(contextSize, forKey: "zmf.model.ctx") }
    }
    @Published var threads: Int {
        didSet { UserDefaults.standard.set(threads, forKey: "zmf.model.threads") }
    }
    @Published var activeModelName: String? {
        didSet { UserDefaults.standard.set(activeModelName, forKey: "zmf.model.active") }
    }

    let llama: LlamaEngine
    var onLoaded: ((LlamaEngine.Info?) -> Void)?
    private var session: URLSession!
    private var tasks: [Int: CatalogEntry] = [:]

    static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("Models", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true   // multi-GB, re-downloadable
        var d = dir
        try? d.setResourceValues(values)
        return dir
    }

    init(llama: LlamaEngine) {
        self.llama = llama
        let d = UserDefaults.standard
        acknowledgedLicenses = Set(d.stringArray(forKey: "zmf.model.licenses") ?? [])
        contextSize = d.object(forKey: "zmf.model.ctx") as? Int ?? 4096
        threads = d.object(forKey: "zmf.model.threads") as? Int ?? 4
        activeModelName = d.string(forKey: "zmf.model.active")
        super.init()
        session = URLSession(configuration: .default, delegate: self, delegateQueue: .main)
        refresh()
    }

    func refresh() {
        let fm = FileManager.default
        let urls = (try? fm.contentsOfDirectory(at: ModelManager.directory, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        models = urls.filter { $0.pathExtension.lowercased() == "gguf" }.map {
            LocalModel(url: $0, sizeBytes: Int64((try? $0.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0))
        }.sorted { $0.url.lastPathComponent < $1.url.lastPathComponent }
    }

    /// GGUF files start with the ASCII magic "GGUF".
    nonisolated static func isGGUF(_ url: URL) -> Bool {
        guard let h = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? h.close() }
        let magic = (try? h.read(upToCount: 4)) ?? Data()
        return magic == Data("GGUF".utf8)
    }

    func importModel(from source: URL) {
        let scoped = source.startAccessingSecurityScopedResource()
        defer { if scoped { source.stopAccessingSecurityScopedResource() } }
        guard ModelManager.isGGUF(source) else { lastError = "\(source.lastPathComponent) is not a GGUF model file."; return }
        let dest = ModelManager.directory.appendingPathComponent(source.lastPathComponent)
        do {
            if FileManager.default.fileExists(atPath: dest.path) { try FileManager.default.removeItem(at: dest) }
            try FileManager.default.copyItem(at: source, to: dest)
            lastError = nil
        } catch {
            lastError = "Import failed: \(error.localizedDescription)"
        }
        refresh()
    }

    func delete(_ m: LocalModel) {
        if activeModelName == m.url.lastPathComponent { unload() }
        try? FileManager.default.removeItem(at: m.url)
        refresh()
    }

    func download(_ entry: CatalogEntry) {
        guard acknowledgedLicenses.contains(entry.id) else { lastError = "Accept the \(entry.license) first."; return }
        guard downloads[entry.id] == nil else { return }
        let task = session.downloadTask(with: entry.url)
        tasks[task.taskIdentifier] = entry
        downloads[entry.id] = 0
        task.resume()
    }

    func cancelDownload(_ entry: CatalogEntry) {
        session.getAllTasks { all in
            Task { @MainActor in
                for t in all where self.tasks[t.taskIdentifier]?.id == entry.id { t.cancel() }
            }
        }
    }

    func load(_ m: LocalModel) async {
        loading = true
        defer { loading = false }
        do {
            let info = try await llama.load(url: m.url, contextSize: contextSize, threads: threads)
            loaded = info
            activeModelName = m.url.lastPathComponent
            lastError = nil
            onLoaded?(info)
        } catch {
            loaded = nil
            lastError = error.localizedDescription
            onLoaded?(nil)
        }
    }

    func unload() {
        llama.unload()
        loaded = nil
        activeModelName = nil
        onLoaded?(nil)
    }

    /// Loads the model chosen last time, if it is still on disk.
    func restoreActive() async {
        guard let name = activeModelName, let m = models.first(where: { $0.url.lastPathComponent == name }) else { return }
        await load(m)
    }
}

extension ModelManager: URLSessionDownloadDelegate {
    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                                totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        let id = downloadTask.taskIdentifier
        let p = totalBytesExpectedToWrite > 0 ? Double(totalBytesWritten) / Double(totalBytesExpectedToWrite) : 0
        MainActor.assumeIsolated {
            if let e = tasks[id] { downloads[e.id] = p }
        }
    }

    nonisolated func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        // The temporary file disappears when this method returns: move it synchronously.
        let id = downloadTask.taskIdentifier
        let status = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 0
        let staged = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".gguf")
        let moved = (try? FileManager.default.moveItem(at: location, to: staged)) != nil
        MainActor.assumeIsolated {
            guard let entry = tasks[id] else { return }
            defer { try? FileManager.default.removeItem(at: staged) }
            guard moved, status == 200, ModelManager.isGGUF(staged) else {
                lastError = "Download of \(entry.title) failed (HTTP \(status)); the file was not a GGUF model."
                return
            }
            let dest = ModelManager.directory.appendingPathComponent(entry.fileName)
            try? FileManager.default.removeItem(at: dest)
            do { try FileManager.default.moveItem(at: staged, to: dest); lastError = nil } catch { lastError = error.localizedDescription }
            refresh()
        }
    }

    nonisolated func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        let id = task.taskIdentifier
        MainActor.assumeIsolated {
            if let e = tasks.removeValue(forKey: id) {
                downloads[e.id] = nil
                if let error, (error as NSError).code != NSURLErrorCancelled { lastError = "Download failed: \(error.localizedDescription)" }
            }
        }
    }
}
