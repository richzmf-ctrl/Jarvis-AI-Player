import Foundation
import AVFoundation
import CoreMedia
import ImageIO
import UIKit

// The iPhone does the recording: it receives JPEG frames (and PC sound) live,
// encodes them with its own H.264 hardware encoder and writes the MP4 on the phone.

// MARK: - Live stream from ZMF Companion

/// Reads ZMF Companion's live stream: packets of [kind:1][length:4][PC time ms:8][data].
final class LiveStream: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    enum Event {
        case info([String: Any])
        case video(Data, Int64)
        case audio(Data, Int64)
        case ended(Error?)
    }

    private let request: URLRequest
    private let onEvent: (Event) -> Void
    private var session: URLSession?
    private var buffer = Data()
    private var ended = false

    init(request: URLRequest, onEvent: @escaping (Event) -> Void) {
        self.request = request
        self.onEvent = onEvent
    }

    func start() {
        let c = URLSessionConfiguration.default
        c.timeoutIntervalForRequest = 15            // no data for 15 s = connection lost
        c.timeoutIntervalForResource = 60 * 60 * 24
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        let q = OperationQueue()
        q.maxConcurrentOperationCount = 1
        q.qualityOfService = .userInitiated
        let s = URLSession(configuration: c, delegate: self, delegateQueue: q)
        session = s
        s.dataTask(with: request).resume()
    }

    func cancel() {
        ended = true
        session?.invalidateAndCancel()
        session = nil
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        if code == 200 {
            completionHandler(.allow)
        } else {
            completionHandler(.cancel)
            finish(code == 401 ? RecorderError.badKey : RecorderError.http(code, nil))
        }
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        buffer.append(data)
        while buffer.count >= 13 {
            let s = buffer.startIndex
            let kind = buffer[s]
            var len = 0
            for b in buffer[(s + 1)..<(s + 5)] { len = len << 8 | Int(b) }
            guard buffer.count >= 13 + len else { break }
            var ts: Int64 = 0
            for b in buffer[(s + 5)..<(s + 13)] { ts = ts << 8 | Int64(b) }
            let payload = Data(buffer[(s + 13)..<(s + 13 + len)])
            buffer.removeSubrange(s..<(s + 13 + len))
            switch kind {
            case UInt8(ascii: "V"): onEvent(.video(payload, ts))
            case UInt8(ascii: "A"): onEvent(.audio(payload, ts))
            case UInt8(ascii: "I"):
                if let obj = try? JSONSerialization.jsonObject(with: payload) as? [String: Any] { onEvent(.info(obj)) }
            default: break
            }
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        finish(error.map { RecorderError.offline($0.localizedDescription) } ?? RecorderError.offline("the PC closed the stream"))
    }

    private func finish(_ error: Error?) {
        guard !ended else { return }
        ended = true
        onEvent(.ended(error))
    }
}

// MARK: - MP4 writer

enum AudioKind { case none, pcStereo, mic }

/// Wraps AVAssetWriter. Use it only from CaptureCore's queue.
final class MovieWriter {
    let url: URL
    private let audioKind: AudioKind
    private var writer: AVAssetWriter?
    private var videoIn: AVAssetWriterInput?
    private var audioIn: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private(set) var startTime: CMTime?
    private var lastVideo = CMTime.invalid
    private var lastImage: CGImage?
    private(set) var frames = 0
    private var size = CGSize.zero
    var failed: String?

    init(url: URL, audio: AudioKind) {
        self.url = url
        self.audioKind = audio
    }

