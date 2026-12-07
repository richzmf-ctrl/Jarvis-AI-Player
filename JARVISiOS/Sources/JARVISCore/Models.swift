import Foundation

enum JARVISLimits {
    static let maxSavedPlayers = 20
    static let maxRequestedSimultaneousPlayers = 20
    static let version = "0.1.0"
    static let updateName = "The AI Player Origins Update"
}

struct BehaviorWeights: Codable, Hashable {
    var explore: Double
    var gather: Double
    var social: Double
    var follow: Double
    var combat: Double
    var rest: Double
    var build: Double
}

enum PersonalityPreset: String, Codable, CaseIterable, Identifiable {
    case builder, explorer, redstoneEngineer, survivalExpert, farmer, adventurer, prankster, speedrunner,
         peaceful, competitive, storyteller, villageMayor, architect, treasureHunter, animalCollector,
         merchant, miner, roleplayer, completionist, casual

    var id: String { rawValue }

    var title: String {
        switch self {
        case .builder: return "The Builder"
        case .explorer: return "The Explorer"
        case .redstoneEngineer: return "The Redstone Engineer"
        case .survivalExpert: return "The Survival Expert"
        case .farmer: return "The Farmer"
        case .adventurer: return "The Adventurer"
        case .prankster: return "The Prankster"
        case .speedrunner: return "The Speedrunner"
        case .peaceful: return "The Peaceful Player"
        case .competitive: return "The Competitive Player"
        case .storyteller: return "The Storyteller"
        case .villageMayor: return "The Village Mayor"
        case .architect: return "The Architect"
        case .treasureHunter: return "The Treasure Hunter"
        case .animalCollector: return "The Animal Collector"
        case .merchant: return "The Merchant"
        case .miner: return "The Miner"
        case .roleplayer: return "The Roleplayer"
        case .completionist: return "The Completionist"
        case .casual: return "The Casual Gamer"
        }
    }

    var icon: String {
        switch self {
        case .builder: return "hammer.fill"
        case .explorer: return "map.fill"
        case .redstoneEngineer: return "bolt.fill"
        case .survivalExpert: return "shield.lefthalf.filled"
        case .farmer: return "leaf.fill"
        case .adventurer: return "figure.hiking"
        case .prankster: return "theatermasks.fill"
        case .speedrunner: return "hare.fill"
        case .peaceful: return "sun.max.fill"
        case .competitive: return "trophy.fill"
        case .storyteller: return "book.fill"
        case .villageMayor: return "building.columns.fill"
        case .architect: return "building.2.fill"
        case .treasureHunter: return "diamond.fill"
        case .animalCollector: return "pawprint.fill"
        case .merchant: return "cart.fill"
        case .miner: return "cube.fill"
        case .roleplayer: return "person.2.wave.2.fill"
        case .completionist: return "checkmark.seal.fill"
        case .casual: return "gamecontroller.fill"
        }
    }

    /// Utility weights consumed by JARVIS Craft Brain's decision system.
    var weights: BehaviorWeights {
        switch self {
        case .builder:          return .init(explore: 0.3, gather: 0.9, social: 0.4, follow: 0.3, combat: 0.2, rest: 0.3, build: 1.0)
        case .explorer:         return .init(explore: 1.0, gather: 0.3, social: 0.4, follow: 0.3, combat: 0.4, rest: 0.2, build: 0.2)
        case .redstoneEngineer: return .init(explore: 0.3, gather: 0.8, social: 0.3, follow: 0.2, combat: 0.2, rest: 0.4, build: 0.9)
        case .survivalExpert:   return .init(explore: 0.5, gather: 0.8, social: 0.3, follow: 0.3, combat: 0.8, rest: 0.3, build: 0.5)
        case .farmer:           return .init(explore: 0.2, gather: 0.9, social: 0.5, follow: 0.3, combat: 0.1, rest: 0.5, build: 0.6)
        case .adventurer:       return .init(explore: 0.9, gather: 0.4, social: 0.5, follow: 0.5, combat: 0.7, rest: 0.2, build: 0.2)
        case .prankster:        return .init(explore: 0.5, gather: 0.3, social: 0.9, follow: 0.7, combat: 0.3, rest: 0.2, build: 0.3)
        case .speedrunner:      return .init(explore: 0.8, gather: 0.8, social: 0.1, follow: 0.1, combat: 0.6, rest: 0.0, build: 0.1)
        case .peaceful:         return .init(explore: 0.4, gather: 0.5, social: 0.7, follow: 0.5, combat: 0.0, rest: 0.8, build: 0.5)
        case .competitive:      return .init(explore: 0.5, gather: 0.7, social: 0.4, follow: 0.3, combat: 1.0, rest: 0.1, build: 0.3)
        case .storyteller:      return .init(explore: 0.6, gather: 0.3, social: 1.0, follow: 0.6, combat: 0.2, rest: 0.4, build: 0.3)
        case .villageMayor:     return .init(explore: 0.3, gather: 0.5, social: 1.0, follow: 0.4, combat: 0.3, rest: 0.3, build: 0.7)
        case .architect:        return .init(explore: 0.4, gather: 0.8, social: 0.3, follow: 0.2, combat: 0.1, rest: 0.3, build: 1.0)
        case .treasureHunter:   return .init(explore: 0.9, gather: 0.7, social: 0.3, follow: 0.2, combat: 0.5, rest: 0.1, build: 0.1)
        case .animalCollector:  return .init(explore: 0.7, gather: 0.4, social: 0.6, follow: 0.4, combat: 0.0, rest: 0.4, build: 0.4)
        case .merchant:         return .init(explore: 0.4, gather: 0.8, social: 0.9, follow: 0.4, combat: 0.2, rest: 0.3, build: 0.4)
        case .miner:            return .init(explore: 0.3, gather: 1.0, social: 0.2, follow: 0.2, combat: 0.4, rest: 0.2, build: 0.2)
        case .roleplayer:       return .init(explore: 0.5, gather: 0.4, social: 0.9, follow: 0.6, combat: 0.3, rest: 0.4, build: 0.4)
        case .completionist:    return .init(explore: 0.8, gather: 0.8, social: 0.3, follow: 0.2, combat: 0.5, rest: 0.1, build: 0.5)
        case .casual:           return .init(explore: 0.5, gather: 0.5, social: 0.6, follow: 0.5, combat: 0.3, rest: 0.7, build: 0.4)
        }
    }

