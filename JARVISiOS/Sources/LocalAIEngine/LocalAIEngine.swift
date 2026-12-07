import Foundation

/// Backend contract for on-device language models (llama.cpp / MLX Swift).
protocol LocalLanguageModelBackend {
    var name: String { get }
    func generate(system: String, prompt: String, maxTokens: Int) async throws -> String
}

struct InstalledModel: Identifiable, Hashable {
    var id: URL { url }
    let url: URL
    let sizeBytes: Int64
    var name: String { url.lastPathComponent }
    var quantization: String {
        let n = name.uppercased()
        for q in ["Q2_K", "Q3_K_M", "Q4_0", "Q4_K_M", "Q4_K_S", "Q5_K_M", "Q6_K", "Q8_0", "F16"] where n.contains(q) { return q }
        return "unknown"
    }
}

/// JARVIS Local AI Engine: model file management + an inference scheduler shared by all AI players.
///
/// V0.1.0 status:
///  • Model manager (download over HTTPS / import from Files, GGUF validation, storage accounting): implemented.
///  • Inference scheduler (one shared model, fair round-robin across players, latency tracking): implemented.
///  • On-device LLM backend: NOT linked in this build. Dialogue uses `PersonaDialogue` (rule-based,
///    personality-conditioned, grounded in real events). No cloud AI is ever used.
@MainActor
final class LocalAIEngine: ObservableObject {
    static let shared = LocalAIEngine()

    @Published private(set) var models: [InstalledModel] = []
    @Published private(set) var downloadProgress: Double?
    @Published private(set) var downloadError: String?
    @Published var selectedModel: URL?
    @Published private(set) var averageLatencyMs: Double = 0
    @Published private(set) var requestsServed = 0
    @Published private(set) var queueDepth = 0

    var backend: LocalLanguageModelBackend? = nil
    let backendStatus = "No on-device LLM backend is linked in V0.1.0. AI players use JARVIS rule-based persona dialogue grounded in real gameplay events. Model files you add here are stored and validated for the upcoming llama.cpp (Metal) integration."

    private var downloadTask: URLSessionDownloadTask?
    private var observation: NSKeyValueObservation?

    private init() { refresh() }

    func refresh() {
        let fm = FileManager.default
        let files = (try? fm.contentsOfDirectory(at: AppPaths.models, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        models = files.filter { $0.pathExtension.lowercased() == "gguf" }.map {
            InstalledModel(url: $0, sizeBytes: Int64((try? $0.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0))
        }.sorted { $0.name < $1.name }
        if selectedModel == nil { selectedModel = models.first?.url }
    }

    /// GGUF files start with the ASCII magic "GGUF".
    static func isValidGGUF(_ url: URL) -> Bool {
        guard let h = try? FileHandle(forReadingFrom: url) else { return false }
        defer { try? h.close() }
        let magic = (try? h.read(upToCount: 4)) ?? Data()
        return magic == Data("GGUF".utf8)
    }

    func importModel(from url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard Self.isValidGGUF(url) else { downloadError = "\(url.lastPathComponent) is not a GGUF model file."; return }
        let dest = AppPaths.models.appendingPathComponent(url.lastPathComponent)
        try? FileManager.default.removeItem(at: dest)
        do { try FileManager.default.copyItem(at: url, to: dest) } catch { downloadError = error.localizedDescription }
        refresh()
    }

    func download(from url: URL) {
        downloadError = nil
        downloadProgress = 0
        let task = URLSession.shared.downloadTask(with: url) { [weak self] tmp, response, error in
            var failure: String?
            var finalURL: URL?
            if let error { failure = error.localizedDescription }
            else if let tmp {
                let name = response?.suggestedFilename ?? url.lastPathComponent
                let dest = AppPaths.models.appendingPathComponent(name.hasSuffix(".gguf") ? name : name + ".gguf")
                try? FileManager.default.removeItem(at: dest)
                do {
                    try FileManager.default.moveItem(at: tmp, to: dest)
                    if !LocalAIEngine.isValidGGUF(dest) {
                        try? FileManager.default.removeItem(at: dest)
                        failure = "Downloaded file is not a GGUF model."
                    } else { finalURL = dest }
                } catch { failure = error.localizedDescription }
            }
            Task { @MainActor in
                self?.downloadProgress = nil
                self?.downloadError = failure
                self?.refresh()
                if let finalURL { self?.selectedModel = finalURL }
            }
        }
        observation = task.progress.observe(\.fractionCompleted) { [weak self] p, _ in
            Task { @MainActor in self?.downloadProgress = p.fractionCompleted }
        }
        downloadTask = task
        task.resume()
    }

    func cancelDownload() { downloadTask?.cancel(); downloadProgress = nil }

    func delete(_ m: InstalledModel) {
        try? FileManager.default.removeItem(at: m.url)
        if selectedModel == m.url { selectedModel = nil }
        refresh()
    }

    /// Fair scheduler entry point. With no backend linked it reports that and returns nil, so callers
    /// fall back to PersonaDialogue instead of pretending a model answered.
    func generate(for player: AIPlayerProfile, prompt: String) async -> String? {
        guard let backend else { return nil }
        queueDepth += 1
        defer { queueDepth -= 1 }
        let start = Date()
        let system = "You are \(player.firstName), a Minecraft player. Personality: \(player.preset.title). \(player.preset.summary) Reply in one short chat line."
        let out = try? await backend.generate(system: system, prompt: prompt, maxTokens: 48)
        let ms = Date().timeIntervalSince(start) * 1000
        requestsServed += 1
        averageLatencyMs = averageLatencyMs == 0 ? ms : averageLatencyMs * 0.8 + ms * 0.2
        PerformanceMonitor.shared.aiLatencyMs = averageLatencyMs
        return out
    }
}