    private func setUp(width: Int, height: Int, at t: CMTime) -> Bool {
        do {
            try? FileManager.default.removeItem(at: url)
            let w = try AVAssetWriter(outputURL: url, fileType: .mp4)
            w.shouldOptimizeForNetworkUse = true
            let v = AVAssetWriterInput(mediaType: .video, outputSettings: [
                AVVideoCodecKey: AVVideoCodecType.h264,
                AVVideoWidthKey: width,
                AVVideoHeightKey: height,
                AVVideoCompressionPropertiesKey: [
                    AVVideoAverageBitRateKey: max(2_500_000, width * height * 5),
                    AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel,
                    AVVideoMaxKeyFrameIntervalDurationKey: 2,
                    AVVideoExpectedSourceFrameRateKey: 30
                ]
            ])
            v.expectsMediaDataInRealTime = true
            let a = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: v, sourcePixelBufferAttributes: [
                kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
                kCVPixelBufferWidthKey as String: width,
                kCVPixelBufferHeightKey as String: height
            ])
            guard w.canAdd(v) else { failed = "Can't add video"; return false }
            w.add(v)
            if audioKind != .none {
                let ai = AVAssetWriterInput(mediaType: .audio, outputSettings: [
                    AVFormatIDKey: kAudioFormatMPEG4AAC,
                    AVSampleRateKey: 48_000,
                    AVNumberOfChannelsKey: audioKind == .pcStereo ? 2 : 1,
                    AVEncoderBitRateKey: audioKind == .pcStereo ? 192_000 : 96_000
                ])
                ai.expectsMediaDataInRealTime = true
                if w.canAdd(ai) { w.add(ai); audioIn = ai }
            }
            guard w.startWriting() else { failed = w.error?.localizedDescription ?? "Couldn't start writing"; return false }
            w.startSession(atSourceTime: t)
            writer = w
            videoIn = v
            adaptor = a
            startTime = t
            size = CGSize(width: width, height: height)
            return true
        } catch {
            failed = error.localizedDescription
            return false
        }
    }

    func appendVideo(_ image: CGImage, at time: CMTime) {
        guard failed == nil else { return }
        if writer == nil {
            guard setUp(width: max(2, image.width & ~1), height: max(2, image.height & ~1), at: time) else { return }
        }
        guard let videoIn, let adaptor, videoIn.isReadyForMoreMediaData else { return }
        var t = time
        if lastVideo.isValid && t <= lastVideo { t = lastVideo + CMTime(value: 1, timescale: 1000) }
        guard let pb = Self.pixelBuffer(image, size: size, pool: adaptor.pixelBufferPool) else { return }
        if adaptor.append(pb, withPresentationTime: t) {
            lastVideo = t
            lastImage = image
            frames += 1
        } else if let e = writer?.error {
            failed = e.localizedDescription
        }
    }

    func appendAudio(_ sb: CMSampleBuffer) {
        guard failed == nil, let audioIn, let startTime, audioIn.isReadyForMoreMediaData else { return }
        guard CMSampleBufferGetPresentationTimeStamp(sb) >= startTime else { return }
        audioIn.append(sb)
    }

    var duration: Double {
        guard let startTime, lastVideo.isValid else { return 0 }
        return (lastVideo - startTime).seconds
    }

    /// Finishes the file. Returns nil if nothing was recorded.
    func finish(at end: CMTime, completion: @escaping (URL?, String?) -> Void) {
        guard let writer, let videoIn, frames > 0 else {
            completion(nil, failed ?? "No picture arrived from the PC, so nothing was recorded.")
            return
        }
        // hold the last picture until the moment Stop was tapped
        if let img = lastImage, let adaptor, end > lastVideo + CMTime(value: 1, timescale: 10),
           videoIn.isReadyForMoreMediaData, let pb = Self.pixelBuffer(img, size: size, pool: adaptor.pixelBufferPool) {
            if adaptor.append(pb, withPresentationTime: end) { lastVideo = end }
        }
        videoIn.markAsFinished()
        audioIn?.markAsFinished()
        writer.endSession(atSourceTime: lastVideo)
        let url = self.url
        writer.finishWriting {
            if writer.status == .completed { completion(url, nil) }
            else { completion(nil, writer.error?.localizedDescription ?? "The video couldn't be finished.") }
        }
    }

    static func pixelBuffer(_ image: CGImage, size: CGSize, pool: CVPixelBufferPool?) -> CVPixelBuffer? {
        var buffer: CVPixelBuffer?
        if let pool { CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer) }
        if buffer == nil {
            CVPixelBufferCreate(nil, Int(size.width), Int(size.height), kCVPixelFormatType_32BGRA, nil, &buffer)
        }
        guard let buffer else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: Int(size.width), height: Int(size.height),
                                  bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer),
                                  space: CGColorSpaceCreateDeviceRGB(),
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
        else { return nil }
        ctx.interpolationQuality = .medium
        ctx.draw(image, in: CGRect(origin: .zero, size: size))
        return buffer
    }
}