    var summary: String {
        switch self {
        case .builder: return "Gathers materials and dreams up builds around the base."
        case .explorer: return "Always heading over the next hill to see what's there."
        case .redstoneEngineer: return "Collects resources for contraptions and loves mechanisms."
        case .survivalExpert: return "Careful, prepared, and quick to fight off threats."
        case .farmer: return "Prefers crops, animals and a calm routine near home."
        case .adventurer: return "Seeks danger and long journeys with friends."
        case .prankster: return "Follows people around and keeps chat lively."
        case .speedrunner: return "Efficient, fast and focused on progress."
        case .peaceful: return "Avoids fights and enjoys company and scenery."
        case .competitive: return "Wants to win every challenge and fight every mob."
        case .storyteller: return "Narrates everything and builds lore from real events."
        case .villageMayor: return "Organises people and projects; a natural host."
        case .architect: return "Plans large structures and gathers lots of blocks."
        case .treasureHunter: return "Roams far looking for valuable finds."
        case .animalCollector: return "Seeks out animals and protects them."
        case .merchant: return "Gathers goods and chats up anyone about trades."
        case .miner: return "Digs constantly; happiest with a full inventory."
        case .roleplayer: return "Stays in character and loves social scenes."
        case .completionist: return "Wants to do and see everything on the server."
        case .casual: return "Plays at a relaxed pace, a bit of everything."
        }
    }
}

struct PersonalityTraits: Codable, Hashable {
    var humor: Double = 0.5
    var loyalty: Double = 0.5
    var creativity: Double = 0.5
    var leadership: Double = 0.5
    var riskTolerance: Double = 0.5
    var socialConfidence: Double = 0.5
    var combatAbility: Double = 0.5
}

enum SkillLevel: String, Codable, CaseIterable, Identifiable {
    case beginner, intermediate, advanced, expert
    var id: String { rawValue }
    var speedMultiplier: Double {
        switch self { case .beginner: return 0.85; case .intermediate: return 0.95; case .advanced: return 1.0; case .expert: return 1.0 }
    }
}

enum SkinModel: String, Codable, CaseIterable, Identifiable {
    case classic, slim
    var id: String { rawValue }
    var title: String { self == .classic ? "Classic (4px arms)" : "Slim (3px arms)" }
}

enum OutfitKind: String, Codable, CaseIterable, Identifiable {
    case everyday, mining, exploring, winter, christmas, summer, event, roleplay
    var id: String { rawValue }
    var title: String { rawValue.capitalized }
}

enum ScheduleMode: String, Codable, CaseIterable, Identifiable {
    case manual, followSchedule, automatic
    var id: String { rawValue }
    var title: String {
        switch self {
        case .manual: return "Manual only"
        case .followSchedule: return "Follow schedule"
        case .automatic: return "Join automatically (random sessions)"
        }
    }
}

struct AvailabilitySchedule: Codable, Hashable {
    var mode: ScheduleMode = .manual
    var startHour: Int = 15
    var endHour: Int = 22
    var activeDays: Set<Int> = Set(1...7) // Calendar weekday numbers, 1 = Sunday
    var averageSessionMinutes: Int = 30
    var randomness: Double = 0.4

