import Foundation

/// On-device inference through llama.cpp (Metal on device). One model is shared by every AI player;
/// the engine's InferenceScheduler serialises requests, and this class runs them one at a time on a
/// dedicated queue.
final class LlamaEngine: @unchecked Sendable {
    struct Info: Equatable {
        var name: String
        var description: String
        var sizeBytes: UInt64
        var parameters: UInt64
        var contextSize: Int
        var gpuLayers: Int
    }

    struct Completion {
        var text: String
        var promptTokens: Int
        var tokens: Int
        var promptMs: Double
        var generateMs: Double
        var status: Int32
    }

    enum LlamaError: LocalizedError {
        case noModel, load(String), generation(String)
        var errorDescription: String? {
            switch self {
            case .noModel: return "No language model is loaded. Import or download a GGUF model in Model Manager."
            case .load(let m): return "Model failed to load: \(m)"
            case .generation(let m): return "Generation failed: \(m)"
            }
        }
    }

    private let queue = DispatchQueue(label: "zmf.llama", qos: .userInitiated)
    private let lock = NSLock()
    private var _handle: OpaquePointer?
    private var _info: Info?
    private var handle: OpaquePointer? {
        get { lock.lock(); defer { lock.unlock() }; return _handle }
        set { lock.lock(); _handle = newValue; lock.unlock() }
    }
    var info: Info? {
        get { lock.lock(); defer { lock.unlock() }; return _info }
        set { lock.lock(); _info = newValue; lock.unlock() }
    }

    var isLoaded: Bool { handle != nil }

    static var runningOnSimulator: Bool {
        #if targetEnvironment(simulator)
        return true
        #else
        return false
        #endif
    }

    func load(url: URL, contextSize: Int, threads: Int) async throws -> Info {
        try await withCheckedThrowingContinuation { cont in
            queue.async {
                if let old = self.handle { self.handle = nil; self.info = nil; zmf_llm_free(old) }
                var p = zmf_llm_default_load_params()
                p.n_ctx = Int32(contextSize)
                p.n_batch = 512
                p.n_threads = Int32(threads)
                // The simulator's Metal implementation lacks features ggml-metal needs; use CPU there.
                p.n_gpu_layers = LlamaEngine.runningOnSimulator ? 0 : -1
                p.use_mmap = true
                var err = [CChar](repeating: 0, count: 512)
                let h = url.path.withCString { path in zmf_llm_load(path, p, &err, Int32(err.count)) }
                guard let h else {
                    cont.resume(throwing: LlamaError.load(String(cString: err)))
                    return
                }
                var desc = [CChar](repeating: 0, count: 256)
                _ = zmf_llm_describe(h, &desc, Int32(desc.count))
                let info = Info(name: url.deletingPathExtension().lastPathComponent,
                                description: String(cString: desc),
                                sizeBytes: zmf_llm_size_bytes(h),
                                parameters: zmf_llm_n_params(h),
                                contextSize: Int(zmf_llm_n_ctx(h)),
                                gpuLayers: Int(p.n_gpu_layers))
                self.handle = h
                self.info = info
                cont.resume(returning: info)
            }
        }
    }

    func unload() {
        queue.async {
            let old = self.handle
            self.handle = nil
            self.info = nil
            if let old { zmf_llm_free(old) }
        }
    }

    /// Stops the running generation at the next token (thermal emergency, app suspension).
    func cancel() {
        // Deliberately not on `queue`: that queue is busy running the generation.
        if let h = handle { zmf_llm_cancel(h) }
    }

    func complete(messages: [(role: String, content: String)], grammar: String?, maxTokens: Int,
                  temperature: Double, seed: UInt32 = 0) async throws -> Completion {
        try await withCheckedThrowingContinuation { cont in
            queue.async {
                guard let h = self.handle else { cont.resume(throwing: LlamaError.noModel); return }
                // Keep C strings alive for the duration of the call.
                let roles = messages.map { strdup($0.role) }
                let contents = messages.map { strdup($0.content) }
                let g = grammar.flatMap { $0.isEmpty ? nil : strdup($0) }
                defer { roles.forEach { free($0) }; contents.forEach { free($0) }; free(g) }
                var cmsgs = (0..<messages.count).map { i in
                    zmf_llm_message(role: UnsafePointer(roles[i]), content: UnsafePointer(contents[i]))
                }
                var result = cmsgs.withUnsafeMutableBufferPointer { buf -> zmf_llm_result in
                    var req = zmf_llm_request()
                    req.messages = UnsafePointer(buf.baseAddress)
                    req.n_messages = Int32(buf.count)
                    req.grammar = UnsafePointer(g)
                    req.max_tokens = Int32(maxTokens)
                    req.temperature = Float(temperature)
                    req.top_k = 40
                    req.top_p = 0.95
                    req.repeat_penalty = 1.1
                    req.seed = seed == 0 ? UInt32.random(in: 1...UInt32.max) : seed
                    return zmf_llm_complete(h, &req)
                }
                defer { zmf_llm_result_free(&result) }
                let text = result.text.map { String(cString: $0) } ?? ""
                if result.status < 0 {
                    let msg = withUnsafeBytes(of: result.error) { raw in
                        String(decoding: raw.prefix(while: { $0 != 0 }), as: UTF8.self)
                    }
                    cont.resume(throwing: LlamaError.generation(msg))
                    return
                }
                cont.resume(returning: Completion(text: text, promptTokens: Int(result.prompt_tokens),
                                                  tokens: Int(result.completion_tokens), promptMs: result.prompt_ms,
                                                  generateMs: result.generate_ms, status: result.status))
            }
        }
    }
}
