import Foundation

/// Deterministic SplitMix64 generator so the same seed always produces the same skin.
struct SeededRandom: RandomNumberGenerator {
    private var state: UInt64
    init(seed: UInt64) { state = seed == 0 ? 0x9E3779B97F4A7C15 : seed }
    mutating func next() -> UInt64 {
        state &+= 0x9E3779B97F4A7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58476D1CE4E5B9
        z = (z ^ (z >> 27)) &* 0x94D049BB133111EB
        return z ^ (z >> 31)
    }
}

struct SkinRecipe: Codable, Hashable {
    var skinTone: UInt32
    var hair: UInt32
    var hairStyle: Int        // 0 short, 1 long, 2 bald-ish, 3 spiky, 4 ponytail
    var eyes: UInt32
    var shirt: UInt32
    var shirtAccent: UInt32
    var pants: UInt32
    var shoes: UInt32
    var hasGlasses: Bool
    var outfit: OutfitKind

    static func random(seed: UInt64, outfit: OutfitKind) -> SkinRecipe {
        var g = SeededRandom(seed: seed)
        let tones: [UInt32] = [0xF5D3B3, 0xE8B98F, 0xC68E62, 0xA86B45, 0x7C4A2D, 0x5A3520, 0xFFE0C4]
        let hairs: [UInt32] = [0x2B1B10, 0x5A3A1E, 0x8B5A2B, 0xD9B25F, 0xF2E3A0, 0x101010, 0xB0381E, 0x6E6E6E, 0x3E64C8, 0xC8509A]
        let eyes: [UInt32] = [0x3A6EA5, 0x3D7A3A, 0x5A3A1E, 0x2B2B2B, 0x7A5AC8]
        let clothes: [UInt32] = [0x2F6FD6, 0xD63A2F, 0x2FA84F, 0xE3B52B, 0x7B3FD6, 0x1E1E28, 0xF0F0F0, 0x18A0B8, 0xE06A1B, 0x8B5A2B]
        let pants: [UInt32] = [0x283C6E, 0x3A3A3A, 0x5A4632, 0x1E2A3A, 0x6E5A3C]
        let shoes: [UInt32] = [0x3A2A1E, 0x1E1E1E, 0xEDEDED, 0x6E3A1E]
        var r = SkinRecipe(skinTone: tones.randomElement(using: &g)!, hair: hairs.randomElement(using: &g)!,
                           hairStyle: Int.random(in: 0...4, using: &g), eyes: eyes.randomElement(using: &g)!,
                           shirt: clothes.randomElement(using: &g)!, shirtAccent: clothes.randomElement(using: &g)!,
                           pants: pants.randomElement(using: &g)!, shoes: shoes.randomElement(using: &g)!,
                           hasGlasses: Int.random(in: 0..<6, using: &g) == 0, outfit: outfit)
        switch outfit {
        case .christmas: r.shirt = 0xC81E1E; r.shirtAccent = 0xF5F5F5; r.pants = 0x1E6E2A
        case .winter: r.shirt = 0x3A5A8C; r.shirtAccent = 0xE8E8F0
        case .mining: r.shirt = 0x5A5A5A; r.shirtAccent = 0xE3B52B; r.pants = 0x3A3A3A
        case .summer: r.shirtAccent = 0xF5F5F5
        case .exploring: r.shirt = 0x6E7A3A; r.pants = 0x5A4632
        default: break
        }
        return r
    }
}