    func isWithinHours(_ date: Date = Date()) -> Bool {
        let cal = Calendar.current
        let weekday = cal.component(.weekday, from: date)
        guard activeDays.contains(weekday) else { return false }
        let h = cal.component(.hour, from: date)
        if startHour <= endHour { return h >= startHour && h < endHour }
        return h >= startHour || h < endHour
    }
}

struct VoiceProfile: Codable, Hashable {
    var pitch: Float = 1.0       // AVSpeechUtterance pitchMultiplier 0.5 – 2.0
    var rate: Float = 0.5        // AVSpeechUtterance rate 0 – 1
    var voiceIdentifier: String? = nil
    var styleName: String = "Bright"
}

struct AIPlayerProfile: Codable, Identifiable, Hashable {
    var id = UUID()
    var firstName: String
    var username: String
    var nickname: String
    var fictionalAge: Int
    var pronouns: String
    var preset: PersonalityPreset
    var traits = PersonalityTraits()
    var voice = VoiceProfile()
    var skinSeed: UInt64 = UInt64.random(in: 1...UInt64.max)
    var skinModel: SkinModel = .classic
    var activeOutfit: OutfitKind = .everyday
    var favoriteActivities: [String] = []
    var buildingStyle: String = "Rustic"
    var skillLevel: SkillLevel = .intermediate
    var preferredBiome: String = "Plains"
    var favoriteBlocks: [String] = []
    var youtubeStyle: String = "Energetic vlog"
    var personalGoals: [String] = []
    var dailyRoutine: String = ""
    var schedule = AvailabilitySchedule()
    var ownerName: String = ""
    var createdAt = Date()
    var episodeCount: Int = 0
    var aiPaused: Bool = false
    /// Personality drift accumulated through actual gameplay (see PlayerMemory).
    var experience: Double = 0

    var displayName: String { nickname.isEmpty ? firstName : "\(firstName) “\(nickname)”" }
}

enum MinecraftEdition: String, Codable, CaseIterable, Identifiable {
    case java, bedrock, crossplay
    var id: String { rawValue }
    var title: String {
        switch self {
        case .java: return "Java Edition"
        case .bedrock: return "Bedrock Edition"
        case .crossplay: return "Java + Bedrock Crossplay (Geyser/Floodgate)"
        }
    }
}

enum ServerSoftware: String, Codable, CaseIterable, Identifiable {
    case vanilla, paper, fabric, neoforge, bedrockDedicated
    var id: String { rawValue }
    var title: String {
        switch self {
        case .vanilla: return "Vanilla"
        case .paper: return "Paper"
        case .fabric: return "Fabric"
        case .neoforge: return "NeoForge"
        case .bedrockDedicated: return "Bedrock Dedicated Server"
        }
    }
}

/// Honest hosting classification required by the V0.1.0 brief.
enum HostingKind: String, Codable, CaseIterable, Identifiable {
    case externalServer, configurationPackage, phoneHostedExperimental
    var id: String { rawValue }
    var title: String {
        switch self {
        case .externalServer: return "External compatible Minecraft server"
        case .configurationPackage: return "Server configuration package"
        case .phoneHostedExperimental: return "Native iPhone-hosted server (not available in V0.1.0)"
        }
    }
}

struct SMPConfig: Codable, Hashable {
    var description: String = "A JARVIS AI SMP"
    var motd: String = "J.A.R.V.I.S. SMP"
    var seed: String = ""
    var difficulty: String = "normal"
    var gamemode: String = "survival"
    var hardcore: Bool = false
    var maxPlayers: Int = 30
    var pvp: Bool = true
    var onlineMode: Bool = false
    var whitelist: [String] = []
    var operators: [String] = []
    var viewDistance: Int = 8
    var simulationDistance: Int = 6
    var gamerules: [String: String] = ["keepInventory": "false", "doDaylightCycle": "true", "playersSleepingPercentage": "50"]
    var software: ServerSoftware = .paper
    var enableSimpleVoiceChat: Bool = true
    var backupIntervalHours: Int = 6
}

struct ServerProfile: Codable, Identifiable, Hashable {
    var id = UUID()
    var name: String
    var host: String
    var port: Int = 25565
    var edition: MinecraftEdition = .java
    var hosting: HostingKind = .externalServer
    var config = SMPConfig()
    var createdAt = Date()
    var lastStatus: ServerStatus?

    static func == (a: ServerProfile, b: ServerProfile) -> Bool { a.id == b.id && a.name == b.name && a.host == b.host && a.port == b.port && a.config == b.config && a.edition == b.edition && a.hosting == b.hosting }
    func hash(into h: inout Hasher) { h.combine(id) }
}
