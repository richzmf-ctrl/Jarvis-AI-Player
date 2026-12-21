import SwiftUI
import AVFoundation
import Photos

/// Turns the PC's recorded frames into an MP4 and saves it to Photos for your editing app.
struct RecordSheet: View {
    @EnvironmentObject var client: DirectorClient
    @Environment(\.dismiss) private var dismiss
    let cameraId: String
    let title: String

    @State private var minutes = 15
    @State private var realTime = true
    @State private var working = false
    @State private var progress = 0.0
    @State private var result: String?
    @State private var fileURL: URL?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Length", selection: $minutes) {
                        Text("Last 5 minutes").tag(5)
                        Text("Last 15 minutes").tag(15)
                        Text("Last 30 minutes").tag(30)
                        Text("Last hour").tag(60)
                        Text("Last 2 hours").tag(120)
                    }
                    Picker("Timing", selection: $realTime) {
                        Text("Real time").tag(true)
                        Text("Time-lapse").tag(false)
                    }
                    .pickerStyle(.segmented)
                } header: {
                    Text(title)
                } footer: {
                    Text("Your PC keeps recording every camera in the background. Real time holds each frame until the next one, so the video matches the clock. Time-lapse plays 12 frames a second.")
                }
                Section {
                    Button {
                        Task { await export() }
                    } label: {
                        HStack {
                            Text(working ? "Making video…" : "Save video to Photos")
                            Spacer()
                            if working { ProgressView(value: progress).frame(width: 80) }
                        }
                    }
                    .disabled(working)
                    if let result { Text(result).font(.footnote).foregroundStyle(.secondary) }
                    if let fileURL {
                        Button { CapCut.open() } label: { Label("Open CapCut", systemImage: "scissors") }
                        ShareLink("Send to an editing app", item: fileURL)
                    }
                }
            }
            .navigationTitle("Clip from earlier")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Done") { dismiss() } } }
        }
    }

    private func export() async {
        working = true
        progress = 0
        result = nil
        defer { working = false }
        do {
            let times = try await client.timeline(cameraId, minutes: minutes)
            guard times.count >= 2 else { result = "Not enough recorded frames yet for this camera."; return }
            let url = try await VideoExporter.make(times: times, realTime: realTime,
                                                   fetch: { t in await client.frame(cameraId, at: t) },
                                                   progress: { p in Task { @MainActor in progress = p } })
            fileURL = url
            let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
            guard status == .authorized || status == .limited else {
                result = "Photos access is off. You can still share the video below."
                return
            }
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: url)
            }
            result = "Saved \(times.count) frames to Photos."
        } catch {
            result = error.localizedDescription
        }
    }
}

enum VideoExporter {
    enum ExportError: LocalizedError {
        case noFrames, writer(String)
        var errorDescription: String? {
            switch self {
            case .noFrames: return "Couldn't download the recorded frames."
            case .writer(let m): return "Video encoding failed: \(m)"
            }
        }
    }

    static func make(times: [Int64], realTime: Bool,
                     fetch: @escaping (Int64) async -> UIImage?,
                     progress: @escaping (Double) -> Void) async throws -> URL {
        guard let first = await fetch(times[0]), let cg0 = first.cgImage else { throw ExportError.noFrames }
        let width = cg0.width & ~1, height = cg0.height & ~1
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("ZMF-\(Int(Date().timeIntervalSince1970)).mp4")
        try? FileManager.default.removeItem(at: url)

        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: width,
            AVVideoHeightKey: height,
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: width * height * 4]
        ])
        input.expectsMediaDataInRealTime = false
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: width,
            kCVPixelBufferHeightKey as String: height
        ])
        writer.add(input)
        guard writer.startWriting() else { throw ExportError.writer(writer.error?.localizedDescription ?? "start") }
        writer.startSession(atSourceTime: .zero)

        let t0 = times[0]
        var lastTime = CMTime.zero
        var lastImage: CGImage = cg0
        for (i, t) in times.enumerated() {
            let img = i == 0 ? cg0 : (await fetch(t))?.cgImage ?? lastImage
            lastImage = img
            var pts = realTime ? CMTime(value: t - t0, timescale: 1000) : CMTime(value: Int64(i), timescale: 12)
            if i > 0 && pts <= lastTime { pts = lastTime + CMTime(value: 1, timescale: 1000) }
            while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(10)) }
            guard let buffer = pixelBuffer(img, width: width, height: height, pool: adaptor.pixelBufferPool) else { continue }
            adaptor.append(buffer, withPresentationTime: pts)
            lastTime = pts
            progress(Double(i + 1) / Double(times.count))
        }
        // hold the last frame briefly so the clip doesn't end abruptly
        if let buffer = pixelBuffer(lastImage, width: width, height: height, pool: adaptor.pixelBufferPool) {
            while !input.isReadyForMoreMediaData { try await Task.sleep(for: .milliseconds(10)) }
            adaptor.append(buffer, withPresentationTime: lastTime + CMTime(value: realTime ? 1500 : 1, timescale: realTime ? 1000 : 12))
        }
        input.markAsFinished()
        await writer.finishWriting()
        if writer.status != .completed { throw ExportError.writer(writer.error?.localizedDescription ?? "finish") }
        return url
    }

    private static func pixelBuffer(_ image: CGImage, width: Int, height: Int, pool: CVPixelBufferPool?) -> CVPixelBuffer? {
        var buffer: CVPixelBuffer?
        if let pool { CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer) }
        if buffer == nil {
            CVPixelBufferCreate(nil, width, height, kCVPixelFormatType_32BGRA, nil, &buffer)
        }
        guard let buffer else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height,
                                  bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
        else { return nil }
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        return buffer
    }
}
