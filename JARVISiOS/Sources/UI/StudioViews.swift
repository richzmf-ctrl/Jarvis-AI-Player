import SwiftUI
import AVKit

struct StudioView: View {
    @EnvironmentObject var studio: CreatorStudio
    @EnvironmentObject var store: AppStore
    @AppStorage("channelName") private var channelName = "JARVIS SMP"

    var body: some View {
        List {
            Section("Channel") {
                TextField("Channel name", text: $channelName)
                LabeledContent("Episodes", value: "\(studio.episodes.count)")
                LabeledContent("Recordings", value: "\(studio.recordings.count) · \(formatBytes(studio.recordingsSizeBytes))")
                LabeledContent("Creators", value: store.players.map(\.firstName).joined(separator: ", "))
            }
            Section("Render queue") {
                if studio.jobs.isEmpty { Text("Idle").foregroundStyle(.secondary) }
                ForEach(studio.jobs) { j in
                    VStack(alignment: .leading) {
                        Text("\(j.title) · \(j.preset.title)").font(.callout)
                        ProgressView(value: j.progress)
                        Text(j.state).font(.caption).foregroundStyle(j.state.hasPrefix("Failed") ? .red : .secondary)
                    }
                }
                Picker("Default preset", selection: $studio.defaultPreset) { ForEach(VideoPreset.allCases) { Text($0.title).tag($0) } }
                Picker("Resolution", selection: $studio.defaultResolution) { ForEach(VideoResolution.allCases) { Text($0.title).tag($0) } }
                Toggle("Auto-edit when an AI player finishes recording", isOn: $store.autoEditRecordings)
            }
            Section {
                NavigationLink { RecordingLibraryView() } label: { Label("Recording Library", systemImage: "record.circle") }
                NavigationLink { EpisodeManagerView() } label: { Label("Episode Manager", systemImage: "film.stack") }
                NavigationLink { CollabEditorView() } label: { Label("Collab Editor", systemImage: "rectangle.3.group") }
                NavigationLink { ContentCalendarView() } label: { Label("Content Calendar & Upload Queue", systemImage: "calendar") }
            }
            Section("Latest episodes") {
                ForEach(studio.episodes.prefix(5)) { e in
                    NavigationLink { EpisodeDetailView(episodeID: e.id) } label: { EpisodeRow(episode: e) }
                }
            }
        }
        .navigationTitle("YouTube Studio")
        .jarvisBackground()
        .onAppear { studio.reload() }
    }
}

struct EpisodeRow: View {
    let episode: Episode
    var body: some View {
        HStack {
            if let img = UIImage(contentsOfFile: episode.thumbnailURL.path) {
                Image(uiImage: img).resizable().aspectRatio(16 / 9, contentMode: .fill).frame(width: 96, height: 54).clipped().cornerRadius(6)
            }
            VStack(alignment: .leading) {
                Text(episode.title).font(.callout.bold()).lineLimit(2)
                Text("\(episode.playerNames.joined(separator: " + ")) · E\(episode.number) · \(EpisodeWriter.timestamp(episode.duration)) · \(episode.status.rawValue)")
                    .font(.caption2).foregroundStyle(.secondary)
            }
        }
    }
}

struct RecordingLibraryView: View {
    @EnvironmentObject var studio: CreatorStudio
    @State private var preset: VideoPreset = .highlights

    var body: some View {
        List {
            Section {
                Picker("Edit as", selection: $preset) { ForEach(VideoPreset.allCases) { Text($0.title).tag($0) } }
                Text("Mode: \(POVRecordingMode.lightweightReplay.title). \(POVRecordingMode.lightweightReplay.status)").font(.caption).foregroundStyle(.secondary)
                Text("\(POVRecordingMode.liveVideo.title): \(POVRecordingMode.liveVideo.status)").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(studio.recordings) { r in
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(r.playerName) on \(r.serverName)").font(.headline)
                    Text("\(r.started.formatted(date: .abbreviated, time: .shortened)) · \(EpisodeWriter.timestamp(r.duration)) · \(r.eventCount) events\(r.ended == nil ? " · in progress/interrupted" : "")")
                        .font(.caption).foregroundStyle(.secondary)
                    HStack {
                        Button("Auto-edit") { studio.enqueue([r.id], preset: preset) }.buttonStyle(.borderedProminent)
                        if r.editedEpisodeID != nil { Text("Edited ✓").font(.caption).foregroundStyle(.green) }
                    }
                }
                .swipeActions { Button("Delete", role: .destructive) { studio.deleteRecording(r) } }
            }
        }
        .navigationTitle("Recording Library")
        .jarvisBackground()
        .onAppear { studio.reload() }
        .overlay { if studio.recordings.isEmpty { ContentUnavailableView("No recordings", systemImage: "record.circle", description: Text("Start an AI player with recording enabled.")) } }
    }
}

