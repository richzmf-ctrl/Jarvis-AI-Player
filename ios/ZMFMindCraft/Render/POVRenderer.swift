import Foundation
import SceneKit
import Metal
import UIKit

/// ZMF BlockRender: draws the selected AI player's point of view from the blocks and entities that
/// player's client actually received from the server, with the camera at the bot's real eye position,
/// yaw and pitch. Blocks are drawn as flat-coloured cubes using ZMF's own colour table; no Mojang
/// textures are bundled. Nothing here is generated or predicted: if the client has not received a
/// chunk, it is not drawn.
@MainActor
final class POVRenderer: ObservableObject {
    struct PaletteEntry { let name: String; let rgb: SIMD3<Float>; let transparent: Bool; let liquid: Bool }

    let scene = SCNScene()
    let cameraNode = SCNNode()
    private let yawNode = SCNNode()
    private let pitchNode = SCNNode()
    private let terrainNode = SCNNode()
    private let entitiesNode = SCNNode()
    private var entityNodes: [Int: SCNNode] = [:]
    private var lastYaw: Float?
    private var opaqueMaterial = SCNMaterial()
    private var translucentMaterial = SCNMaterial()

    @Published private(set) var meshOrigin: SIMD3<Int32>?
    @Published private(set) var blockCount = 0
    @Published private(set) var faceCount = 0
    @Published private(set) var camera: JSONValue = .null
    @Published private(set) var entityCount = 0
    @Published private(set) var lastFrameAt: Date?
    @Published private(set) var lastMeshMs: Double = 0
    private(set) var radius = 20

    init() {
        let cam = SCNCamera()
        cam.zNear = 0.05
        cam.zFar = 220
        cam.fieldOfView = 70
        cameraNode.camera = cam
        yawNode.addChildNode(pitchNode)
        pitchNode.addChildNode(cameraNode)
        scene.rootNode.addChildNode(yawNode)
        scene.rootNode.addChildNode(terrainNode)
        scene.rootNode.addChildNode(entitiesNode)
        for m in [opaqueMaterial, translucentMaterial] {
            m.lightingModel = .constant
            m.diffuse.contents = UIColor.white
        }
        translucentMaterial.transparency = 0.65
        translucentMaterial.isDoubleSided = true
        translucentMaterial.writesToDepthBuffer = false
        scene.background.contents = UIColor(red: 0.53, green: 0.72, blue: 0.98, alpha: 1)
        scene.fogColor = UIColor(red: 0.53, green: 0.72, blue: 0.98, alpha: 1)
        scene.fogStartDistance = 14
        scene.fogEndDistance = 22
    }

    func reset() {
        terrainNode.childNodes.forEach { $0.removeFromParentNode() }
        entitiesNode.childNodes.forEach { $0.removeFromParentNode() }
        entityNodes.removeAll()
        meshOrigin = nil
        blockCount = 0
        faceCount = 0
        camera = .null
        lastYaw = nil
    }

    // MARK: Terrain

    struct BuiltMesh: @unchecked Sendable {
        let opaque: SCNGeometry?
        let translucent: SCNGeometry?
        let origin: SIMD3<Int32>
        let blocks: Int
        let faces: Int
        let radius: Int
    }

