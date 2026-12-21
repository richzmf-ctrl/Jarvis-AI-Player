import SwiftUI
import AVKit

enum LiveSource: Hashable {
    case pc
    case camera(id: String, label: String)

    var isPC: Bool { if case .pc = self { return true } else { return false } }
}

enum SoundChoice: String, CaseIterable, Identifiable {
    case pc, mic, none
    var id: String { rawValue }
    var label: String {
        switch self {
        case .pc: return "PC sound"
        case .mic: return "My mic"
        case .none: return "No sound"
        }
    }
}

// MARK: - Live session (the iPhone is the recorder)

@MainActor
final class LiveSession: ObservableObject {
    @Published var preview: UIImage?
    @Published var connected = false
    @Published var recording = false
    @Published var startedAt: Date?
    @Published var fps = 0.0
    @Published var mbps = 0.0
    @Published var pcSound: String?
    @Published var error: String?
    @Published var notice: String?
    @Published var saving = false

    let core = CaptureCore()
    private var stream: LiveStream?
    private var mic: MicCapture?
    private var pollTask: Task<Void, Never>?
    private var retryTask: Task<Void, Never>?
    private var frameTimes: [Date] = []
    private var byteCount = 0
    private var byteStart = Date()
    private var wanted: (() -> Void)?

    // MARK: Connect

    func connectPC(_ rec: RecorderClient, preset: String, sound: SoundChoice) {
        disconnect()
        let q = [URLQueryItem(name: "preset", value: preset), URLQueryItem(name: "audio", value: sound == .pc ? "1" : "0")]
        guard let req = rec.authorized("/api/live/stream", q) else {
            error = RecorderError.notConfigured.localizedDescription
            return
        }
        wanted = { [weak self, weak rec] in if let rec { self?.connectPC(rec, preset: preset, sound: sound) } }
        let core = self.core
        let s = LiveStream(request: req) { [weak self] ev in
            switch ev {
            case .video(let d, let ts):
                core.queue.async {
                    if let img = core.video(d, pcTime: ts) {
                        let ui = UIImage(cgImage: img)
                        Task { @MainActor in self?.gotFrame(ui, bytes: d.count) }
                    }
                }
            case .audio(let d, let ts):
                core.queue.async { core.pcAudio(d, pcTime: ts) }
                Task { @MainActor in self?.byteCount += d.count }
            case .info(let info):
                Task { @MainActor in
                    self?.pcSound = (info["audio"] as? Bool ?? false) ? (info["audioDevice"] as? String ?? "PC sound") : nil
                }
            case .ended(let e):
                Task { @MainActor in self?.ended(e) }
            }
        }
        stream = s
        core.resetClock()
        s.start()
    }

    func connectCamera(_ client: DirectorClient, cameraId: String) {
        disconnect()
        wanted = { [weak self, weak client] in if let client { self?.connectCamera(client, cameraId: cameraId) } }
        let core = self.core
        pollTask = Task { [weak self] in
            while !Task.isCancelled {
                let q = [URLQueryItem(name: "cam", value: cameraId), URLQueryItem(name: "t", value: "latest")]
                if let d = try? await client.requestData("/api/frame", q) {
                    let img: UIImage? = await withCheckedContinuation { c in
                        core.queue.async { c.resume(returning: core.video(d, pcTime: nil).map { UIImage(cgImage: $0) }) }
                    }
                    if let img { self?.gotFrame(img, bytes: d.count) }
                } else {
                    self?.connected = false
                    self?.error = client.lastError ?? "Can't reach Minecraft on your PC."
                    try? await Task.sleep(for: .seconds(1))
                }
                try? await Task.sleep(for: .milliseconds(150))
            }
        }
    }

    func disconnect() {
        wanted = nil
        retryTask?.cancel()
        stream?.cancel()
        stream = nil
        pollTask?.cancel()
        pollTask = nil
        connected = false
    }

    private func gotFrame(_ img: UIImage, bytes: Int) {
        preview = img
        connected = true
        error = nil
        let now = Date()
        frameTimes.append(now)
        frameTimes.removeAll { now.timeIntervalSince($0) > 2 }
        fps = Double(frameTimes.count) / 2
        byteCount += bytes
        let dt = now.timeIntervalSince(byteStart)
        if dt >= 2 {
            mbps = Double(byteCount) * 8 / dt / 1_000_000
            byteCount = 0
            byteStart = now
        }
    }

