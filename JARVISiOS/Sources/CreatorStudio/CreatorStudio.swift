import Foundation
import UIKit

struct EditJob: Identifiable, Hashable {
    let id = UUID()
    var recordingIDs: [UUID]
    var title: String
    var preset: VideoPreset
    var resolution: VideoResolution
    var progress: Double = 0
    var state: String = "Queued"
}

/// JARVIS CREATOR STUDIO V1 — serial render queue (one job at a time to protect thermals/memory).
@MainActor
final class CreatorStudio: ObservableObject {
    static let shared = CreatorStudio()

    @Published private(set) var jobs: [EditJob] = []
    @Published private(set) var episodes: [Episode] = []
    @Published private(set) var recordings: [RecordingInfo] = []
    @Published var lastError: String?
    @Published var defaultPreset: VideoPreset = .highlights
    @Published var defaultResolution: VideoResolution = .p720

    private var worker: Task<Void, Never>?
    private var observer: NSObjectProtocol?

    private init() {
        reload()
        observer = NotificationCenter.default.addObserver(forName: .jarvisRecordingFinished, object: nil, queue: .main) { note in
            guard let info = note.object as? RecordingInfo else { return }
            Task { @MainActor in
                CreatorStudio.shared.reload()
                if AppStore.shared.autoEditRecordings { CreatorStudio.shared.enqueue([info.id], preset: CreatorStudio.shared.defaultPreset) }
            }
        }
    }

    func reload() {
        recordings = ReplayRecorder.allRecordings()
        episodes = EpisodeStore.all()
    }

    var editingCount: Int { jobs.filter { $0.state != "Done" && !$0.state.hasPrefix("Failed") }.count }

    func enqueue(_ recordingIDs: [UUID], preset: VideoPreset, resolution: VideoResolution? = nil) {
        let names = recordingIDs.compactMap { id in recordings.first { $0.id == id }?.playerName }
        jobs.append(EditJob(recordingIDs: recordingIDs, title: names.joined(separator: " + "), preset: preset,
                            resolution: resolution ?? defaultResolution))
        runNext()
    }

    func cancelAll() {
        worker?.cancel()
        jobs.removeAll { $0.state == "Queued" }
    }

    private func runNext() {
        guard worker == nil, let idx = jobs.firstIndex(where: { $0.state == "Queued" }) else { return }
        jobs[idx].state = "Analysing"
        let job = jobs[idx]
        let infos = job.recordingIDs.compactMap { id in recordings.first { $0.id == id } }
        let profiles = infos.map { AppStore.shared.player($0.playerID) }
        let disclosure = AppStore.shared.aiDisclosure
        let episodeNumbers = infos.map { AppStore.shared.incrementEpisodes(for: $0.playerID) }
        worker = Task.detached(priority: .utility) { [weak self] in
            do {
                let episode = try await CreatorStudio.produce(job: job, infos: infos, profiles: profiles, number: episodeNumbers.first ?? 1,
                                                              disclosure: disclosure) { p in
                    Task { @MainActor in self?.update(job.id) { $0.progress = p; $0.state = "Rendering \(Int(p * 100))%" } }
                }
                await MainActor.run {
                    EpisodeStore.save(episode)
                    for var info in infos { info.editedEpisodeID = episode.id; ReplayRecorder.save(info) }
                    self?.update(job.id) { $0.progress = 1; $0.state = "Done" }
                }
            } catch {
                await MainActor.run { self?.update(job.id) { $0.state = "Failed: \(error.localizedDescription)" } }
            }
            await MainActor.run {
                self?.worker = nil
                self?.reload()
                self?.runNext()
            }
        }
    }

    private func update(_ id: UUID, _ f: (inout EditJob) -> Void) {
        guard let i = jobs.firstIndex(where: { $0.id == id }) else { return }
        f(&jobs[i])
    }

    nonisolated static func produce(job: EditJob, infos: [RecordingInfo], profiles: [AIPlayerProfile?], number: Int,
                                    disclosure: String, progress: @escaping (Double) -> Void) async throws -> Episode {
        guard !infos.isEmpty else { throw CocoaError(.fileNoSuchFile) }
        let sources = zip(infos, profiles).map { SourceSession(info: $0.0, profile: $0.1) }
        let smp = infos[0].serverName
        let (segments, note) = AutoEditor.edit(sources, preset: job.preset)
        guard !segments.isEmpty else { throw NSError(domain: "JARVIS", code: 1, userInfo: [NSLocalizedDescriptionKey: note ?? "Nothing to edit"]) }
        let titles = EpisodeWriter.titles(for: sources, smp: smp, episode: number)
        let title = titles.first ?? "\(smp) Episode \(number)"
        let renderer = ReplayVideoRenderer(sources: sources, segments: segments, title: title,
                                           subtitle: "\(sources.map(\.name).joined(separator: " · ")) — Episode \(number)",
                                           resolution: job.resolution, vertical: job.preset.vertical)
        let id = UUID()
        let base = "\(smp.replacingOccurrences(of: " ", with: "_"))-E\(number)-\(id.uuidString.prefix(6))"
        let videoName = "\(base).mp4", thumbName = "\(base).png", capName = "\(base).srt"
        try await renderer.render(to: AppPaths.videos.appendingPathComponent(videoName), progress: progress)
        let thumb = ReplayVideoRenderer.thumbnail(source: sources.first, title: title)
        try thumb.pngData()?.write(to: AppPaths.videos.appendingPathComponent(thumbName))
        let chapters = EpisodeWriter.chapters(for: segments, intro: renderer.introSeconds, sources: sources)
        try EpisodeWriter.captions(for: segments, intro: renderer.introSeconds, sources: sources)
            .write(to: AppPaths.videos.appendingPathComponent(capName), atomically: true, encoding: .utf8)
        return Episode(id: id, playerIDs: infos.map(\.playerID), playerNames: sources.map(\.name), smpName: smp, number: number,
                       series: smp, title: title, alternateTitles: Array(titles.dropFirst()),
                       description: EpisodeWriter.description(for: sources, smp: smp, episode: number, chapters: chapters, disclosure: disclosure),
                       chapters: chapters, videoFile: videoName, thumbnailFile: thumbName, captionsFile: capName,
                       recordingIDs: infos.map(\.id), preset: job.preset, resolution: job.resolution,
                       duration: renderer.totalDuration, sourceDuration: sources.map(\.duration).reduce(0, +),
                       notes: note ?? "")
    }

    func save(_ e: Episode) {
        EpisodeStore.save(e)
        reload()
    }

    func delete(_ e: Episode) {
        EpisodeStore.delete(e)
        reload()
    }

    func deleteRecording(_ r: RecordingInfo) {
        ReplayRecorder.delete(r)
        reload()
    }

    var recordingsSizeBytes: Int64 {
        let files = (try? FileManager.default.contentsOfDirectory(at: AppPaths.recordings, includingPropertiesForKeys: [.fileSizeKey])) ?? []
        return files.reduce(0) { $0 + Int64((try? $1.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0) }
    }
}
