import Foundation
import CoreGraphics
import Combine

/// Administrator world map: chunk tiles built from the columns the AI clients actually received.
/// This is the user's view only; agents never read it (their knowledge lives in their own memory).
@MainActor
final class MapStore: ObservableObject {
    struct Tile {
        let dim: String
        let cx: Int
        let cz: Int
        let colors: [UInt8]
        let heights: [Int16]
        var image: CGImage?
    }

    @Published private(set) var tiles: [String: Tile] = [:]
    @Published var positions: [JSONValue] = []
    @Published var markers: [JSONValue] = []
    @Published var trails: [String: [JSONValue]] = [:]
    @Published var revision = 0
    private(set) var palette: [[UInt8]] = []

    func load(state: JSONValue) {
        palette = state["palette"].array.map { c in c.array.map { UInt8(clamping: $0.int ?? 0) } }
        positions = state["positions"].array
        markers = state["markers"].array
        trails = state["trails"].object.mapValues { $0.array }
        for k in tiles.keys { tiles[k]?.image = makeImage(tiles[k]!) }
        revision += 1
    }

    func addPalette(_ e: JSONValue) {
        guard let i = e["index"].int else { return }
        let rgb = e["rgb"].array.map { UInt8(clamping: $0.int ?? 0) }
        while palette.count <= i { palette.append([0, 0, 0]) }
        palette[i] = rgb
    }

    func ingest(tiles list: [JSONValue]) {
        for t in list {
            guard let dim = t["dim"].string, let cx = t["cx"].int, let cz = t["cz"].int,
                  let c = t["colors"].string.flatMap({ Data(base64Encoded: $0) }),
                  let h = t["heights"].string.flatMap({ Data(base64Encoded: $0) }) else { continue }
            var tile = Tile(dim: dim, cx: cx, cz: cz, colors: [UInt8](c), heights: h.asArray(of: Int16.self), image: nil)
            tile.image = makeImage(tile)
            tiles["\(dim):\(cx):\(cz)"] = tile
        }
        if !list.isEmpty { revision += 1 }
    }

    func tiles(in dim: String) -> [Tile] { tiles.values.filter { $0.dim == dim } }

    func clear() { tiles.removeAll(); revision += 1 }

    /// 16×16 RGBA image with simple height shading so terrain reads at a glance.
    private func makeImage(_ t: Tile) -> CGImage? {
        guard t.colors.count == 256 else { return nil }
        var px = [UInt8](repeating: 0, count: 256 * 4)
        for z in 0..<16 {
            for x in 0..<16 {
                let i = z * 16 + x
                let p = Int(t.colors[i])
                let base = p < palette.count && palette[p].count == 3 ? palette[p] : [60, 60, 60]
                var shade = 1.0
                if t.heights.count == 256 && z > 0 {
                    let d = Double(t.heights[i]) - Double(t.heights[i - 16])
                    shade = d > 0 ? 1.08 : (d < 0 ? 0.88 : 1.0)
                }
                px[i * 4 + 0] = UInt8(min(255, Double(base[0]) * shade))
                px[i * 4 + 1] = UInt8(min(255, Double(base[1]) * shade))
                px[i * 4 + 2] = UInt8(min(255, Double(base[2]) * shade))
                px[i * 4 + 3] = p == 0 ? 0 : 255
            }
        }
        let cs = CGColorSpaceCreateDeviceRGB()
        guard let provider = CGDataProvider(data: Data(px) as CFData) else { return nil }
        return CGImage(width: 16, height: 16, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: 64, space: cs,
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }
}
