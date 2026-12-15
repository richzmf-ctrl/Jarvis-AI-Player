import Foundation
import AVFoundation
import UIKit
import QuartzCore

/// Records the live POV (the server-derived BlockRender view) to MP4 with AVFoundation, marks
/// highlights from real season journal events (kills, heart changes, eliminations, …), exports
/// clips around them and assembles season recaps. Nothing is synthesised: frames are renders of the
/// AI client's actual world state, and highlights come only from server-confirmed journal entries.
@MainActor
final class RecordingStudio: ObservableObject {
    struct Highlight: Codable, Hashable, Identifiable {
        var id: String { "\(type)-\(offset)" }
        let offset: Double
        let type: String
        let text: String
    }

    struct Item: Codable, Hashable, Identifiable {
        let id: String
        let fileName: String
        let player: String
        let playerId: String
        let seasonId: String?
        let startedAt: Date
        var duration: Double
        var highlights: [Highlight]
        var replayFile: String?
    }

    static let highlightTypes: Set<String> = ["kill", "death", "heartGained", "heartLost", "elimination", "revival",
                                               "battle", "battleStarted", "pluginHeartMessage", "seasonLaunch", "seasonFinale",
                                               "alliance", "betrayal", "openingEvent"]

    @Published private(set) var items: [Item] = []
    @Published private(set) var isRecording = false
    @Published private(set) var elapsed: Double = 0
    @Published private(set) var exportProgress: String?
    @Published var lastError: String?
    @Published var resolution: CGSize = CGSize(width: 1280, height: 720)

    private var writer: AVAssetWriter?
    private var input: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var link: CADisplayLink?
    private var startTime: CFTimeInterval = 0
    private var current: Item?
    private weak var renderer: POVRenderer?
    private var hud: (() -> [String])?

    static var directory: URL {
        let d = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0].appendingPathComponent("Recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }
    static var clipsDirectory: URL {
        let d = directory.appendingPathComponent("Clips", isDirectory: true)
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        return d
    }
    private static var indexURL: URL { directory.appendingPathComponent("index.json") }

    init() { loadIndex() }

    func url(for item: Item) -> URL { RecordingStudio.directory.appendingPathComponent(item.fileName) }

    // MARK: Capture

    func start(renderer: POVRenderer, player: String, playerId: String, seasonId: String?, replayFile: String?, hud: @escaping () -> [String]) {
        guard !isRecording else { return }
        let id = "rec-\(Int(Date().timeIntervalSince1970))"
        let file = RecordingStudio.directory.appendingPathComponent("\(id).mp4")
        do {
            let w = try AVAssetWriter(outputURL: file, fileType: .mp4)
            let settings: [String: Any] = [
                AVVideoCodecKey: AVVideoCodecType.h264,
                AVVideoWidthKey: Int(resolution.width),
                AVVideoHeightKey: Int(resolution.height),
                AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 6_000_000, AVVideoExpectedSourceFrameRateKey: 30]
            ]
            let inp = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
            inp.expectsMediaDataInRealTime = true
            let ad = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: inp, sourcePixelBufferAttributes: [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                kCVPixelBufferWidthKey as String: Int(resolution.width),
                kCVPixelBufferHeightKey as String: Int(resolution.height)
            ])
            guard w.canAdd(inp) else { throw NSError(domain: "zmf.rec", code: 1, userInfo: [NSLocalizedDescriptionKey: "cannot add video input"]) }
            w.add(inp)
            guard w.startWriting() else { throw w.error ?? NSError(domain: "zmf.rec", code: 2) }
            w.startSession(atSourceTime: .zero)
            writer = w; input = inp; adaptor = ad
        } catch {
            lastError = "Could not start recording: \(error.localizedDescription)"
            return
        }
        self.renderer = renderer
        self.hud = hud
        current = Item(id: id, fileName: file.lastPathComponent, player: player, playerId: playerId, seasonId: seasonId,
                       startedAt: Date(), duration: 0, highlights: [], replayFile: replayFile)
        startTime = CACurrentMediaTime()
        elapsed = 0
        isRecording = true
        let l = CADisplayLink(target: DisplayLinkProxy(self), selector: #selector(DisplayLinkProxy.tick))
        l.preferredFrameRateRange = CAFrameRateRange(minimum: 24, maximum: 30, preferred: 30)
        l.add(to: .main, forMode: .common)
        link = l
    }