/// JARVIS SKIN FORGE V1 – local procedural skin generator producing standard 64x64 skins.
enum SkinGenerator {
    static func generate(_ recipe: SkinRecipe, model: SkinModel, seed: UInt64) -> SkinImage {
        var img = SkinImage(model: model)
        var g = SeededRandom(seed: seed ^ 0xA5A5_5A5A)
        let (base, overlay) = SkinPart.layout(model)
        let skin = RGB(recipe.skinTone), hair = RGB(recipe.hair), shirt = RGB(recipe.shirt)
        let accent = RGB(recipe.shirtAccent), pants = RGB(recipe.pants), shoes = RGB(recipe.shoes)

        func noisyFill(_ rect: (x: Int, y: Int, w: Int, h: Int), _ c: RGB, amount: Double = 0.08) {
            for yy in rect.y..<(rect.y + rect.h) {
                for xx in rect.x..<(rect.x + rect.w) {
                    let f = 1 + Double.random(in: -amount...amount, using: &g)
                    let s = c.shaded(f)
                    img[xx, yy] = (s.r, s.g, s.b, 255)
                }
            }
        }

        // Base layer
        for part in base {
            let color: RGB
            switch part.name {
            case "head": color = skin
            case "body": color = shirt
            case "rightArm", "leftArm": color = skin
            default: color = pants
            }
            for f in part.faces { noisyFill(f, color) }
        }

        // Head details
        let head = base[0]
        noisyFill(head.top, hair, amount: 0.12)
        noisyFill(head.back, hair, amount: 0.12)
        let hairDepth: Int = recipe.hairStyle == 2 ? 1 : (recipe.hairStyle == 1 || recipe.hairStyle == 4 ? 6 : 3)
        for side in [head.right, head.left] {
            noisyFill((side.x, side.y, side.w, min(side.h, hairDepth)), hair, amount: 0.12)
        }
        let f = head.front
        noisyFill((f.x, f.y, 8, recipe.hairStyle == 2 ? 1 : 2), hair, amount: 0.12)
        if recipe.hairStyle == 1 {
            noisyFill((f.x, f.y + 2, 1, 5), hair); noisyFill((f.x + 7, f.y + 2, 1, 5), hair)
        }
        if recipe.hairStyle == 3 {
            for i in stride(from: 0, to: 8, by: 2) { img[f.x + i, f.y + 2] = (hair.r, hair.g, hair.b, 255) }
        }
        // Eyes (row 4), brows, nose, mouth
        let eye = RGB(recipe.eyes)
        let white = RGB(0xF5F5F5)
        img[f.x + 1, f.y + 4] = (white.r, white.g, white.b, 255)
        img[f.x + 2, f.y + 4] = (eye.r, eye.g, eye.b, 255)
        img[f.x + 5, f.y + 4] = (eye.r, eye.g, eye.b, 255)
        img[f.x + 6, f.y + 4] = (white.r, white.g, white.b, 255)
        let brow = hair.shaded(0.8)
        for x in [1, 2, 5, 6] { img[f.x + x, f.y + 3] = (brow.r, brow.g, brow.b, 255) }
        let nose = skin.shaded(0.88)
        img[f.x + 3, f.y + 5] = (nose.r, nose.g, nose.b, 255); img[f.x + 4, f.y + 5] = (nose.r, nose.g, nose.b, 255)
        let mouth = skin.shaded(0.62)
        for x in 3...4 { img[f.x + x, f.y + 6] = (mouth.r, mouth.g, mouth.b, 255) }
        if recipe.hasGlasses {
            let gl = RGB(0x202020)
            for x in 0...7 where x != 3 && x != 4 { img[f.x + x, f.y + 4] = x == 0 || x == 7 ? (gl.r, gl.g, gl.b, 255) : img[f.x + x, f.y + 4] }
            img[f.x + 3, f.y + 4] = (gl.r, gl.g, gl.b, 255); img[f.x + 4, f.y + 4] = (gl.r, gl.g, gl.b, 255)
        }

        // Sleeves: upper part of arms = shirt
        for arm in [base[2], base[3]] {
            noisyFill(arm.top, shirt)
            for face in [arm.right, arm.front, arm.left, arm.back] {
                noisyFill((face.x, face.y, face.w, recipe.outfit == .summer ? 3 : (recipe.outfit == .winter || recipe.outfit == .christmas ? 11 : 5)), shirt)
            }
        }
        // Shirt accent stripe + collar
        let body = base[1]
        noisyFill((body.front.x, body.front.y + 5, 8, 1), accent)
        noisyFill((body.front.x + 3, body.front.y, 2, 2), skin)
        noisyFill((body.back.x, body.back.y + 5, 8, 1), accent)
        // Belt and shoes
        for leg in [base[4], base[5]] {
            for face in [leg.right, leg.front, leg.left, leg.back] {
                noisyFill((face.x, face.y + face.h - 2, face.w, 2), shoes)
                if recipe.outfit == .summer { noisyFill((face.x, face.y + 5, face.w, 5), skin) }
            }
            noisyFill(leg.bottom, shoes)
        }
        noisyFill((body.front.x, body.front.y + 11, 8, 1), RGB(0x3A2A1E))

        // Overlay accessories by outfit
        let hat = overlay[0]
        switch recipe.outfit {
        case .winter, .christmas:
            let beanie = recipe.outfit == .christmas ? RGB(0xC81E1E) : RGB(0x2F6FD6)
            noisyFill(hat.top, beanie)
            for face in [hat.right, hat.front, hat.left, hat.back] {
                noisyFill((face.x, face.y, face.w, 3), beanie)
                noisyFill((face.x, face.y + 3, face.w, 1), RGB(0xF5F5F5))
            }
            let jacket = overlay[1]
            noisyFill((jacket.front.x, jacket.front.y, 8, 2), recipe.outfit == .christmas ? RGB(0x1E6E2A) : RGB(0xC81E1E)) // scarf
        case .mining:
            let helmet = RGB(0xE3B52B)
            noisyFill(hat.top, helmet)
            for face in [hat.right, hat.front, hat.left, hat.back] { noisyFill((face.x, face.y, face.w, 2), helmet) }
            img[hat.front.x + 3, hat.front.y + 1] = (255, 250, 200, 255); img[hat.front.x + 4, hat.front.y + 1] = (255, 250, 200, 255)
        case .exploring:
            let brim = RGB(0x8B6A3A)
            noisyFill(hat.top, brim)
            for face in [hat.right, hat.front, hat.left, hat.back] { noisyFill((face.x, face.y, face.w, 1), brim) }
        case .event, .roleplay:
            let crown = RGB(0xF0C020)
            for face in [hat.right, hat.front, hat.left, hat.back] {
                for x in stride(from: 0, to: face.w, by: 2) { img[face.x + x, face.y] = (crown.r, crown.g, crown.b, 255) }
            }
        default:
            break
        }
        return img
    }
}