// MARK: - Capture core

/// Puts frames and sound on one clock (the iPhone's) and feeds the writer. Everything runs on `queue`.
final class CaptureCore: @unchecked Sendable {
    let queue = DispatchQueue(label: "zmf.capture", qos: .userInitiated)
    private var writer: MovieWriter?

    // PC clock → iPhone clock
    private var anchorHost: Double?
    private var anchorPC: Int64 = 0

    // PC sound is timed by sample count, so it plays back without clicks
    private var audioFormat: CMAudioFormatDescription?
    private var audioStart: CMTime?
    private var audioSamples: Int64 = 0
    private let audioRate: Int32 = 48_000
    private let audioChannels: UInt32 = 2

    static func now() -> CMTime { CMClockGetTime(CMClockGetHostTimeClock()) }

    private func hostTime(forPC ts: Int64?) -> CMTime {
        let now = Self.now().seconds
        guard let ts else { return CMTime(seconds: now, preferredTimescale: 600_000) }
        if let a = anchorHost {
            let mapped = a + Double(ts - anchorPC) / 1000
            if abs(mapped - now) < 1.5 { return CMTime(seconds: mapped, preferredTimescale: 600_000) }
        }
        // first packet, or the connection stalled: line the clocks up again
        anchorHost = now
        anchorPC = ts
        return CMTime(seconds: now, preferredTimescale: 600_000)
    }

    static func decode(_ jpeg: Data) -> CGImage? {
        guard let src = CGImageSourceCreateWithData(jpeg as CFData, nil) else { return nil }
        return CGImageSourceCreateImageAtIndex(src, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary)
    }

    /// Call on `queue`. Returns the decoded picture for the preview.
    func video(_ jpeg: Data, pcTime: Int64?) -> CGImage? {
        guard let img = Self.decode(jpeg) else { return nil }
        let t = hostTime(forPC: pcTime)
        writer?.appendVideo(img, at: t)
        return img
    }

    /// Call on `queue`. PCM s16le 48 kHz stereo from the PC.
    func pcAudio(_ pcm: Data, pcTime: Int64) {
        let mapped = hostTime(forPC: pcTime)
        guard let writer, writer.startTime != nil else { audioStart = nil; return }
        if audioFormat == nil {
            var asbd = AudioStreamBasicDescription(mSampleRate: Float64(audioRate), mFormatID: kAudioFormatLinearPCM,
                                                   mFormatFlags: kLinearPCMFormatFlagIsSignedInteger | kLinearPCMFormatFlagIsPacked,
                                                   mBytesPerPacket: 2 * audioChannels, mFramesPerPacket: 1,
                                                   mBytesPerFrame: 2 * audioChannels, mChannelsPerFrame: audioChannels,
                                                   mBitsPerChannel: 16, mReserved: 0)
            CMAudioFormatDescriptionCreate(allocator: kCFAllocatorDefault, asbd: &asbd, layoutSize: 0, layout: nil,
                                           magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &audioFormat)
        }
        guard let fmt = audioFormat else { return }
        let count = pcm.count / Int(2 * audioChannels)
        var t: CMTime
        if let start = audioStart {
            t = start + CMTime(value: audioSamples, timescale: audioRate)
            if abs((t - mapped).seconds) > 0.25 { // drifted or skipped: resync
                audioStart = mapped
                audioSamples = 0
                t = mapped
            }
        } else {
            audioStart = mapped
            audioSamples = 0
            t = mapped
        }
        audioSamples += Int64(count)
        if let sb = Self.pcmBuffer(pcm, frames: count, at: t, format: fmt) { writer.appendAudio(sb) }
    }

    /// Call on `queue`. Sound from the iPhone's microphone.
    func micAudio(_ sb: CMSampleBuffer) {
        writer?.appendAudio(sb)
    }

