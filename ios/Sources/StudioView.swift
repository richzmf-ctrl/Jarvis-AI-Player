import SwiftUI
import AVKit

/// Record your PC from the iPhone, then put the video in Photos for CapCut.
struct StudioView: View {
    @EnvironmentObject var rec: RecorderClient
    var onSettings: (() -> Void)? = nil

    @AppStorage("autoSave") private var autoSave = true
    @State private var clipName = ""
    @State private var busy = false
    @State private var peek: UIImage?
    @State private var peeking = false
    @State private var devices: RDevices?
    @State private var showSettings = false
    @State private var transfers: [String: Double] = [:]   // id -> download progress
    @State private var saved: Set<String> = []
    @State private var notice: String?
    @State private var waitingFor: String?                 // auto-save this id once it's ready
    @State private var watching: RRecording?
    @State private var shareURL: URL?
    @State private var deleting: RRecording?
    @State private var renaming: RRecording?
    @State private var newName = ""

    private var recording: Bool { rec.status?.recording ?? false }

    var body: some View {
        List {
            Section { statusCard }
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets(top: 6, leading: 12, bottom: 6, trailing: 12))

            Section { recordControls }

            Section {
                DisclosureGroup("Recording settings", isExpanded: $showSettings) { settings }
            }

            Section {
                if rec.recordings.isEmpty {
                    Text("Nothing recorded yet. Tap the red button and play.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
                ForEach(rec.recordings) { r in row(r) }
            } header: {
                Text("On your PC")
            } footer: {
                Text("Save to Photos, then open CapCut: your video is at the top of Recents.")
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.black)
        .navigationTitle("PC Recorder")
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
        .refreshable { await rec.refresh(); await rec.refreshList() }
        .task { await poll() }
        .sheet(item: $watching) { r in
            if let u = rec.fileURL(r.id) {
                PlayerSheet(url: u, title: r.title)
            }
        }
        .sheet(isPresented: Binding(get: { shareURL != nil }, set: { if !$0 { shareURL = nil } })) {
            if let shareURL { ShareSheet(items: [shareURL]) }
        }
        .confirmationDialog("Delete this recording from your PC?", isPresented: Binding(
            get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                if let d = deleting { Task { await rec.delete(d.id) } }
            }
        } message: {
            Text("Copies already in Photos stay.")
        }
        .alert("Name this recording", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
            TextField("Name", text: $newName)
            Button("Save") { if let r = renaming { Task { await rec.rename(r.id, to: newName) } } }
            Button("Cancel", role: .cancel) {}
        }
    }

    // MARK: Status

    private var statusCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            ZStack(alignment: .topLeading) {
                Group {
                    if let peek {
                        Image(uiImage: peek).resizable().aspectRatio(contentMode: .fit)
                    } else {
                        Rectangle().fill(Color.white.opacity(0.05)).aspectRatio(16 / 9, contentMode: .fit)
                            .overlay {
                                VStack(spacing: 6) {
                                    Image(systemName: "display").font(.largeTitle).foregroundStyle(.secondary)
                                    Text("Tap Peek to see your PC's screen").font(.caption).foregroundStyle(.secondary)
                                }
                            }
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 12))
                if recording {
                    TimelineView(.periodic(from: .now, by: 1)) { _ in
                        HStack(spacing: 6) {
                            Circle().fill(.red).frame(width: 9, height: 9)
                            Text("REC \(elapsed.clock)").font(.caption.monospacedDigit().bold())
                            if let b = rec.status?.bytes { Text(b.fileSize).font(.caption2).foregroundStyle(.white.opacity(0.7)) }
                        }
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(.black.opacity(0.6), in: Capsule())
                        .padding(8)
                    }
                }
            }
            HStack {
                Circle().fill(rec.status == nil ? Color.orange : Color.green).frame(width: 8, height: 8)
                VStack(alignment: .leading, spacing: 1) {
                    Text(rec.status?.name ?? (rec.configured ? rec.host : "Not set up"))
                        .font(.subheadline.bold())
                    Text(subtitle).font(.caption2).foregroundStyle(.secondary).lineLimit(3)
                }
                Spacer()
                Button {
                    Task { peeking = true; if let img = await rec.snapshot() { peek = img }; peeking = false }
                } label: {
                    if peeking { ProgressView() } else { Label("Peek", systemImage: "eye") }
                }
                .buttonStyle(.bordered)
                .disabled(rec.status == nil || peeking)
            }
            if let err = rec.lastError ?? nonEmpty(rec.status?.lastError) {
                Text(err).font(.footnote).foregroundStyle(.orange)
            }
            if let notice {
                Text(notice).font(.footnote).foregroundStyle(.green)
            }
        }
    }

