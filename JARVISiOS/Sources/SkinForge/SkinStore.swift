import Foundation
import UIKit

enum SkinStore {
    static func url(for id: UUID, outfit: OutfitKind? = nil) -> URL {
        let suffix = outfit.map { "-\($0.rawValue)" } ?? ""
        return AppPaths.skins.appendingPathComponent("\(id.uuidString)\(suffix).png")
    }

    /// Custom painted/imported skin if saved, otherwise the procedural skin for the active outfit.
    static func skin(for p: AIPlayerProfile) -> SkinImage {
        for u in [url(for: p.id, outfit: p.activeOutfit), url(for: p.id)] {
            if let d = try? Data(contentsOf: u), let img = SkinImage(png: d, model: p.skinModel) { return img }
        }
        return SkinGenerator.generate(SkinRecipe.random(seed: p.skinSeed, outfit: p.activeOutfit), model: p.skinModel, seed: p.skinSeed)
    }

    static func save(_ img: SkinImage, for p: AIPlayerProfile, outfit: OutfitKind? = nil) throws {
        guard let png = img.pngData else { throw CocoaError(.fileWriteUnknown) }
        try png.write(to: url(for: p.id, outfit: outfit), options: .atomic)
    }

    static func removeCustom(for p: AIPlayerProfile) {
        try? FileManager.default.removeItem(at: url(for: p.id))
        for o in OutfitKind.allCases { try? FileManager.default.removeItem(at: url(for: p.id, outfit: o)) }
    }

    /// Exports a PNG to a temporary file named after the player (for Share / Files).
    static func exportURL(for p: AIPlayerProfile) -> URL? {
        guard let png = skin(for: p).pngData else { return nil }
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("\(p.username)-\(p.activeOutfit.rawValue).png")
        try? png.write(to: u)
        return u
    }

    /// 8x8 face (front of head + hat overlay) as a CGImage.
    static func face(for p: AIPlayerProfile) -> CGImage? {
        let s = skin(for: p)
        var face = SkinImage()
        for y in 0..<8 {
            for x in 0..<8 {
                face[x, y] = s[8 + x, 8 + y]
                let o = s[40 + x, 8 + y]
                if o.3 > 0 { face[x, y] = o }
            }
        }
        guard let full = face.cgImage else { return nil }
        return full.cropping(to: CGRect(x: 0, y: 0, width: 8, height: 8))
    }
}