    /// Builds geometry off the main thread from the engine's pov.mesh payload.
    nonisolated static func build(mesh: JSONValue) -> BuiltMesh? {
        guard let b64 = mesh["blocks"].string, let data = Data(base64Encoded: b64) else { return nil }
        let palette: [PaletteEntry] = mesh["palette"].array.map { p in
            let c = p["rgb"].array.map { Float($0.double ?? 0) / 255 }
            return PaletteEntry(name: p["name"].string ?? "", rgb: c.count == 3 ? SIMD3(c[0], c[1], c[2]) : SIMD3(1, 0, 1),
                                transparent: p["transparent"].bool ?? false, liquid: p["liquid"].bool ?? false)
        }
        let values = data.asArray(of: Int16.self)
        let origin = SIMD3<Int32>(Int32(mesh["origin"]["x"].int ?? 0), Int32(mesh["origin"]["y"].int ?? 0), Int32(mesh["origin"]["z"].int ?? 0))
        var solid = Buffers(), glass = Buffers()
        var faces = 0
        var i = 0
        while i + 4 < values.count {
            let x = Float(values[i]), y = Float(values[i + 1]), z = Float(values[i + 2])
            let pal = Int(values[i + 3]), mask = Int(values[i + 4])
            i += 5
            let entry = pal >= 0 && pal < palette.count ? palette[pal] : PaletteEntry(name: "?", rgb: SIMD3(1, 0, 1), transparent: false, liquid: false)
            let translucent = entry.transparent || entry.liquid
            for f in 0..<6 where mask & (1 << f) != 0 {
                faces += 1
                if translucent { glass.addFace(f, x, y, z, entry.rgb, liquid: entry.liquid) }
                else { solid.addFace(f, x, y, z, entry.rgb, liquid: false) }
            }
        }
        return BuiltMesh(opaque: solid.geometry(), translucent: glass.geometry(), origin: origin,
                         blocks: values.count / 5, faces: faces, radius: mesh["size"]["radius"].int ?? 20)
    }

    func apply(_ m: BuiltMesh, buildMs: Double) {
        terrainNode.childNodes.forEach { $0.removeFromParentNode() }
        if let g = m.opaque { g.materials = [opaqueMaterial]; terrainNode.addChildNode(SCNNode(geometry: g)) }
        if let g = m.translucent {
            g.materials = [translucentMaterial]
            let n = SCNNode(geometry: g)
            n.renderingOrder = 10
            terrainNode.addChildNode(n)
        }
        let originChanged = meshOrigin != m.origin
        meshOrigin = m.origin
        blockCount = m.blocks
        faceCount = m.faces
        radius = m.radius
        lastMeshMs = buildMs
        scene.fogStartDistance = CGFloat(Double(radius) * 0.65)
        scene.fogEndDistance = CGFloat(radius)
        // Positions are drawn relative to the mesh origin to keep float precision far from 0,0.
        if originChanged, !camera.isNull { applyFrame(["camera": camera], animated: false) }
    }

    // MARK: Camera & entities

    func applyFrame(_ frame: JSONValue, animated: Bool = true) {
        let c = frame["camera"]
        guard let o = meshOrigin, let x = c["x"].double, let y = c["y"].double, let z = c["z"].double else { camera = c; return }
        camera = c
        lastFrameAt = Date()
        let rawYaw = Float(c["yaw"].double ?? 0)
        // Unwrap yaw so interpolation never spins the long way round.
        var yaw = rawYaw
        if let last = lastYaw {
            while yaw - last > .pi { yaw -= 2 * .pi }
            while yaw - last < -.pi { yaw += 2 * .pi }
        }
        lastYaw = yaw
        SCNTransaction.begin()
        SCNTransaction.animationDuration = animated ? 0.1 : 0
        yawNode.position = SCNVector3(Float(x) - Float(o.x), Float(y) - Float(o.y), Float(z) - Float(o.z))
        yawNode.eulerAngles = SCNVector3(0, yaw, 0)               // mineflayer yaw: 0 faces -Z, like SceneKit
        pitchNode.eulerAngles = SCNVector3(Float(c["pitch"].double ?? 0), 0, 0) // positive pitch looks up
        SCNTransaction.commit()
        applySky(timeOfDay: c["timeOfDay"].double ?? 6000, dimension: c["dimension"].string ?? "overworld")
        if frame["entities"] != .null { applyEntities(frame["entities"].array, origin: o) }
    }

