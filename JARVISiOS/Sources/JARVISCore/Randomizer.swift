import Foundation

/// AI Player Randomizer: original profiles, personalities and preferences.
enum PlayerRandomizer {
    static let firstNames = ["Ava", "Milo", "Nova", "Theo", "Luna", "Finn", "Iris", "Kai", "Zara", "Otis", "Rae", "Jasper", "Mira",
                             "Leo", "Wren", "Ezra", "Skye", "Bodhi", "Juno", "Rowan", "Cleo", "Arlo", "Piper", "Remy", "Sage", "Nico"]
    static let nickParts = ["Pixel", "Block", "Ember", "Frost", "Echo", "Ridge", "Byte", "Comet", "Moss", "Quartz", "Glow", "Drift", "Rune", "Spark"]
    static let biomes = ["Plains", "Forest", "Taiga", "Desert", "Jungle", "Savanna", "Mountains", "Swamp", "Cherry Grove", "Mushroom Fields", "Snowy Tundra", "Badlands", "Ocean"]
    static let styles = ["Rustic", "Medieval", "Modern", "Japanese", "Fantasy", "Steampunk", "Nordic", "Underground", "Treehouse", "Futuristic"]
    static let blocks = ["Oak Log", "Spruce Planks", "Cobblestone", "Deepslate Bricks", "Sand", "Clay", "Birch Log", "Cherry Planks", "Mossy Stone Bricks", "Copper"]
    static let activities = ["building", "mining", "exploring caves", "farming", "taming animals", "trading with villagers", "redstone", "fishing",
                             "decorating", "boat trips", "monster hunting", "collecting flowers", "map making", "storytelling"]
    static let ytStyles = ["Energetic vlog", "Calm and cozy", "Comedy and pranks", "Tutorial explainer", "Cinematic storyteller", "Competitive hardcore", "Roleplay drama"]
    static let goals = ["Build a castle on the hill", "Find diamonds", "Tame a dog and a cat", "Start a village shop", "Map the whole spawn area",
                        "Build a giant tree house", "Collect every flower", "Win the next building competition", "Become village mayor",
                        "Build a secret underground base", "Reach the Nether", "Make friends with everyone on the server"]
    static let pronouns = ["she/her", "he/him", "they/them"]

    static func make(existing: [AIPlayerProfile]) -> AIPlayerProfile {
        var g = SystemRandomNumberGenerator()
        let taken = Set(existing.map { $0.username.lowercased() })
        let first = firstNames.filter { n in !existing.contains { $0.firstName == n } }.randomElement() ?? firstNames.randomElement()!
        var username = ""
        for _ in 0..<50 {
            let candidate = [first + nickParts.randomElement()!, first + "_" + String(Int.random(in: 10...999)),
                             nickParts.randomElement()! + first, first + "Craft"].randomElement()!
            if candidate.count <= 16 && !taken.contains(candidate.lowercased()) { username = candidate; break }
        }
        if username.isEmpty { username = "Jarvis\(Int.random(in: 1000...9999))" }
        let preset = PersonalityPreset.allCases.randomElement(using: &g)!
        func r() -> Double { (Double.random(in: 0.15...0.95) * 100).rounded() / 100 }
        var traits = PersonalityTraits(humor: r(), loyalty: r(), creativity: r(), leadership: r(), riskTolerance: r(), socialConfidence: r(), combatAbility: r())
        switch preset {
        case .competitive, .survivalExpert: traits.combatAbility = max(traits.combatAbility, 0.7)
        case .peaceful, .animalCollector: traits.combatAbility = min(traits.combatAbility, 0.3); traits.riskTolerance = min(traits.riskTolerance, 0.4)
        case .prankster: traits.humor = max(traits.humor, 0.8)
        case .villageMayor: traits.leadership = max(traits.leadership, 0.8); traits.socialConfidence = max(traits.socialConfidence, 0.7)
        case .builder, .architect, .redstoneEngineer: traits.creativity = max(traits.creativity, 0.75)
        default: break
        }
        let start = [9, 12, 15, 17, 19].randomElement()!
        return AIPlayerProfile(
            firstName: first, username: username,
            nickname: nickParts.randomElement()!,
            fictionalAge: Int.random(in: 16...40),
            pronouns: pronouns.randomElement()!,
            preset: preset, traits: traits,
            voice: VoiceProfile(pitch: Float.random(in: 0.8...1.3), rate: Float.random(in: 0.45...0.56), voiceIdentifier: nil,
                                styleName: ["Bright", "Warm", "Calm", "Excited", "Deep"].randomElement()!),
            skinModel: Bool.random() ? .classic : .slim,
            favoriteActivities: Array(activities.shuffled().prefix(3)),
            buildingStyle: styles.randomElement()!,
            skillLevel: SkillLevel.allCases.randomElement()!,
            preferredBiome: biomes.randomElement()!,
            favoriteBlocks: Array(blocks.shuffled().prefix(2)),
            youtubeStyle: ytStyles.randomElement()!,
            personalGoals: Array(goals.shuffled().prefix(2)),
            dailyRoutine: "Logs in around \(start):00, \(activities.randomElement()!) first, then \(activities.randomElement()!) with friends.",
            schedule: AvailabilitySchedule(mode: .manual, startHour: start, endHour: min(23, start + Int.random(in: 2...5)),
                                           activeDays: Set(1...7), averageSessionMinutes: [15, 20, 30, 45].randomElement()!, randomness: 0.4))
    }
}