    private func ended(_ e: Error?) {
        guard stream != nil else { return }
        stream = nil
        connected = false
        error = (e?.localizedDescription ?? "Lost the PC.") + (recording ? " Still recording, reconnecting…" : " Reconnecting…")
        if case RecorderError.badKey? = e { return }
        retryTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled else { return }
            self?.wanted?()
        }
    }

    // MARK: Record

    func startRecording(sound: SoundChoice) async {
        notice = nil
        var kind: AudioKind = .none
        if sound == .mic {
            if await MicCapture.requestAccess() {
                let m = MicCapture(core: core)
                if m.start() { mic = m; kind = .mic }
            } else {
                error = "Microphone access is off. Turn it on in Settings › ZMF Director."
            }
        } else if sound == .pc && pcSound != nil {
            kind = .pcStereo
        }
        let url = LocalLibrary.newURL()
        core.startRecording(to: url, audio: kind)
        recording = true
        startedAt = Date()
        UIApplication.shared.isIdleTimerDisabled = true
    }

    /// Stops and returns the finished file.
    func stopRecording() async -> URL? {
        guard recording else { return nil }
        saving = true
        defer { saving = false }
        let bg = UIApplication.shared.beginBackgroundTask(withName: "ZMF finish video")
        defer { UIApplication.shared.endBackgroundTask(bg) }
        let (url, err) = await core.stopRecording()
        mic?.stop()
        mic = nil
        recording = false
        startedAt = nil
        if let err { error = err }
        return url
    }
}

// MARK: - Recordings kept on this iPhone

enum LocalLibrary {
    static var folder: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir = docs.appendingPathComponent("Recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func newURL() -> URL {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd HH.mm.ss"
        return folder.appendingPathComponent("ZMF \(f.string(from: Date())).mp4")
    }

    struct Item: Identifiable, Hashable {
        let url: URL
        let size: Int64
        let date: Date
        var id: URL { url }
        var name: String { url.deletingPathExtension().lastPathComponent }
    }

    static func list() -> [Item] {
        let keys: [URLResourceKey] = [.fileSizeKey, .creationDateKey]
        let urls = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: keys)) ?? []
        return urls.filter { $0.pathExtension == "mp4" }.compactMap { u in
            let v = try? u.resourceValues(forKeys: Set(keys))
            return Item(url: u, size: Int64(v?.fileSize ?? 0), date: v?.creationDate ?? .distantPast)
        }
        .sorted { $0.date > $1.date }
    }
}

// MARK: - Screen

/// Watch the PC (or a Minecraft camera) live and record it on this iPhone, then save to Photos for CapCut.
struct StudioView: View {
    @EnvironmentObject var rec: RecorderClient
    @EnvironmentObject var client: DirectorClient
    @Environment(\.scenePhase) private var scenePhase
    var source: LiveSource = .pc
    var onSettings: (() -> Void)? = nil

    @StateObject private var live = LiveSession()
    @AppStorage("autoSave") private var autoSave = true
    @AppStorage("livePreset") private var preset = "standard"
    @AppStorage("liveSound") private var soundRaw = SoundChoice.pc.rawValue
    @State private var items: [LocalLibrary.Item] = []
    @State private var saved: Set<URL> = []
    @State private var savingItem: URL?
    @State private var watching: LocalLibrary.Item?
    @State private var sharing: URL?
    @State private var deleting: LocalLibrary.Item?
    @State private var devices: LDevices?
    @State private var showPCSettings = false

    private var sound: SoundChoice {
        let s = SoundChoice(rawValue: soundRaw) ?? .pc
        return (!source.isPC && s == .pc) ? .mic : s
    }

    private var title: String {
        switch source {
        case .pc: return "Record PC"
        case .camera(_, let label): return label
        }
    }

    var body: some View {
        List {
            Section { previewCard }
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 6, leading: 12, bottom: 6, trailing: 12))

            Section { recordControls }

            Section {
                if source.isPC {
                    Picker("Picture", selection: $preset) {
                        Text("Data saver").tag("datasaver")
                        Text("Standard").tag("standard")
                        Text("Sharp").tag("sharp")
                    }
                    .pickerStyle(.segmented)
                }
                Picker("Sound", selection: $soundRaw) {
                    ForEach(source.isPC ? SoundChoice.allCases : [.mic, .none]) { Text($0.label).tag($0.rawValue) }
                }
                .pickerStyle(.segmented)
                Toggle("Save to Photos when I stop", isOn: $autoSave)
                if source.isPC {
                    DisclosureGroup("PC sound settings", isExpanded: $showPCSettings) { pcSoundSettings }
                }
            } header: {
                Text("Recording")
            } footer: {
                Text(source.isPC
                     ? "Your iPhone records and encodes the video. The PC only streams its screen and isn't recording anything. Data saver: 540p, about 4 Mbit/s. Standard: 720p, about 10. Sharp: 1080p, about 25 on Wi-Fi."
                     : "Your iPhone records this camera as it updates. Minecraft cameras refresh every second or so, so the result looks like a slideshow.")
            }
            .disabled(live.recording)

