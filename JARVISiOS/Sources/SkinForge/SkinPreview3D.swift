import SwiftUI
import SceneKit
import UIKit

/// 3D rotating player preview built from the 64x64 skin texture with SceneKit boxes.
struct SkinPreview3D: UIViewRepresentable {
    let skin: SkinImage

    func makeUIView(context: Context) -> SCNView {
        let v = SCNView()
        v.backgroundColor = .clear
        v.allowsCameraControl = true
        v.autoenablesDefaultLighting = true
        v.antialiasingMode = .multisampling4X
        v.scene = SkinPreview3D.scene(for: skin)
        return v
    }

    func updateUIView(_ v: SCNView, context: Context) {
        v.scene = SkinPreview3D.scene(for: skin)
    }

    static func scene(for skin: SkinImage) -> SCNScene {
        let scene = SCNScene()
        let root = SCNNode()
        scene.rootNode.addChildNode(root)
        guard let tex = skin.cgImage else { return scene }
        let (base, overlay) = SkinPart.layout(skin.model)
        let aw = CGFloat(skin.model == .slim ? 3 : 4)
        // positions in pixels (1 unit = 1 skin pixel), y up; feet at 0
        let placements: [String: SCNVector3] = [
            "head": SCNVector3(0, 28, 0), "body": SCNVector3(0, 18, 0),
            "rightArm": SCNVector3(Float(-(4 + aw / 2)), 18, 0), "leftArm": SCNVector3(Float(4 + aw / 2), 18, 0),
            "rightLeg": SCNVector3(-2, 6, 0), "leftLeg": SCNVector3(2, 6, 0)
        ]
        let overlayFor = ["head": "hat", "body": "jacket", "rightArm": "rightSleeve", "leftArm": "leftSleeve", "rightLeg": "rightPants", "leftLeg": "leftPants"]
        for part in base {
            guard let pos = placements[part.name] else { continue }
            root.addChildNode(box(part, tex: tex, inflate: 0, at: pos))
            if let oname = overlayFor[part.name], let o = overlay.first(where: { $0.name == oname }) {
                root.addChildNode(box(o, tex: tex, inflate: part.name == "head" ? 0.5 : 0.25, at: pos))
            }
        }
        root.runAction(.repeatForever(.rotateBy(x: 0, y: .pi * 2, z: 0, duration: 10)))
        let cam = SCNNode()
        cam.camera = SCNCamera()
        cam.position = SCNVector3(0, 18, 55)
        scene.rootNode.addChildNode(cam)
        return scene
    }

    private static func box(_ p: SkinPart, tex: CGImage, inflate: CGFloat, at pos: SCNVector3) -> SCNNode {
        let g = SCNBox(width: CGFloat(p.w) + inflate * 2, height: CGFloat(p.h) + inflate * 2, length: CGFloat(p.d) + inflate * 2, chamferRadius: 0)
        // SCNBox material order: front, right, back, left, top, bottom
        let faces = [p.front, p.left, p.back, p.right, p.top, p.bottom]
        g.materials = faces.map { f in
            let m = SCNMaterial()
            if let crop = tex.cropping(to: CGRect(x: f.x, y: f.y, width: f.w, height: f.h)) {
                m.diffuse.contents = UIImage(cgImage: crop)
            }
            m.diffuse.magnificationFilter = .nearest
            m.diffuse.minificationFilter = .nearest
            m.transparencyMode = .aOne
            m.isDoubleSided = inflate > 0
            return m
        }
        let n = SCNNode(geometry: g)
        n.position = pos
        return n
    }
}
