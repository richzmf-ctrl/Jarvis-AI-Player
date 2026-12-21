import SwiftUI
import SceneKit

/// The blocks around a player or AI player, as a 3D model you can spin and pinch.
struct BuildsView: View {
    @EnvironmentObject var client: DirectorClient
    let subjectId: String
    @State private var scene: SCNScene?
    @State private var message = "Loading builds…"
    @State private var radius = 24

    var body: some View {
        ZStack(alignment: .bottom) {
            if let scene {
                SceneView(scene: scene, options: [.allowsCameraControl, .autoenablesDefaultLighting])
                    .ignoresSafeArea(edges: .bottom)
            } else {
                Text(message).foregroundStyle(.secondary).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            Picker("Area", selection: $radius) {
                Text("Close").tag(12)
                Text("Medium").tag(24)
                Text("Wide").tag(32)
            }
            .pickerStyle(.segmented)
            .padding()
            .background(.ultraThinMaterial)
        }
        .background(Color.black)
        .navigationTitle(client.state?.subjects.first { $0.id == subjectId }?.name ?? "Builds")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: radius) { await load() }
    }

    private func load() async {
        do {
            let b = try await client.builds(subject: subjectId, radius: radius)
            if b.voxels.isEmpty { message = "Nothing loaded around them right now."; scene = nil; return }
            scene = VoxelScene.make(b.voxels)
        } catch {
            message = error.localizedDescription
        }
    }
}

enum VoxelScene {
    private struct P: Hashable { let x, y, z: Int }

    static func make(_ flat: [Int]) -> SCNScene {
        var map: [P: Int] = [:]
        var i = 0
        while i + 3 < flat.count {
            map[P(x: flat[i], y: flat[i + 1], z: flat[i + 2])] = flat[i + 3]
            i += 4
        }
        var verts: [SCNVector3] = [], normals: [SCNVector3] = [], colors: [Float] = [], idx: [UInt32] = []
        let faces: [(dir: (Int, Int, Int), n: SCNVector3, quad: [(Float, Float, Float)])] = [
            ((1, 0, 0), SCNVector3(1, 0, 0), [(1, 0, 0), (1, 1, 0), (1, 1, 1), (1, 0, 1)]),
            ((-1, 0, 0), SCNVector3(-1, 0, 0), [(0, 0, 1), (0, 1, 1), (0, 1, 0), (0, 0, 0)]),
            ((0, 1, 0), SCNVector3(0, 1, 0), [(0, 1, 0), (0, 1, 1), (1, 1, 1), (1, 1, 0)]),
            ((0, -1, 0), SCNVector3(0, -1, 0), [(0, 0, 1), (0, 0, 0), (1, 0, 0), (1, 0, 1)]),
            ((0, 0, 1), SCNVector3(0, 0, 1), [(1, 0, 1), (1, 1, 1), (0, 1, 1), (0, 0, 1)]),
            ((0, 0, -1), SCNVector3(0, 0, -1), [(0, 0, 0), (0, 1, 0), (1, 1, 0), (1, 0, 0)])
        ]
        for (p, rgb) in map {
            let r = Float((rgb >> 16) & 255) / 255, g = Float((rgb >> 8) & 255) / 255, b = Float(rgb & 255) / 255
            for f in faces where map[P(x: p.x + f.dir.0, y: p.y + f.dir.1, z: p.z + f.dir.2)] == nil {
                let base = UInt32(verts.count)
                let shade: Float = f.dir.1 == 1 ? 1.0 : (f.dir.1 == -1 ? 0.55 : 0.8)
                for q in f.quad {
                    verts.append(SCNVector3(Float(p.x) + q.0, Float(p.y) + q.1, Float(p.z) + q.2))
                    normals.append(f.n)
                    colors.append(contentsOf: [r * shade, g * shade, b * shade])
                }
                idx.append(contentsOf: [base, base + 1, base + 2, base, base + 2, base + 3])
            }
        }
        let colorData = colors.withUnsafeBufferPointer { Data(buffer: $0) }
        let geo = SCNGeometry(sources: [
            SCNGeometrySource(vertices: verts),
            SCNGeometrySource(normals: normals),
            SCNGeometrySource(data: colorData, semantic: .color, vectorCount: verts.count, usesFloatComponents: true,
                              componentsPerVector: 3, bytesPerComponent: MemoryLayout<Float>.size, dataOffset: 0,
                              dataStride: MemoryLayout<Float>.size * 3)
        ], elements: [SCNGeometryElement(indices: idx, primitiveType: .triangles)])
        let mat = SCNMaterial()
        mat.diffuse.contents = UIColor.white
        mat.lightingModel = .lambert
        geo.materials = [mat]

        let scene = SCNScene()
        scene.background.contents = UIColor(red: 0.03, green: 0.05, blue: 0.08, alpha: 1)
        scene.rootNode.addChildNode(SCNNode(geometry: geo))
        let marker = SCNNode(geometry: SCNCylinder(radius: 0.35, height: 1.8))
        marker.geometry?.firstMaterial?.diffuse.contents = UIColor.systemGreen
        marker.geometry?.firstMaterial?.emission.contents = UIColor.systemGreen
        marker.position = SCNVector3(0.5, 0.9, 0.5)
        scene.rootNode.addChildNode(marker)
        let cam = SCNNode()
        cam.camera = SCNCamera()
        cam.camera?.zFar = 500
        cam.position = SCNVector3(28, 30, 28)
        cam.look(at: SCNVector3(0, 0, 0))
        scene.rootNode.addChildNode(cam)
        let sun = SCNNode()
        sun.light = SCNLight()
        sun.light?.type = .directional
        sun.eulerAngles = SCNVector3(-Float.pi / 3, Float.pi / 4, 0)
        scene.rootNode.addChildNode(sun)
        return scene
    }
}