struct EpisodeManagerView: View {
    @EnvironmentObject var studio: CreatorStudio
    var body: some View {
        List {
            ForEach(studio.episodes) { e in
                NavigationLink { EpisodeDetailView(episodeID: e.id) } label: { EpisodeRow(episode: e) }
            }
            .onDelete { idx in for i in idx { studio.delete(studio.episodes[i]) } }
        }
        .navigationTitle("Episode Manager")
        .jarvisBackground()
        .onAppear { studio.reload() }
        .overlay { if studio.episodes.isEmpty { ContentUnavailableView("No episodes yet", systemImage: "film") } }
    }
}

struct EpisodeDetailView: View {
    let episodeID: UUID
    @EnvironmentObject var studio: CreatorStudio
    @State private var share: ShareItem?
    @State private var message: String?
    @State private var player: AVPlayer?

    var body: some View {
        if let e = studio.episodes.first(where: { $0.id == episodeID }) {
            List {
                Section {
                    VideoPlayer(player: player).frame(height: 220).onAppear { player = AVPlayer(url: e.videoURL) }
                    if let img = UIImage(contentsOfFile: e.thumbnailURL.path) {
                        Image(uiImage: img).resizable().aspectRatio(16 / 9, contentMode: .fit).cornerRadius(8)
                    }
                }
                Section("Title") {
                    Text(e.title).font(.headline)
                    ForEach(e.alternateTitles, id: \.self) { t in
                        Button { var c = e; c.alternateTitles = [c.title] + c.alternateTitles.filter { $0 != t }; c.title = t; studio.save(c) } label: {
                            Label(t, systemImage: "arrow.up.circle")
                        }
                    }
                    Text("Every title option describes something that happened in the recording.").font(.caption2).foregroundStyle(.secondary)
                }
                Section("Details") {
                    LabeledContent("Players", value: e.playerNames.joined(separator: ", "))
                    LabeledContent("SMP", value: e.smpName)
                    LabeledContent("Episode", value: "\(e.number)")
                    LabeledContent("Preset", value: e.preset.title)
                    LabeledContent("Length", value: EpisodeWriter.timestamp(e.duration) + " (from \(EpisodeWriter.timestamp(e.sourceDuration)) recorded)")
                    LabeledContent("Status", value: e.status.rawValue)
                    if !e.notes.isEmpty { Text(e.notes).font(.caption).foregroundStyle(.yellow) }
                }
                Section("Chapters") { ForEach(e.chapters, id: \.self) { c in Text("\(EpisodeWriter.timestamp(c.time)) \(c.label)").font(.caption.monospaced()) } }
                Section("Description") { Text(e.description).font(.caption).textSelection(.enabled) }
                Section("Export (never auto-published)") {
                    Button { var c = e; c.status = .approved; studio.save(c) } label: { Label("Approve for upload", systemImage: "checkmark.seal") }
                    Button {
                        Task {
                            do { try await YouTubeExporter.saveToPhotos(e); message = "Saved video + thumbnail to Photos." ; var c = e; c.status = .exported; studio.save(c) }
                            catch { message = error.localizedDescription }
                        }
                    } label: { Label("Save to Photos", systemImage: "photo.on.rectangle") }
                    Button { share = ShareItem(urls: [e.videoURL, e.thumbnailURL, e.captionsURL, YouTubeExporter.uploadSheet(e)]) } label: {
                        Label("Share to YouTube app / Files", systemImage: "square.and.arrow.up")
                    }
                    Text("Direct YouTube API upload: \(YouTubeExporter.directUploadStatus)").font(.caption2).foregroundStyle(.secondary)
                    if let message { Text(message).font(.caption) }
                }
            }
            .navigationTitle("Episode \(e.number)")
            .jarvisBackground()
            .sheet(item: $share) { ShareSheet(items: $0.urls) }
        }
    }
}

struct CollabEditorView: View {
    @EnvironmentObject var studio: CreatorStudio
    @State private var selected = Set<UUID>()
    @State private var preset: VideoPreset = .standard

