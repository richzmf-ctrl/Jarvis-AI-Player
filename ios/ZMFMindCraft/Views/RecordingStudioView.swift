import SwiftUI
import AVKit

struct RecordingStudioView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var recorder: RecordingStudio
    @State private var playing: URL?
    @State private var exported: URL?

    var body: some View {
        List {
            Section {
                if recorder.isRecording {
                    HStack {
                        Image(systemName: "record.circle.fill").foregroundStyle(.red)
                        Text(String(format: "Recording… %.0f s", recorder.elapsed))
                        Spacer()
                        AsyncButton(role: .destructive, action: { await recorder.stop(); await model.call("recording.stop") }) { Text("Stop") }
                    }
                } else {
                    Text("Start a recording from Live POV. Video is rendered from the selected AI player's server-derived view at \(Int(recorder.resolution.width))×\(Int(recorder.resolution.height)).")
                        .font(.callout)
                }
                Picker("Resolution", selection: Binding(get: { Int(recorder.resolution.height) }, set: { h in
                    recorder.resolution = h == 1080 ? CGSize(width: 1920, height: 1080) : CGSize(width: 1280, height: 720)
                })) {
                    Text("720p").tag(720)
                    Text("1080p").tag(1080)
                }.disabled(recorder.isRecording)
                if let p = recorder.exportProgress { HStack { ProgressView(); Text(p) } }
                if let e = recorder.lastError { Text(e).font(.caption).foregroundStyle(.red) }
            } footer: {
                Text("Highlights come only from server-confirmed journal events (kills, heart changes, eliminations, revivals). Microphone/commentary capture: not available in V0.1.0.")
            }
            Section("Season recap video") {
                AsyncButton(action: {
                    let season = model.activeSeason
                    let items = recorder.items.filter { season == nil || $0.seasonId == season?["id"].string }
                    exported = await recorder.makeRecap(title: season?["name"].string ?? "Season", from: items)
                }) { Label("Build recap from all highlights", systemImage: "film.stack") }
                if let exported {
                    ShareLink(item: exported) { Label("Share \(exported.lastPathComponent)", systemImage: "square.and.arrow.up") }
                    Button { playing = exported } label: { Label("Play", systemImage: "play.rectangle") }
                }
            }
            ForEach(recorder.items) { item in
                Section("\(item.player) · \(item.startedAt.formatted(date: .abbreviated, time: .shortened)) · \(Int(item.duration)) s") {
                    HStack {
                        Button { playing = recorder.url(for: item) } label: { Label("Play", systemImage: "play.fill") }.buttonStyle(.bordered)
                        ShareLink(item: recorder.url(for: item)) { Label("Share", systemImage: "square.and.arrow.up") }.buttonStyle(.bordered)
                        Spacer()
                        Button(role: .destructive) { recorder.delete(item) } label: { Image(systemName: "trash") }
                    }
                    if item.highlights.isEmpty { Text("No highlights during this recording.").font(.caption).foregroundStyle(.secondary) }
                    ForEach(item.highlights) { h in
                        HStack {
                            Text(String(format: "%02d:%02d", Int(h.offset) / 60, Int(h.offset) % 60)).font(.caption.monospacedDigit())
                            VStack(alignment: .leading) {
                                Text(h.type).font(.caption.bold())
                                Text(h.text).font(.caption).lineLimit(2)
                            }
                            Spacer()
                            AsyncButton(action: { exported = await recorder.exportClip(item, around: h) }) { Text("Clip") }.font(.caption)
                        }
                    }
                }
            }
        }
        .navigationTitle("Recording Studio")
        .sheet(item: Binding(get: { playing.map(PlayableURL.init) }, set: { playing = $0?.url })) { p in
            VideoPlayer(player: AVPlayer(url: p.url)).ignoresSafeArea()
        }
    }
}

struct PlayableURL: Identifiable { let url: URL; var id: String { url.path } }
