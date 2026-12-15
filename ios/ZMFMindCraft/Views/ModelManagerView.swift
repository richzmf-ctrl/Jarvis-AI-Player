import SwiftUI
import UniformTypeIdentifiers

struct ModelManagerView: View {
    @EnvironmentObject var models: ModelManager
    @EnvironmentObject var model: AppModel
    @State private var importing = false
    @State private var testOutput: String?

    var body: some View {
        List {
            Section("Loaded model") {
                if let info = models.loaded {
                    KeyValueRow(key: "Name", value: info.name)
                    KeyValueRow(key: "Architecture", value: info.description)
                    KeyValueRow(key: "Size", value: ByteCountFormatter.string(fromByteCount: Int64(info.sizeBytes), countStyle: .file))
                    KeyValueRow(key: "Parameters", value: String(format: "%.2f B", Double(info.parameters) / 1e9))
                    KeyValueRow(key: "Context", value: "\(info.contextSize) tokens")
                    KeyValueRow(key: "GPU layers", value: info.gpuLayers < 0 ? "all (Metal)" : "\(info.gpuLayers) (CPU)")
                    AsyncButton(action: test) { Label("Test generation", systemImage: "text.bubble") }
                    if let testOutput { Text(testOutput).font(.caption.monospaced()) }
                    Button("Unload", role: .destructive) { models.unload() }
                } else {
                    Text(models.loading ? "Loading…" : "No model loaded. AI players use the rule-based planner and stay quiet in chat until a model is loaded.")
                        .font(.callout).foregroundStyle(.secondary)
                }
                if let e = models.lastError { Text(e).font(.caption).foregroundStyle(.red) }
            }
            Section("On this iPhone") {
                ForEach(models.models) { m in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(m.url.lastPathComponent).font(.callout)
                            Text(ByteCountFormatter.string(fromByteCount: m.sizeBytes, countStyle: .file)).font(.caption).foregroundStyle(.secondary)
                        }
                        Spacer()
                        if models.activeModelName == m.url.lastPathComponent && models.loaded != nil {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                        } else {
                            AsyncButton(action: { await models.load(m) }) { Text("Load") }.buttonStyle(.bordered).disabled(models.loading)
                        }
                    }.swipeActions { Button(role: .destructive) { models.delete(m) } label: { Label("Delete", systemImage: "trash") } }
                }
                Button { importing = true } label: { Label("Import GGUF from Files", systemImage: "square.and.arrow.down") }
            }
            Section {
                ForEach(ModelManager.catalog) { e in
                    VStack(alignment: .leading, spacing: 6) {
                        Text(e.title).bold()
                        Text("≈ \(String(format: "%.1f", e.approxSizeGB)) GB · \(e.license)").font(.caption)
                        Text(e.notes).font(.caption).foregroundStyle(.secondary)
                        Link("Read the licence", destination: e.licenseURL).font(.caption)
                        Toggle("I accept the \(e.license)", isOn: Binding(get: { models.acknowledgedLicenses.contains(e.id) }, set: { on in
                            if on { models.acknowledgedLicenses.insert(e.id) } else { models.acknowledgedLicenses.remove(e.id) }
                        })).font(.caption)
                        if let p = models.downloads[e.id] {
                            ProgressView(value: p) { Text("Downloading \(Int(p * 100))%").font(.caption) }
                            Button("Cancel download") { models.cancelDownload(e) }.font(.caption)
                        } else if models.models.contains(where: { $0.url.lastPathComponent == e.fileName }) {
                            Text("Downloaded").font(.caption).foregroundStyle(.green)
                        } else {
                            Button { models.download(e) } label: { Label("Download", systemImage: "icloud.and.arrow.down") }
                                .disabled(!models.acknowledgedLicenses.contains(e.id))
                        }
                    }.padding(.vertical, 4)
                }
            } header: { Text("Download a model") } footer: {
                Text("Models download from Hugging Face directly to this iPhone and run fully offline. Links were not reachable from the build environment; each download is checked for a valid GGUF header before use.")
            }
            Section("Inference settings (apply on next load)") {
                Stepper("Context \(models.contextSize) tokens", value: $models.contextSize, in: 1024...8192, step: 1024)
                Stepper("CPU threads \(models.threads)", value: $models.threads, in: 1...6)
                Text("Larger context uses more memory. On an 8 GB iPhone, a 1–3B model at Q4 with 4096 context is the intended range; larger models may be terminated by iOS for memory use.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Model Manager")
        .fileImporter(isPresented: $importing, allowedContentTypes: [UTType(filenameExtension: "gguf") ?? .data, .data]) { result in
            if case .success(let url) = result { models.importModel(from: url) }
        }
        .onAppear { models.refresh() }
    }

    private func test() async {
        do {
            let r = try await models.llama.complete(messages: [(role: "user", content: "In one short sentence, what is your first move in a new Minecraft world?")],
                                                    grammar: nil, maxTokens: 48, temperature: 0.7)
            let tps = r.generateMs > 0 ? Double(r.tokens) / (r.generateMs / 1000) : 0
            testOutput = "\(r.text.trimmingCharacters(in: .whitespacesAndNewlines))\n— \(r.tokens) tokens, prompt \(Int(r.promptMs)) ms, \(String(format: "%.1f", tps)) tokens/s"
        } catch { testOutput = error.localizedDescription }
    }
}