    var body: some View {
        List {
            Section {
                Text("Select recordings from several AI players (ideally the same session). JARVIS interleaves their highlights chronologically into one group episode.")
                    .font(.caption).foregroundStyle(.secondary)
                Picker("Preset", selection: $preset) { ForEach(VideoPreset.allCases) { Text($0.title).tag($0) } }
                Button("Render collab episode (\(selected.count) POVs)") {
                    studio.enqueue(Array(selected), preset: preset)
                    selected.removeAll()
                }.disabled(selected.count < 2)
            }
            ForEach(studio.recordings) { r in
                Button {
                    if selected.contains(r.id) { selected.remove(r.id) } else { selected.insert(r.id) }
                } label: {
                    HStack {
                        Image(systemName: selected.contains(r.id) ? "checkmark.circle.fill" : "circle")
                        VStack(alignment: .leading) {
                            Text("\(r.playerName) · \(r.serverName)")
                            Text(r.started.formatted(date: .abbreviated, time: .shortened)).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .navigationTitle("Collab Editor")
        .jarvisBackground()
    }
}

struct ContentCalendarView: View {
    @EnvironmentObject var studio: CreatorStudio
    var body: some View {
        List {
            Section("Upload queue (approved, not yet exported)") {
                ForEach(studio.episodes.filter { $0.status == .approved }) { e in EpisodeRow(episode: e) }
            }
            Section("Schedule") {
                ForEach(studio.episodes) { e in
                    DatePicker(e.title, selection: Binding(get: { e.scheduledFor ?? Date() }, set: { d in var c = e; c.scheduledFor = d; studio.save(c) }),
                               displayedComponents: [.date, .hourAndMinute])
                        .font(.caption)
                }
            }
            Section {
                Text("Publishing always happens manually from the YouTube app after you approve. JARVIS never uploads automatically.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .navigationTitle("Content Calendar")
        .jarvisBackground()
    }
}

struct SMPEventsView: View {
    @EnvironmentObject var store: AppStore
    @EnvironmentObject var agents: AgentManager
    @State private var approved = Set<String>()
    struct EventDef: Identifiable { var id: String { name }; let name: String; let detail: String; let needsApproval: Bool }
    let events: [EventDef] = [
        EventDef(name: "Opening day", detail: "Everyone joins and greets each other", needsApproval: false), EventDef(name: "Group mining expedition", detail: "AI players follow the leader underground", needsApproval: false),
        EventDef(name: "Treasure hunt", detail: "Explorers fan out across the map", needsApproval: false), EventDef(name: "Building competition", detail: "Builders gather materials", needsApproval: false),
        EventDef(name: "Christmas celebration", detail: "Requires Mod Forge Christmas data pack", needsApproval: true), EventDef(name: "Friendly PvP tournament", detail: "Changes PvP rules", needsApproval: true),
        EventDef(name: "Elections", detail: "Village Mayor personalities campaign in chat", needsApproval: false), EventDef(name: "Season finale", detail: "Everyone records a final episode", needsApproval: false)
    ]

    var body: some View {
        List {
            Section {
                Text("Events that change server rules require your approval before they run.").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(events) { e in
                VStack(alignment: .leading, spacing: 6) {
                    Text(e.name).font(.headline)
                    Text(e.detail).font(.caption).foregroundStyle(.secondary)
                    HStack {
                        if e.needsApproval && !approved.contains(e.name) {
                            Button("Approve (admin)") { approved.insert(e.name) }.buttonStyle(.bordered)
                        } else {
                            Button("Start event") { start(e.name) }.buttonStyle(.borderedProminent)
                        }
                    }
                }
            }
        }
        .navigationTitle("SMP Events")
        .jarvisBackground()
    }

    private func start(_ name: String) {
        let online = agents.activeIDs
        guard !online.isEmpty else { agents.lastMessage = "Start some AI players first."; return }
        switch name {
        case "Group mining expedition", "Treasure hunt", "Opening day":
            agents.startGroupAdventure()
        case "Season finale":
            for id in online { agents.startRecording(id) }
            agents.startGroupAdventure()
        default:
            for id in online { agents.say(id, "\(name) is starting! Who's in?") }
        }
        for id in online { MemoryStore.shared.remember(id, .serverEvent, "Took part in the event: \(name)", importance: 0.7) }
    }
}