    fileprivate func captureFrame() {
        guard isRecording, let renderer, let input, let adaptor, input.isReadyForMoreMediaData,
              let pool = adaptor.pixelBufferPool else { return }
        let t = CACurrentMediaTime() - startTime
        elapsed = t
        let image = renderer.snapshot(size: resolution, time: t)
        var pb: CVPixelBuffer?
        guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &pb) == kCVReturnSuccess, let buffer = pb else { return }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: Int(resolution.width), height: Int(resolution.height),
                                  bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue),
              let cg = image.cgImage else { return }
        ctx.draw(cg, in: CGRect(origin: .zero, size: resolution))
        drawHUD(in: ctx, lines: hud?() ?? [])
        adaptor.append(buffer, withPresentationTime: CMTime(seconds: t, preferredTimescale: 600))
    }

    private func drawHUD(in ctx: CGContext, lines: [String]) {
        guard !lines.isEmpty else { return }
        UIGraphicsPushContext(ctx)
        defer { UIGraphicsPopContext() }
        // CGContext origin is bottom-left; flip for UIKit text drawing.
        ctx.saveGState()
        ctx.translateBy(x: 0, y: resolution.height)
        ctx.scaleBy(x: 1, y: -1)
        let font = UIFont.monospacedSystemFont(ofSize: 22, weight: .semibold)
        var y: CGFloat = 18
        for line in lines {
            let attr: [NSAttributedString.Key: Any] = [.font: font, .foregroundColor: UIColor.white]
            let size = (line as NSString).size(withAttributes: attr)
            UIColor(white: 0, alpha: 0.45).setFill()
            UIRectFill(CGRect(x: 14, y: y - 3, width: size.width + 16, height: size.height + 6))
            (line as NSString).draw(at: CGPoint(x: 22, y: y), withAttributes: attr)
            y += size.height + 10
        }
        ctx.restoreGState()
    }

    /// Journal events that arrive while recording become highlights at their offset.
    func noteEvent(_ e: JSONValue) {
        guard isRecording, var item = current, let type = e["type"].string, RecordingStudio.highlightTypes.contains(type) else { return }
        let text = e["text"].string ?? [e["player"].string, e["killer"].string, e["victim"].string].compactMap { $0 }.joined(separator: " · ")
        item.highlights.append(Highlight(offset: CACurrentMediaTime() - startTime, type: type, text: text.isEmpty ? type : text))
        current = item
    }

    func stop() async {
        guard isRecording, let writer, let input else { return }
        isRecording = false
        link?.invalidate(); link = nil
        input.markAsFinished()
        await writer.finishWriting()
        if writer.status == .completed, var item = current {
            item.duration = CACurrentMediaTime() - startTime
            items.insert(item, at: 0)
            saveIndex()
        } else {
            lastError = "Recording failed: \(writer.error?.localizedDescription ?? "unknown error")"
        }
        self.writer = nil; self.input = nil; self.adaptor = nil; current = nil
    }

    func delete(_ item: Item) {
        try? FileManager.default.removeItem(at: url(for: item))
        items.removeAll { $0.id == item.id }
        saveIndex()
    }

    // MARK: Clips & recaps

    func exportClip(_ item: Item, around h: Highlight, before: Double = 10, after: Double = 6) async -> URL? {
        let asset = AVURLAsset(url: url(for: item))
        let start = max(0, h.offset - before)
        let end = min(item.duration, h.offset + after)
        let out = RecordingStudio.clipsDirectory.appendingPathComponent("\(item.player)-\(h.type)-\(Int(h.offset)).mp4")
        return await export(asset: asset, range: CMTimeRange(start: CMTime(seconds: start, preferredTimescale: 600),
                                                              end: CMTime(seconds: end, preferredTimescale: 600)), to: out)
    }

    /// Concatenates every highlight window from the given recordings into one recap video.
    func makeRecap(title: String, from recordings: [Item]) async -> URL? {
        let comp = AVMutableComposition()
        guard let track = comp.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid) else { return nil }
        var cursor = CMTime.zero
        for item in recordings.sorted(by: { $0.startedAt < $1.startedAt }) {
            let asset = AVURLAsset(url: url(for: item))
            guard let src = try? await asset.loadTracks(withMediaType: .video).first else { continue }
            for h in item.highlights {
                let s = CMTime(seconds: max(0, h.offset - 8), preferredTimescale: 600)
                let e = CMTime(seconds: min(item.duration, h.offset + 5), preferredTimescale: 600)
                guard e > s else { continue }
                do {
                    try track.insertTimeRange(CMTimeRange(start: s, end: e), of: src, at: cursor)
                    cursor = cursor + (e - s)
                } catch { continue }
            }
        }
        guard cursor > .zero else { lastError = "No highlights recorded yet: record the POV during kills, heart changes or eliminations."; return nil }
        let safe = title.replacingOccurrences(of: "[^A-Za-z0-9 _-]", with: "", options: .regularExpression)
        let out = RecordingStudio.clipsDirectory.appendingPathComponent("\(safe) Recap.mp4")
        return await export(asset: comp, range: nil, to: out)
    }

    private func export(asset: AVAsset, range: CMTimeRange?, to out: URL) async -> URL? {
        try? FileManager.default.removeItem(at: out)
        guard let session = AVAssetExportSession(asset: asset, presetName: AVAssetExportPresetHighestQuality) else {
            lastError = "Export is not available for this recording."; return nil
        }
        session.outputURL = out
        session.outputFileType = .mp4
        if let range { session.timeRange = range }
        exportProgress = "Exporting \(out.lastPathComponent)…"
        await session.export()
        exportProgress = nil
        if session.status == .completed { return out }
        lastError = "Export failed: \(session.error?.localizedDescription ?? "unknown error")"
        return nil
    }

    // MARK: Persistence

    private func loadIndex() {
        guard let data = try? Data(contentsOf: RecordingStudio.indexURL),
              let list = try? JSONDecoder().decode([Item].self, from: data) else { return }
        items = list.filter { FileManager.default.fileExists(atPath: RecordingStudio.directory.appendingPathComponent($0.fileName).path) }
    }

    private func saveIndex() {
        if let data = try? JSONEncoder().encode(items) { try? data.write(to: RecordingStudio.indexURL, options: .atomic) }
    }
}

/// CADisplayLink retains its target; the proxy breaks the cycle.
private final class DisplayLinkProxy: NSObject {
    weak var studio: RecordingStudio?
    init(_ s: RecordingStudio) { studio = s }
    @objc func tick() { MainActor.assumeIsolated { studio?.captureFrame() } }
}