    private func nonEmpty(_ s: String?) -> String? { (s?.isEmpty ?? true) ? nil : s }

    private var subtitle: String {
        guard let s = rec.status else { return rec.configured ? "Connecting to ZMF Companion…" : "Scan the QR code from ZMF Companion on your PC." }
        if !s.ffmpeg { return "ffmpeg is missing on the PC. Put ffmpeg.exe next to ZMF Companion." }
        let audio = recording ? (s.recAudio?.isEmpty == false ? "with sound" : "no sound")
                              : (s.audio ? "sound on" : "sound off")
        return "\(encoderName(s.encoder)) · \(s.quality.capitalized) · \(s.fps) fps · \(audio)"
    }

    private func encoderName(_ e: String) -> String {
        switch e {
        case "h264_nvenc": return "NVIDIA encoder"
        case "h264_qsv": return "Intel encoder"
        case "h264_amf": return "AMD encoder"
        case "h264_videotoolbox": return "Mac encoder"
        default: return "CPU encoder"
        }
    }

    private var elapsed: Double {
        (rec.status?.elapsed ?? 0) + Date().timeIntervalSince(rec.statusAt)
    }

    // MARK: Record button

    private var recordControls: some View {
        VStack(spacing: 14) {
            if !recording {
                TextField("Clip name (optional)", text: $clipName)
                    .textFieldStyle(.roundedBorder)
            }
            Button {
                Task { await toggle() }
            } label: {
                ZStack {
                    Circle().stroke(Color.white.opacity(0.85), lineWidth: 4).frame(width: 84, height: 84)
                    if busy {
                        ProgressView().tint(.white)
                    } else if recording {
                        RoundedRectangle(cornerRadius: 6).fill(.red).frame(width: 32, height: 32)
                    } else {
                        Circle().fill(.red).frame(width: 66, height: 66)
                    }
                }
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(busy || rec.status == nil || rec.status?.ffmpeg == false)
            Text(recording ? "Tap to stop" : "Tap to record your PC")
                .font(.caption).foregroundStyle(.secondary)
            Toggle("Save to Photos when I stop", isOn: $autoSave)
                .font(.subheadline)
        }
        .padding(.vertical, 6)
    }

    private func toggle() async {
        busy = true
        defer { busy = false }
        notice = nil
        let gen = UIImpactFeedbackGenerator(style: .medium)
        gen.impactOccurred()
        if recording {
            let id = rec.status?.id
            await rec.stop()
            if autoSave, let id = id ?? rec.status?.lastId { waitingFor = id; notice = "Finishing the video on your PC…" }
        } else {
            await rec.start(title: clipName.trimmingCharacters(in: .whitespacesAndNewlines))
            clipName = ""
        }
    }

    // MARK: Settings

    private var settings: some View {
        Group {
            Picker("Quality", selection: Binding(
                get: { rec.status?.quality ?? "high" },
                set: { v in Task { await rec.updateSettings(["quality": v]) } })) {
                Text("High").tag("high")
                Text("Balanced").tag("balanced")
                Text("Light (old PCs)").tag("light")
            }
            Picker("Frame rate", selection: Binding(
                get: { rec.status?.fps ?? 30 },
                set: { v in Task { await rec.updateSettings(["fps": v]) } })) {
                Text("30 fps").tag(30)
                Text("60 fps").tag(60)
            }
            .pickerStyle(.segmented)
            Toggle("Record PC sound", isOn: Binding(
                get: { rec.status?.audio ?? true },
                set: { v in Task { await rec.updateSettings(["audio": v]) } }))
            if let devices, rec.status?.os == "windows" {
                Picker("Sound from", selection: Binding(
                    get: { devices.selected },
                    set: { v in Task { await rec.updateSettings(["audioDevice": v]); self.devices = await rec.devices() } })) {
                    Text("Automatic").tag("")
                    ForEach(devices.devices, id: \.self) { Text($0).tag($0) }
                }
                if devices.devices.isEmpty {
                    Text("No sound inputs found. To record game sound, turn on Stereo Mix in Windows Sound settings › Recording, or install VB-CABLE.")
                        .font(.caption2).foregroundStyle(.secondary)
                }
            }
            Text("Settings apply to your next recording. Changes are saved on the PC.")
                .font(.caption2).foregroundStyle(.secondary)
        }
        .disabled(recording || rec.status == nil)
        .task(id: showSettings) { if showSettings && devices == nil { devices = await rec.devices() } }
    }

    // MARK: Rows

    @ViewBuilder
    private func row(_ r: RRecording) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 12) {
                AsyncImage(url: r.ready ? rec.thumbURL(r.id) : nil) { img in
                    img.resizable().aspectRatio(16 / 9, contentMode: .fill)
                } placeholder: {
                    Rectangle().fill(Color.white.opacity(0.06))
                        .overlay { if !r.ready && r.error == nil { ProgressView() } }
                }
                .frame(width: 96, height: 54)
                .clipShape(RoundedRectangle(cornerRadius: 6))
                .onTapGesture { if r.ready { watching = r } }

                VStack(alignment: .leading, spacing: 3) {
                    Text(r.title).font(.subheadline.bold()).lineLimit(1)
                    if let e = r.error {
                        Text(e).font(.caption2).foregroundStyle(.orange).lineLimit(2)
                    } else if r.ready {
                        Text("\(r.duration.clock) · \(r.size.fileSize)").font(.caption).foregroundStyle(.secondary)
                    } else {
                        Text("Finishing on your PC…").font(.caption).foregroundStyle(.secondary)
                    }
                }
                Spacer()
                Menu {
                    Button { watching = r } label: { Label("Watch", systemImage: "play.fill") }.disabled(!r.ready)
                    Button { Task { await share(r) } } label: { Label("Share…", systemImage: "square.and.arrow.up") }.disabled(!r.ready)
                    Button { newName = r.name ?? ""; renaming = r } label: { Label("Rename", systemImage: "pencil") }
                    Button(role: .destructive) { deleting = r } label: { Label("Delete from PC", systemImage: "trash") }
                } label: {
                    Image(systemName: "ellipsis.circle").font(.title3)
                }
            }
            if r.ready {
                if let p = transfers[r.id] {
                    ProgressView(value: p) { Text(p < 1 ? "Downloading \(Int(p * 100))%" : "Saving to Photos…").font(.caption) }
                } else if saved.contains(r.id) {
                    HStack {
                        Label("In Photos", systemImage: "checkmark.circle.fill").font(.caption).foregroundStyle(.green)
                        Spacer()
                        Button { CapCut.open() } label: { Label("Open CapCut", systemImage: "scissors") }
                            .buttonStyle(.borderedProminent).controlSize(.small)
                    }
                } else {
                    Button { Task { await saveToPhotos(r) } } label: {
                        Label("Save to Photos", systemImage: "square.and.arrow.down").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered).controlSize(.small)
                }
            }
        }
        .padding(.vertical, 4)
        .buttonStyle(.borderless)
    }

    private func fetch(_ r: RRecording) async throws -> URL {
        transfers[r.id] = 0
        return try await rec.download(r) { p in
            Task { @MainActor in if transfers[r.id] != nil { transfers[r.id] = min(p, 0.999) } }
        }
    }

    private func saveToPhotos(_ r: RRecording) async {
        do {
            let url = try await fetch(r)
            transfers[r.id] = 1
            try await Gallery.saveVideo(url)
            try? FileManager.default.removeItem(at: url)
            transfers[r.id] = nil
            saved.insert(r.id)
            notice = "“\(r.title)” is in Photos. Open CapCut and it's at the top of Recents."
            UINotificationFeedbackGenerator().notificationOccurred(.success)
        } catch {
            transfers[r.id] = nil
            rec.lastError = error.localizedDescription
        }
    }

    private func share(_ r: RRecording) async {
        do {
            let url = try await fetch(r)
            transfers[r.id] = nil
            shareURL = url
        } catch {
            transfers[r.id] = nil
            rec.lastError = error.localizedDescription
        }
    }

    // MARK: Polling

    private func poll() async {
        await rec.refresh()
        await rec.refreshList()
        var tick = 0
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(recording || waitingFor != nil ? 1 : 3))
            let before = rec.status?.processing ?? []
            await rec.refresh()
            tick += 1
            if before != (rec.status?.processing ?? []) || waitingFor != nil || tick % 5 == 0 {
                await rec.refreshList()
            }
            if let id = waitingFor, let r = rec.recordings.first(where: { $0.id == id }) {
                if r.ready {
                    waitingFor = nil
                    notice = nil
                    Task { await saveToPhotos(r) }
                } else if r.error != nil {
                    waitingFor = nil
                    notice = nil
                }
            }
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
