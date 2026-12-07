import Foundation
import AVFoundation
import CoreGraphics
import UIKit

/// Renders an edited replay into an H.264 MP4 using AVAssetWriter (hardware VideoToolbox encoder).
///
/// V0.1.0 renders a top-down "map camera" reconstruction from recorded world snapshots, positions,
/// nearby players, chat and events. It is a faithful reconstruction of what was recorded; it is NOT a
/// first-person 3D render (the 3D MinecraftRenderer is not part of this build). No audio track yet.
final class ReplayVideoRenderer {
    let sources: [SourceSession]
    let segments: [EditSegment]
    let title: String
    let subtitle: String
    let width: Int
    let height: Int
    let fps: Int32 = 30
    let introSeconds = 3.0
    let outroSeconds = 3.0

    init(sources: [SourceSession], segments: [EditSegment], title: String, subtitle: String, resolution: VideoResolution, vertical: Bool) {
        self.sources = sources
        self.segments = segments
        self.title = title
        self.subtitle = subtitle
        let sz = resolution.size(vertical: vertical)
        width = sz.0
        height = sz.1
    }

    var contentDuration: Double { segments.map(\.outputDuration).reduce(0, +) }
    var totalDuration: Double { introSeconds + contentDuration + outroSeconds }

    func render(to url: URL, progress: @escaping (Double) -> Void) async throws {
        try? FileManager.default.removeItem(at: url)
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let settings: [String: Any] = [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: width,
            AVVideoHeightKey: height,
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: width * height * 5,
                AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel
            ]
        ]
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
        input.expectsMediaDataInRealTime = false
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: width,
            kCVPixelBufferHeightKey as String: height
        ])
        guard writer.canAdd(input) else { throw CocoaError(.fileWriteUnknown) }
        writer.add(input)
        guard writer.startWriting() else { throw writer.error ?? CocoaError(.fileWriteUnknown) }
        writer.startSession(atSourceTime: .zero)

        let totalFrames = Int(totalDuration * Double(fps))
        for frame in 0..<totalFrames {
            try Task.checkCancellation()
            while !input.isReadyForMoreMediaData { try await Task.sleep(nanoseconds: 2_000_000) }
            guard let pool = adaptor.pixelBufferPool else { throw writer.error ?? CocoaError(.fileWriteUnknown) }
            var pb: CVPixelBuffer?
            CVPixelBufferPoolCreatePixelBuffer(nil, pool, &pb)
            guard let buffer = pb else { continue }
            CVPixelBufferLockBaseAddress(buffer, [])
            if let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: width, height: height, bitsPerComponent: 8,
                                   bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpaceCreateDeviceRGB(),
                                   bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) {
                ctx.translateBy(x: 0, y: CGFloat(height))
                ctx.scaleBy(x: 1, y: -1)
                UIGraphicsPushContext(ctx)
                drawFrame(ctx, time: Double(frame) / Double(fps))
                UIGraphicsPopContext()
            }
            CVPixelBufferUnlockBaseAddress(buffer, [])
            if !adaptor.append(buffer, withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: fps)) {
                throw writer.error ?? CocoaError(.fileWriteUnknown)
            }
            if frame % 15 == 0 { progress(Double(frame) / Double(max(1, totalFrames))) }
        }
        input.markAsFinished()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in writer.finishWriting { c.resume() } }
        if writer.status != .completed { throw writer.error ?? CocoaError(.fileWriteUnknown) }
        progress(1)
    }

    /// Maps output time to (segment, source time).
    func locate(_ outT: Double) -> (EditSegment, Double)? {
        var t = outT
        for s in segments {
            if t < s.outputDuration { return (s, s.start + t * s.speed) }
            t -= s.outputDuration
        }
        return segments.last.map { ($0, $0.end) }
    }

    // MARK: Drawing

    private var W: CGFloat { CGFloat(width) }
    private var H: CGFloat { CGFloat(height) }
    private var unit: CGFloat { min(W, H) / 720 }

    func drawFrame(_ ctx: CGContext, time: Double) {
        ctx.setFillColor(UIColor(red: 0.02, green: 0.05, blue: 0.11, alpha: 1).cgColor)
        ctx.fill(CGRect(x: 0, y: 0, width: W, height: H))
        if time < introSeconds { drawTitleCard(ctx, title: title, subtitle: subtitle, t: time / introSeconds); return }
        let contentT = time - introSeconds
        if contentT >= contentDuration { drawOutro(ctx, t: (contentT - contentDuration) / outroSeconds); return }
        guard let loc = locate(contentT) else { return }
        drawGameplay(ctx, source: sources[loc.0.source], t: loc.1, segment: loc.0)
    }

    private func text(_ s: String, size: CGFloat, weight: UIFont.Weight = .bold, color: UIColor = .white) -> [NSAttributedString.Key: Any] {
        let shadow = NSShadow()
        shadow.shadowColor = UIColor.black.withAlphaComponent(0.85)
        shadow.shadowOffset = CGSize(width: 0, height: 2 * unit)
        shadow.shadowBlurRadius = 4 * unit
        return [.font: UIFont.systemFont(ofSize: size * unit, weight: weight), .foregroundColor: color, .shadow: shadow]
    }

    private func drawCentered(_ s: String, y: CGFloat, size: CGFloat, color: UIColor = .white, weight: UIFont.Weight = .heavy) {
        let attrs = text(s, size: size, weight: weight, color: color)
        let rect = CGRect(x: 40 * unit, y: y, width: W - 80 * unit, height: size * unit * 3)
        let p = NSMutableParagraphStyle(); p.alignment = .center
        var a = attrs; a[.paragraphStyle] = p
        (s as NSString).draw(with: rect, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], attributes: a, context: nil)
    }

    private func drawTitleCard(_ ctx: CGContext, title: String, subtitle: String, t: Double) {
        let jarvisBlue = UIColor(red: 0.24, green: 0.75, blue: 1, alpha: 1)
        ctx.setStrokeColor(jarvisBlue.withAlphaComponent(0.6).cgColor)
        ctx.setLineWidth(6 * unit)
        let r = min(W, H) * 0.32 * CGFloat(0.85 + 0.15 * t)
        ctx.addArc(center: CGPoint(x: W / 2, y: H * 0.42), radius: r, startAngle: 0, endAngle: .pi * 2 * CGFloat(min(1, t * 1.3)), clockwise: false)
        ctx.strokePath()
        drawCentered("J.A.R.V.I.S. SMP STUDIO", y: H * 0.18, size: 22, color: jarvisBlue, weight: .semibold)
        drawCentered(title, y: H * 0.34, size: 46)
        drawCentered(subtitle, y: H * 0.62, size: 24, color: UIColor.white.withAlphaComponent(0.85), weight: .medium)
    }

    private func drawOutro(_ ctx: CGContext, t: Double) {
        drawCentered("Thanks for watching!", y: H * 0.30, size: 48)
        let stats = sources.map { s in "\(s.name): \(s.totalMined) blocks mined · \(Int(s.distance)) blocks travelled · \(s.deaths) deaths" }.joined(separator: "\n")
        drawCentered(stats, y: H * 0.48, size: 20, color: UIColor.white.withAlphaComponent(0.85), weight: .medium)
        drawCentered("AI players in this video are controlled by JARVIS AI", y: H * 0.80, size: 16, color: UIColor.white.withAlphaComponent(0.6), weight: .regular)
    }

    private func drawGameplay(_ ctx: CGContext, source s: SourceSession, t: Double, segment: EditSegment) {
        guard let pos = s.position(at: t) else { return }
        let scale = 12 * unit // pixels per block
        let cx = W / 2, cy = H / 2
        func screen(_ x: Double, _ z: Double) -> CGPoint {
            CGPoint(x: cx + CGFloat(x - pos.p.x) * scale, y: cy + CGFloat(z - pos.p.z) * scale)
        }
        if let m = s.map(at: t) {
            ctx.interpolationQuality = .none
            let origin = screen(Double(m.ox), Double(m.oz))
            let size = CGFloat(m.image.width) * scale
            UIImage(cgImage: m.image).draw(in: CGRect(x: origin.x, y: origin.y, width: size, height: size))
        }
        // Grid vignette
        ctx.setFillColor(UIColor.black.withAlphaComponent(0.18).cgColor)
        ctx.fill(CGRect(x: 0, y: 0, width: W, height: 70 * unit))
        // Trail
        let trail = s.trail(before: t)
        if trail.count > 1 {
            ctx.setStrokeColor(UIColor(red: 0.3, green: 0.85, blue: 1, alpha: 0.85).cgColor)
            ctx.setLineWidth(4 * unit)
            ctx.setLineJoin(.round)
            ctx.move(to: screen(trail[0].x, trail[0].z))
            for p in trail.dropFirst() { ctx.addLine(to: screen(p.x, p.z)) }
            ctx.strokePath()
        }
        // Other players
        for p in s.nearbyPlayers(at: t) {
            let sp = screen(p.x, p.z)
            ctx.setFillColor(UIColor.systemOrange.cgColor)
            ctx.fillEllipse(in: CGRect(x: sp.x - 9 * unit, y: sp.y - 9 * unit, width: 18 * unit, height: 18 * unit))
            (p.name as NSString).draw(at: CGPoint(x: sp.x + 12 * unit, y: sp.y - 12 * unit), withAttributes: text(p.name, size: 16))
        }
        // Player marker: skin face + heading
        let me = CGPoint(x: cx, y: cy)
        let yawRad = Double(pos.yaw) * .pi / 180
        ctx.setStrokeColor(UIColor.white.cgColor)
        ctx.setLineWidth(3 * unit)
        ctx.move(to: me)
        ctx.addLine(to: CGPoint(x: me.x - CGFloat(sin(yawRad)) * 34 * unit, y: me.y + CGFloat(cos(yawRad)) * 34 * unit))
        ctx.strokePath()
        let faceRect = CGRect(x: me.x - 20 * unit, y: me.y - 20 * unit, width: 40 * unit, height: 40 * unit)
        if let face = s.face {
            ctx.interpolationQuality = .none
            UIImage(cgImage: face).draw(in: faceRect)
        } else {
            ctx.setFillColor(UIColor.systemBlue.cgColor)
            ctx.fill(faceRect)
        }
        ctx.setStrokeColor(UIColor(red: 0.3, green: 0.85, blue: 1, alpha: 1).cgColor)
        ctx.stroke(faceRect.insetBy(dx: -2 * unit, dy: -2 * unit), width: 3 * unit)

        // HUD
        let hp = s.healthValue(at: t)
        (s.name as NSString).draw(at: CGPoint(x: 24 * unit, y: 16 * unit), withAttributes: text(s.name, size: 28, weight: .heavy))
        let act = s.activity(at: t)
        (act.capitalized as NSString).draw(at: CGPoint(x: 24 * unit, y: 52 * unit), withAttributes: text(act, size: 18, weight: .medium, color: UIColor.white.withAlphaComponent(0.85)))
        for i in 0..<10 {
            let filled = hp >= Double(i * 2 + 1)
            ctx.setFillColor((filled ? UIColor.systemRed : UIColor.darkGray).cgColor)
            ctx.fill(CGRect(x: W - (24 + CGFloat(10 - i) * 22) * unit, y: 22 * unit, width: 18 * unit, height: 18 * unit))
        }
        let coords = "X \(Int(pos.p.x))  Y \(Int(pos.p.y))  Z \(Int(pos.p.z))"
        (coords as NSString).draw(at: CGPoint(x: W - 250 * unit, y: 48 * unit), withAttributes: text(coords, size: 15, weight: .medium))
        if segment.speed > 1 {
            let tl = "⏩ \(Int(segment.speed))×"
            (tl as NSString).draw(at: CGPoint(x: W - 120 * unit, y: H - 60 * unit), withAttributes: text(tl, size: 22))
        }
        // Event banner
        if let b = s.banner(near: t) {
            let attrs = text(b.text, size: 30, weight: .heavy, color: UIColor(red: 1, green: 0.9, blue: 0.4, alpha: 1))
            let size = (b.text as NSString).size(withAttributes: attrs)
            let rect = CGRect(x: (W - size.width) / 2 - 16 * unit, y: 90 * unit, width: size.width + 32 * unit, height: size.height + 12 * unit)
            ctx.setFillColor(UIColor.black.withAlphaComponent(0.55).cgColor)
            ctx.addPath(UIBezierPath(roundedRect: rect, cornerRadius: 12 * unit).cgPath)
            ctx.fillPath()
            (b.text as NSString).draw(at: CGPoint(x: rect.minX + 16 * unit, y: rect.minY + 6 * unit), withAttributes: attrs)
        }
        // Subtitles (real chat lines)
        var y = H - 40 * unit
        for c in s.chats(near: t).reversed() {
            let line = c.name.map { "\($0): \(c.text)" } ?? c.text
            let attrs = text(line, size: 22, weight: .semibold, color: c.isSelf ? UIColor(red: 0.55, green: 0.9, blue: 1, alpha: 1) : .white)
            let sz = (line as NSString).boundingRect(with: CGSize(width: W - 80 * unit, height: 200 * unit), options: .usesLineFragmentOrigin, attributes: attrs, context: nil).size
            y -= sz.height + 8 * unit
            let rect = CGRect(x: (W - sz.width) / 2 - 12 * unit, y: y - 4 * unit, width: sz.width + 24 * unit, height: sz.height + 8 * unit)
            ctx.setFillColor(UIColor.black.withAlphaComponent(0.6).cgColor)
            ctx.fill(rect)
            (line as NSString).draw(with: CGRect(x: rect.minX + 12 * unit, y: y, width: sz.width + 2, height: sz.height + 2), options: .usesLineFragmentOrigin, attributes: attrs, context: nil)
        }
    }

    /// 1280x720 thumbnail: map background, enlarged skin face, bold title.
    static func thumbnail(source s: SourceSession?, title: String) -> UIImage {
        let size = CGSize(width: 1280, height: 720)
        let r = UIGraphicsImageRenderer(size: size)
        return r.image { c in
            let ctx = c.cgContext
            UIColor(red: 0.02, green: 0.06, blue: 0.14, alpha: 1).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            ctx.interpolationQuality = .none
            if let m = s?.maps.max(by: { $0.t < $1.t }) {
                UIImage(cgImage: m.image).draw(in: CGRect(x: 0, y: -280, width: 1280, height: 1280), blendMode: .normal, alpha: 0.75)
            }
            let grad = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                                  colors: [UIColor.black.withAlphaComponent(0).cgColor, UIColor.black.withAlphaComponent(0.85).cgColor] as CFArray,
                                  locations: [0, 1])!
            ctx.drawLinearGradient(grad, start: CGPoint(x: 0, y: 200), end: CGPoint(x: 0, y: 720), options: [])
            if let face = s?.face {
                ctx.setShadow(offset: .zero, blur: 40, color: UIColor(red: 0.3, green: 0.85, blue: 1, alpha: 1).cgColor)
                UIImage(cgImage: face).draw(in: CGRect(x: 820, y: 120, width: 400, height: 400))
                ctx.setShadow(offset: .zero, blur: 0, color: nil)
            }
            let p = NSMutableParagraphStyle(); p.lineBreakMode = .byWordWrapping
            let stroke: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 84, weight: .black), .foregroundColor: UIColor.white,
                                                         .strokeColor: UIColor.black, .strokeWidth: -6, .paragraphStyle: p]
            (title.uppercased() as NSString).draw(with: CGRect(x: 50, y: 300, width: 780, height: 400), options: .usesLineFragmentOrigin, attributes: stroke, context: nil)
            let badge: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: 34, weight: .heavy), .foregroundColor: UIColor(red: 0.3, green: 0.85, blue: 1, alpha: 1)]
            ("J.A.R.V.I.S. SMP" as NSString).draw(at: CGPoint(x: 50, y: 40), withAttributes: badge)
        }
    }
}