    private func applySky(timeOfDay: Double, dimension: String) {
        let sky: UIColor
        let light: CGFloat
        if dimension.contains("nether") {
            sky = UIColor(red: 0.2, green: 0.03, blue: 0.03, alpha: 1); light = 0.75
        } else if dimension.contains("end") {
            sky = UIColor(red: 0.08, green: 0.06, blue: 0.12, alpha: 1); light = 0.7
        } else {
            // 0 = sunrise, 6000 = noon, 12000 = sunset, 18000 = midnight.
            let angle = (timeOfDay / 24000.0) * 2 * Double.pi
            let day = CGFloat(max(0.0, min(1.0, 0.5 + sin(angle) * 0.9)))
            light = 0.25 + 0.75 * day
            sky = UIColor(red: 0.53 * day + 0.02, green: 0.72 * day + 0.03, blue: 0.98 * day + 0.08, alpha: 1)
        }
        scene.background.contents = sky
        scene.fogColor = sky
        opaqueMaterial.diffuse.contents = UIColor(white: light, alpha: 1)
        translucentMaterial.diffuse.contents = UIColor(white: light, alpha: 1)
    }

    private func applyEntities(_ list: [JSONValue], origin o: SIMD3<Int32>) {
        var seen = Set<Int>()
        for e in list {
            guard let id = e["id"].int, let x = e["x"].double, let y = e["y"].double, let z = e["z"].double else { continue }
            seen.insert(id)
            let node = entityNodes[id] ?? makeEntityNode(e)
            if entityNodes[id] == nil { entityNodes[id] = node; entitiesNode.addChildNode(node) }
            SCNTransaction.begin()
            SCNTransaction.animationDuration = 0.1
            node.position = SCNVector3(Float(x) - Float(o.x), Float(y) - Float(o.y), Float(z) - Float(o.z))
            node.eulerAngles = SCNVector3(0, Float(e["yaw"].double ?? 0), 0)
            SCNTransaction.commit()
        }
        for (id, n) in entityNodes where !seen.contains(id) { n.removeFromParentNode(); entityNodes[id] = nil }
        entityCount = entityNodes.count
    }

    private func makeEntityNode(_ e: JSONValue) -> SCNNode {
        let h = CGFloat(e["height"].double ?? 1.8), w = CGFloat(e["width"].double ?? 0.6)
        let box = SCNBox(width: w, height: h, length: w, chamferRadius: 0)
        let m = SCNMaterial()
        m.lightingModel = .constant
        let type = e["type"].string ?? ""
        let name = e["name"].string ?? ""
        let color: UIColor
        switch type {
        case "player": color = UIColor(red: 0.25, green: 0.55, blue: 1, alpha: 1)
        case "hostile": color = UIColor(red: 0.85, green: 0.2, blue: 0.2, alpha: 1)
        case "animal", "passive", "water_creature", "ambient": color = UIColor(red: 0.35, green: 0.8, blue: 0.35, alpha: 1)
        default: color = name.contains("item") ? UIColor.systemYellow : UIColor.lightGray
        }
        m.diffuse.contents = color
        box.materials = [m]
        let body = SCNNode(geometry: box)
        body.position = SCNVector3(0, Float(h / 2), 0)
        let root = SCNNode()
        root.addChildNode(body)
        if let label = e["username"].string ?? (type == "player" ? name : nil) {
            root.addChildNode(POVRenderer.nameTag(label, height: Float(h) + 0.4))
        }
        return root
    }

    private static func nameTag(_ text: String, height: Float) -> SCNNode {
        let font = UIFont.boldSystemFont(ofSize: 28)
        let size = (text as NSString).size(withAttributes: [.font: font])
        let img = UIGraphicsImageRenderer(size: CGSize(width: size.width + 16, height: size.height + 8)).image { ctx in
            UIColor(white: 0, alpha: 0.45).setFill()
            ctx.fill(CGRect(origin: .zero, size: CGSize(width: size.width + 16, height: size.height + 8)))
            (text as NSString).draw(at: CGPoint(x: 8, y: 4), withAttributes: [.font: font, .foregroundColor: UIColor.white])
        }
        let plane = SCNPlane(width: (size.width + 16) / 80, height: (size.height + 8) / 80)
        let m = SCNMaterial()
        m.lightingModel = .constant
        m.diffuse.contents = img
        m.isDoubleSided = true
        plane.materials = [m]
        let n = SCNNode(geometry: plane)
        n.position = SCNVector3(0, height, 0)
        n.constraints = [SCNBillboardConstraint()]
        return n
    }