            Section {
                if items.isEmpty {
                    Text("Nothing recorded yet.").font(.footnote).foregroundStyle(.secondary)
                }
                ForEach(items) { row($0) }
            } header: {
                Text("On this iPhone")
            } footer: {
                Text("Also in the Files app › On My iPhone › ZMF Director. In CapCut, your saved video is at the top of Recents.")
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.black)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let onSettings {
                ToolbarItem(placement: .topBarLeading) {
                    Button(action: onSettings) { Image(systemName: "gearshape.fill") }
                }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button { CapCut.open() } label: { Label("CapCut", systemImage: "scissors") }
            }
        }
        .onAppear {
            items = LocalLibrary.list()
            connect()
            UIApplication.shared.isIdleTimerDisabled = true
        }
        .onDisappear {
            if live.recording { Task { await stop() } }
            live.disconnect()
            UIApplication.shared.isIdleTimerDisabled = false
        }
        .onChange(of: preset) { _, _ in connect() }
        .onChange(of: soundRaw) { _, _ in connect() }
        .onChange(of: scenePhase) { _, phase in
            // iOS pauses the connection in the background, so finish the video safely
            if phase == .background && live.recording { Task { await stop() } }
            if phase == .active && !live.connected && !live.recording { connect() }
        }
        .task { if source.isPC { await rec.refresh() } }
        .sheet(item: $watching) { PlayerSheet(url: $0.url, title: $0.name) }
        .sheet(isPresented: Binding(get: { sharing != nil }, set: { if !$0 { sharing = nil } })) {
            if let sharing { ShareSheet(items: [sharing]) }
        }
        .confirmationDialog("Delete this recording from your iPhone?", isPresented: Binding(
            get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                if let d = deleting { try? FileManager.default.removeItem(at: d.url); items = LocalLibrary.list() }
            }
        } message: {
            Text("Copies already in Photos stay.")
        }
    }

    private func connect() {
        switch source {
        case .pc: live.connectPC(rec, preset: preset, sound: sound)
        case .camera(let id, _): live.connectCamera(client, cameraId: id)
        }
    }

    // MARK: Preview

    private var previewCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            ZStack(alignment: .topLeading) {
                Group {
                    if let img = live.preview {
                        Image(uiImage: img).resizable().aspectRatio(contentMode: .fit)
                    } else {
                        Rectangle().fill(Color.white.opacity(0.05)).aspectRatio(16 / 9, contentMode: .fit)
                            .overlay {
                                VStack(spacing: 8) {
                                    ProgressView()
                                    Text(source.isPC ? "Connecting to your PC…" : "Loading camera…")
                                        .font(.caption).foregroundStyle(.secondary)
                                }
                            }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 12))

                HStack(spacing: 6) {
                    if live.recording, let start = live.startedAt {
                        TimelineView(.periodic(from: .now, by: 1)) { ctx in
                            HStack(spacing: 6) {
                                Circle().fill(.red).frame(width: 9, height: 9)
                                Text("REC \(ctx.date.timeIntervalSince(start).clock)").font(.caption.monospacedDigit().bold())
                            }
                        }
                    } else {
                        Circle().fill(live.connected ? Color.green : Color.orange).frame(width: 8, height: 8)
                        Text(live.connected ? "LIVE" : "OFFLINE").font(.caption2.bold())
                    }
                }
                .padding(.horizontal, 10).padding(.vertical, 5)
                .background(.black.opacity(0.6), in: Capsule())
                .padding(8)
            }
            if live.connected {
                Text(statsLine).font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
            }
            if let e = live.error ?? (source.isPC ? rec.lastError : nil) {
                Text(e).font(.footnote).foregroundStyle(.orange)
            }
            if let n = live.notice {
                Text(n).font(.footnote).foregroundStyle(.green)
            }
        }
    }

    private var statsLine: String {
        var parts = [String(format: "%.0f fps", live.fps)]
        if source.isPC { parts.append(String(format: "%.1f Mbit/s", live.mbps)) }
        switch sound {
        case .pc: parts.append(live.pcSound.map { "sound: \($0)" } ?? "no PC sound found")
        case .mic: parts.append("sound: your mic")
        case .none: parts.append("no sound")
        }
        return parts.joined(separator: " · ")
    }

    // MARK: Record button

    private var recordControls: some View {
        VStack(spacing: 10) {
            Button {
                Task {
                    if live.recording { await stop() } else { await live.startRecording(sound: sound) }
                }
                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
            } label: {
                ZStack {
                    Circle().stroke(Color.white.opacity(0.85), lineWidth: 4).frame(width: 84, height: 84)
                    if live.saving {
                        ProgressView().tint(.white)
                    } else if live.recording {
                        RoundedRectangle(cornerRadius: 6).fill(.red).frame(width: 32, height: 32)
                    } else {
                        Circle().fill(.red).frame(width: 66, height: 66)
                    }
                }
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(live.saving || (!live.recording && !live.connected))
            Text(live.recording ? "Recording on this iPhone. Tap to stop." : "Tap to record on this iPhone")
                .font(.caption).foregroundStyle(.secondary)
            if sound == .pc && live.connected && live.pcSound == nil && source.isPC {
                Text("No PC sound input found, so this will record without sound. See PC sound settings below.")
                    .font(.caption2).foregroundStyle(.orange).multilineTextAlignment(.center)
            }
        }
        .padding(.vertical, 6)
    }

    private func stop() async {
        guard let url = await live.stopRecording() else { items = LocalLibrary.list(); return }
        items = LocalLibrary.list()
        if autoSave, let item = items.first(where: { $0.url == url }) {
            await saveToPhotos(item)
        } else {
            live.notice = "Saved on this iPhone. Tap Save to Photos to send it to CapCut."
        }
    }

    // MARK: PC sound

    private var pcSoundSettings: some View {
        Group {
            if let devices, rec.status?.os == "windows" {
                Picker("Sound from", selection: Binding(
                    get: { devices.selected ?? "" },
                    set: { v in Task {
                        await rec.updateSettings(["audioDevice": v])
                        self.devices = await rec.devices()
                        connect()
                    } })) {
                    Text("Automatic").tag("")
                    ForEach(devices.devices, id: \.self) { Text($0).tag($0) }
                }
            } else if devices == nil {
                ProgressView()
            }
            Text("To send game sound, turn on Stereo Mix (Windows Sound settings › Recording › Show Disabled Devices) or install VB-CABLE. My mic records your voice instead.")
                .font(.caption2).foregroundStyle(.secondary)
        }
        .task(id: showPCSettings) { if showPCSettings && devices == nil { devices = await rec.devices() } }
    }

    // MARK: Rows

    private func row(_ item: LocalLibrary.Item) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Button { watching = item } label: {
                    Image(systemName: "play.rectangle.fill").font(.title2)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(item.name).font(.subheadline.bold()).lineLimit(1)
                    Text(item.size.fileSize).font(.caption).foregroundStyle(.secondary)
                }
                Spacer()
                Menu {
                    Button { watching = item } label: { Label("Watch", systemImage: "play.fill") }
                    Button { sharing = item.url } label: { Label("Share…", systemImage: "square.and.arrow.up") }
                    Button(role: .destructive) { deleting = item } label: { Label("Delete", systemImage: "trash") }
                } label: {
                    Image(systemName: "ellipsis.circle").font(.title3)
                }
            }
            if savingItem == item.url {
                ProgressView { Text("Saving to Photos…").font(.caption) }
            } else if saved.contains(item.url) {
                HStack {
                    Label("In Photos", systemImage: "checkmark.circle.fill").font(.caption).foregroundStyle(.green)
                    Spacer()
                    Button { CapCut.open() } label: { Label("Open CapCut", systemImage: "scissors") }
                        .buttonStyle(.borderedProminent).controlSize(.small)
                }
            } else {
                Button { Task { await saveToPhotos(item) } } label: {
                    Label("Save to Photos", systemImage: "square.and.arrow.down").frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered).controlSize(.small)
            }
        }
        .padding(.vertical, 4)
        .buttonStyle(.borderless)
    }

    private func saveToPhotos(_ item: LocalLibrary.Item) async {
        savingItem = item.url
        defer { savingItem = nil }
        do {
            try await Gallery.saveVideo(item.url)
            saved.insert(item.url)
            live.notice = "“\(item.name)” is in Photos. Open CapCut and it's at the top of Recents."
            UINotificationFeedbackGenerator().notificationOccurred(.success)
        } catch {
            live.error = error.localizedDescription
        }
    }
}

struct PlayerSheet: View {
    let url: URL
    let title: String
    @Environment(\.dismiss) private var dismiss
    @State private var player: AVPlayer?

    var body: some View {
        NavigationStack {
            VideoPlayer(player: player)
                .ignoresSafeArea(edges: .bottom)
                .background(Color.black)
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }
        .onAppear { player = AVPlayer(url: url); player?.play() }
        .onDisappear { player?.pause() }
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