    private static func pcmBuffer(_ data: Data, frames: Int, at t: CMTime, format: CMAudioFormatDescription) -> CMSampleBuffer? {
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: data.count,
                                                 blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0,
                                                 dataLength: data.count, flags: kCMBlockBufferAssureMemoryNowFlag,
                                                 blockBufferOut: &block) == noErr, let block else { return nil }
        let copied = data.withUnsafeBytes { raw -> OSStatus in
            guard let base = raw.baseAddress else { return -1 }
            return CMBlockBufferReplaceDataBytes(with: base, blockBuffer: block, offsetIntoDestination: 0, dataLength: data.count)
        }
        guard copied == noErr else { return nil }
        var sb: CMSampleBuffer?
        CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: kCFAllocatorDefault, dataBuffer: block,
                                                             formatDescription: format, sampleCount: frames,
                                                             presentationTimeStamp: t, packetDescriptions: nil,
                                                             sampleBufferOut: &sb)
        return sb
    }

    func startRecording(to url: URL, audio: AudioKind) {
        queue.async {
            self.writer = MovieWriter(url: url, audio: audio)
            self.audioStart = nil
            self.audioSamples = 0
        }
    }

    var isRecording: Bool { queue.sync { writer != nil } }

    func recordedFrames() -> (Int, Double, String?) {
        queue.sync { (writer?.frames ?? 0, writer?.duration ?? 0, writer?.failed) }
    }

    func stopRecording() async -> (URL?, String?) {
        await withCheckedContinuation { c in
            queue.async {
                guard let w = self.writer else { c.resume(returning: (nil, nil)); return }
                self.writer = nil
                w.finish(at: Self.now()) { url, err in c.resume(returning: (url, err)) }
            }
        }
    }

    func resetClock() {
        queue.async { self.anchorHost = nil; self.audioStart = nil }
    }
}

// MARK: - Microphone

/// Your voice from the iPhone's microphone, for commentary.
final class MicCapture: NSObject, AVCaptureAudioDataOutputSampleBufferDelegate {
    private let session = AVCaptureSession()
    private let core: CaptureCore

    init(core: CaptureCore) {
        self.core = core
        super.init()
    }

    static func requestAccess() async -> Bool {
        await AVCaptureDevice.requestAccess(for: .audio)
    }

    func start() -> Bool {
        guard let mic = AVCaptureDevice.default(for: .audio),
              let input = try? AVCaptureDeviceInput(device: mic) else { return false }
        session.beginConfiguration()
        if session.canAddInput(input) { session.addInput(input) }
        let out = AVCaptureAudioDataOutput()
        out.setSampleBufferDelegate(self, queue: core.queue)
        if session.canAddOutput(out) { session.addOutput(out) }
        session.commitConfiguration()
        DispatchQueue.global(qos: .userInitiated).async { self.session.startRunning() }
        return true
    }

    func stop() {
        let s = session
        DispatchQueue.global(qos: .userInitiated).async { s.stopRunning() }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        // put the mic on the same clock as the pictures (already on core.queue)
        guard let clock = session.synchronizationClock else { core.micAudio(sampleBuffer); return }
        let host = CMClockGetHostTimeClock()
        var count: CMItemCount = 0
        CMSampleBufferGetSampleTimingInfoArray(sampleBuffer, entryCount: 0, arrayToFill: nil, entriesNeededOut: &count)
        var timing = [CMSampleTimingInfo](repeating: CMSampleTimingInfo(), count: max(count, 1))
        CMSampleBufferGetSampleTimingInfoArray(sampleBuffer, entryCount: count, arrayToFill: &timing, entriesNeededOut: &count)
        for i in 0..<Int(count) {
            timing[i].presentationTimeStamp = CMSyncConvertTime(timing[i].presentationTimeStamp, from: clock, to: host)
            timing[i].decodeTimeStamp = .invalid
        }
        var copy: CMSampleBuffer?
        CMSampleBufferCreateCopyWithNewTiming(allocator: kCFAllocatorDefault, sampleBuffer: sampleBuffer,
                                              sampleTimingEntryCount: count, sampleTimingArray: &timing, sampleBufferOut: &copy)
        core.micAudio(copy ?? sampleBuffer)
    }
}