    // MARK: Geometry buffers

    struct Buffers {
        var positions: [SIMD3<Float>] = []
        var colors: [SIMD4<Float>] = []
        var indices: [UInt32] = []

        // Face order matches the engine: +x -x +y -y +z -z. Vertices are counter-clockwise from outside.
        static let corners: [[SIMD3<Float>]] = [
            [SIMD3(1, 0, 0), SIMD3(1, 1, 0), SIMD3(1, 1, 1), SIMD3(1, 0, 1)],
            [SIMD3(0, 0, 1), SIMD3(0, 1, 1), SIMD3(0, 1, 0), SIMD3(0, 0, 0)],
            [SIMD3(0, 1, 0), SIMD3(0, 1, 1), SIMD3(1, 1, 1), SIMD3(1, 1, 0)],
            [SIMD3(0, 0, 0), SIMD3(1, 0, 0), SIMD3(1, 0, 1), SIMD3(0, 0, 1)],
            [SIMD3(1, 0, 1), SIMD3(1, 1, 1), SIMD3(0, 1, 1), SIMD3(0, 0, 1)],
            [SIMD3(0, 0, 0), SIMD3(0, 1, 0), SIMD3(1, 1, 0), SIMD3(1, 0, 0)]
        ]
        static let shade: [Float] = [0.8, 0.8, 1.0, 0.5, 0.65, 0.65]

        mutating func addFace(_ f: Int, _ x: Float, _ y: Float, _ z: Float, _ rgb: SIMD3<Float>, liquid: Bool) {
            let base = UInt32(positions.count)
            let s = Buffers.shade[f]
            let col = SIMD4<Float>(rgb.x * s, rgb.y * s, rgb.z * s, 1)
            let top: Float = liquid && f != 3 ? 0.875 : 1   // liquids sit slightly lower
            for c in Buffers.corners[f] {
                positions.append(SIMD3(x + c.x, y + (c.y == 1 ? top : 0), z + c.z))
                colors.append(col)
            }
            indices.append(contentsOf: [base, base + 1, base + 2, base, base + 2, base + 3])
        }

        func geometry() -> SCNGeometry? {
            guard !positions.isEmpty else { return nil }
            let vData = positions.withUnsafeBufferPointer { Data(buffer: $0) }
            let cData = colors.withUnsafeBufferPointer { Data(buffer: $0) }
            let iData = indices.withUnsafeBufferPointer { Data(buffer: $0) }
            let stride = MemoryLayout<SIMD3<Float>>.stride
            let v = SCNGeometrySource(data: vData, semantic: .vertex, vectorCount: positions.count, usesFloatComponents: true,
                                      componentsPerVector: 3, bytesPerComponent: 4, dataOffset: 0, dataStride: stride)
            let c = SCNGeometrySource(data: cData, semantic: .color, vectorCount: colors.count, usesFloatComponents: true,
                                      componentsPerVector: 4, bytesPerComponent: 4, dataOffset: 0, dataStride: MemoryLayout<SIMD4<Float>>.stride)
            let e = SCNGeometryElement(data: iData, primitiveType: .triangles, primitiveCount: indices.count / 3, bytesPerIndex: 4)
            return SCNGeometry(sources: [v, c], elements: [e])
        }
    }

    // MARK: Offscreen rendering (Recording Studio)

    private lazy var offscreen: SCNRenderer = {
        let r = SCNRenderer(device: MTLCreateSystemDefaultDevice(), options: nil)
        r.scene = scene
        r.pointOfView = cameraNode
        return r
    }()

    /// Renders the current POV at the given size without depending on the on-screen view.
    func snapshot(size: CGSize, time: TimeInterval) -> UIImage {
        offscreen.pointOfView = cameraNode
        return offscreen.snapshot(atTime: time, with: size, antialiasingMode: .multisampling2X)
    }
}
