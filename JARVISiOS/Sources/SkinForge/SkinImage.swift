import Foundation
import UIKit
import CoreGraphics

/// Mutable 64x64 RGBA Minecraft skin.
struct SkinImage: Equatable {
    static let size = 64
    var pixels: [UInt8] = [UInt8](repeating: 0, count: 64 * 64 * 4)
    var model: SkinModel = .classic

    subscript(x: Int, y: Int) -> (UInt8, UInt8, UInt8, UInt8) {
        get {
            guard x >= 0, y >= 0, x < 64, y < 64 else { return (0, 0, 0, 0) }
            let i = (y * 64 + x) * 4
            return (pixels[i], pixels[i + 1], pixels[i + 2], pixels[i + 3])
        }
        set {
            guard x >= 0, y >= 0, x < 64, y < 64 else { return }
            let i = (y * 64 + x) * 4
            pixels[i] = newValue.0; pixels[i + 1] = newValue.1; pixels[i + 2] = newValue.2; pixels[i + 3] = newValue.3
        }
    }

    mutating func fill(_ rect: (x: Int, y: Int, w: Int, h: Int), _ c: RGB, alpha: UInt8 = 255) {
        for yy in rect.y..<(rect.y + rect.h) {
            for xx in rect.x..<(rect.x + rect.w) { self[xx, yy] = (c.r, c.g, c.b, alpha) }
        }
    }

    var cgImage: CGImage? {
        let data = Data(pixels) as CFData
        guard let provider = CGDataProvider(data: data) else { return nil }
        return CGImage(width: 64, height: 64, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: 64 * 4,
                       space: CGColorSpaceCreateDeviceRGB(),
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }

    var uiImage: UIImage? { cgImage.map { UIImage(cgImage: $0) } }
    var pngData: Data? { uiImage?.pngData() }

    /// Loads a 64x64 or legacy 64x32 PNG. Legacy skins get their left limbs mirrored from the right ones.
    init?(png: Data, model: SkinModel = .classic) {
        guard let img = UIImage(data: png)?.cgImage, img.width == 64, img.height == 64 || img.height == 32 else { return nil }
        self.model = model
        var buf = [UInt8](repeating: 0, count: 64 * 64 * 4)
        let ok = buf.withUnsafeMutableBytes { raw -> Bool in
            guard let ctx = CGContext(data: raw.baseAddress, width: 64, height: 64, bitsPerComponent: 8, bytesPerRow: 256,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return false }
            ctx.draw(img, in: CGRect(x: 0, y: 64 - img.height, width: 64, height: img.height))
            return true
        }
        guard ok else { return nil }
        pixels = buf
        if img.height == 32 {
            // Legacy format: copy right leg -> left leg, right arm -> left arm.
            for y in 16..<32 {
                for x in 0..<16 { self[x + 16, y + 32] = self[x, y] }
                for x in 40..<56 { self[x - 8, y + 32] = self[x, y] }
            }
        }
    }

    init(model: SkinModel = .classic) { self.model = model }
}

struct RGB: Equatable, Hashable {
    var r: UInt8, g: UInt8, b: UInt8

    func shaded(_ f: Double) -> RGB {
        RGB(r: UInt8(max(0, min(255, Double(r) * f))), g: UInt8(max(0, min(255, Double(g) * f))), b: UInt8(max(0, min(255, Double(b) * f))))
    }

    var color: UIColor { UIColor(red: CGFloat(r) / 255, green: CGFloat(g) / 255, blue: CGFloat(b) / 255, alpha: 1) }

    init(r: UInt8, g: UInt8, b: UInt8) { self.r = r; self.g = g; self.b = b }
    init(_ hex: UInt32) { r = UInt8((hex >> 16) & 0xFF); g = UInt8((hex >> 8) & 0xFF); b = UInt8(hex & 0xFF) }
    init(_ ui: UIColor) {
        var rr: CGFloat = 0, gg: CGFloat = 0, bb: CGFloat = 0, aa: CGFloat = 0
        ui.getRed(&rr, green: &gg, blue: &bb, alpha: &aa)
        r = UInt8(max(0, min(255, rr * 255))); g = UInt8(max(0, min(255, gg * 255))); b = UInt8(max(0, min(255, bb * 255)))
    }
}

/// Skin UV layout (standard 64x64). A box part with origin (u, v) and size (w, h, d).
struct SkinPart {
    let name: String
    let u: Int, v: Int, w: Int, h: Int, d: Int

    var top: (x: Int, y: Int, w: Int, h: Int) { (u + d, v, w, d) }
    var bottom: (x: Int, y: Int, w: Int, h: Int) { (u + d + w, v, w, d) }
    var right: (x: Int, y: Int, w: Int, h: Int) { (u, v + d, d, h) }
    var front: (x: Int, y: Int, w: Int, h: Int) { (u + d, v + d, w, h) }
    var left: (x: Int, y: Int, w: Int, h: Int) { (u + d + w, v + d, d, h) }
    var back: (x: Int, y: Int, w: Int, h: Int) { (u + d + w + d, v + d, w, h) }
    var faces: [(x: Int, y: Int, w: Int, h: Int)] { [top, bottom, right, front, left, back] }

    static func layout(_ model: SkinModel) -> (base: [SkinPart], overlay: [SkinPart]) {
        let aw = model == .slim ? 3 : 4
        let base = [
            SkinPart(name: "head", u: 0, v: 0, w: 8, h: 8, d: 8),
            SkinPart(name: "body", u: 16, v: 16, w: 8, h: 12, d: 4),
            SkinPart(name: "rightArm", u: 40, v: 16, w: aw, h: 12, d: 4),
            SkinPart(name: "leftArm", u: 32, v: 48, w: aw, h: 12, d: 4),
            SkinPart(name: "rightLeg", u: 0, v: 16, w: 4, h: 12, d: 4),
            SkinPart(name: "leftLeg", u: 16, v: 48, w: 4, h: 12, d: 4)
        ]
        let overlay = [
            SkinPart(name: "hat", u: 32, v: 0, w: 8, h: 8, d: 8),
            SkinPart(name: "jacket", u: 16, v: 32, w: 8, h: 12, d: 4),
            SkinPart(name: "rightSleeve", u: 40, v: 32, w: aw, h: 12, d: 4),
            SkinPart(name: "leftSleeve", u: 48, v: 48, w: aw, h: 12, d: 4),
            SkinPart(name: "rightPants", u: 0, v: 32, w: 4, h: 12, d: 4),
            SkinPart(name: "leftPants", u: 0, v: 48, w: 4, h: 12, d: 4)
        ]
        return (base, overlay)
    }
}
