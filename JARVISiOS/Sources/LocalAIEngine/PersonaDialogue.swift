import Foundation

/// Situations an AI player may speak about. Each carries the real facts it refers to.
enum DialogueSituation {
    case joined(server: String, knownPlayers: [String])
    case greet(player: String, affinity: Double, sharedMemory: String?)
    case acceptFollow(player: String)
    case declineFollow(player: String)
    case stopRequested(player: String)
    case status(activity: String, health: Int, food: Int, mined: Int, memories: Int)
    case died(cause: String)
    case respawned
    case minedMilestone(block: String, count: Int)
    case spottedHostile(name: String)
    case leaving(reason: String)
    case startingActivity(String)
    case reply(to: String, message: String, memory: String?)
    case invite(player: String, activity: String)
}

/// JARVIS Craft Brain dialogue composer.
///
/// V0.1.0 status: rule-based, personality-conditioned composition from real gameplay facts.
/// It is the fallback path of the LocalAIEngine; when an on-device LLM backend is linked,
/// `LocalAIEngine` routes the same situations to the model with a per-player persona context.
struct PersonaDialogue {
    let profile: AIPlayerProfile
    var rng = SystemRandomNumberGenerator()

    private func pick(_ options: [String]) -> String {
        var g = rng
        return options.randomElement(using: &g) ?? ""
    }

    private var energetic: Bool { profile.traits.humor > 0.6 || profile.preset == .prankster || profile.preset == .competitive }
    private var formal: Bool { profile.preset == .villageMayor || profile.preset == .roleplayer || profile.preset == .storyteller }

    private var interjection: String {
        if energetic { return pick(["Yo", "Ayy", "Let's gooo", "Okay okay", "Hey hey"]) }
        if formal { return pick(["Greetings", "Well met", "Ah", "Good day"]) }
        return pick(["Hey", "Hi", "Oh hey", "Hello"])
    }

    func line(for s: DialogueSituation) -> String {
        switch s {
        case .joined(let server, let known):
            if let friend = known.first {
                return "\(interjection) \(friend)! \(profile.firstName) is back on \(server)."
            }
            return pick(["\(interjection) everyone, \(profile.firstName) here.",
                         "\(interjection)! Ready for another day on \(server).",
                         "Logged in. \(goalPhrase)"])
        case .greet(let player, let affinity, let memory):
            var base: String
            if affinity > 0.5 { base = pick(["\(player)! My favourite person on the server.", "\(interjection) \(player), missed you!"]) }
            else if affinity < -0.3 { base = pick(["Oh. It's \(player).", "\(player)... I'm watching you."]) }
            else { base = "\(interjection) \(player)!" }
            if let memory { base += " Remember when \(memory)?" }
            return base
        case .acceptFollow(let player):
            if profile.traits.loyalty > 0.6 { return pick(["Right behind you, \(player)!", "On my way, \(player)."]) }
            return pick(["Sure, I'll tag along.", "Okay \(player), lead the way."])
        case .declineFollow(let player):
            return "Sorry \(player), I'm busy with my own project right now."
        case .stopRequested:
            return pick(["Stopping here.", "Okay, I'll hang around.", "Got it, pausing."])
        case .status(let activity, let health, let food, let mined, let memories):
            return "I'm \(activity). Health \(health)/20, food \(food)/20, \(mined) blocks mined this session, \(memories) memories so far."
        case .died(let cause):
            if energetic { return pick(["NOOO! \(cause). That was not the plan.", "Bro. \(cause). Again?!"]) }
            return pick(["Well... \(cause). Respawning.", "Ouch. \(cause)."])
        case .respawned:
            return pick(["Back again.", "Respawned. Where was I?", "Okay, round two."])
        case .minedMilestone(let block, let count):
            return pick(["That's \(count) \(block.replacingOccurrences(of: "_", with: " ")) so far!",
                         "\(count) \(block.replacingOccurrences(of: "_", with: " ")) collected. \(goalPhrase)"])
        case .spottedHostile(let name):
            if profile.traits.combatAbility > 0.6 { return "A \(name)? Come here!" }
            return pick(["Uh oh, \(name) nearby.", "Nope, \(name), backing off."])
        case .leaving(let reason):
            return pick(["Heading off for now — \(reason). See you!", "Logging off (\(reason)). Bye!"])
        case .startingActivity(let a):
            return pick(["Time to go \(a).", "I'm going \(a) for a bit.", "Okay, \(a) time."])
        case .reply(let to, let message, let memory):
            let lower = message.lowercased()
            if lower.contains("how are you") || lower.contains("hru") {
                return "\(pick(["Doing great", "Pretty good", "Not bad"])), \(to). \(goalPhrase)"
            }
            if lower.contains("where") && (lower.contains("base") || lower.contains("house")) {
                if let memory { return "My base? \(memory)." }
                return "I haven't built a base yet. Want to help me pick a spot?"
            }
            if lower.contains("thank") { return pick(["Anytime, \(to)!", "No problem!"]) }
            if let memory { return "\(to), that reminds me — \(memory)." }
            return pick(["Hmm, \(to), tell me more.", "Interesting, \(to).", "Ha, fair enough \(to)."])
        case .invite(let player, let activity):
            return "\(player), want to come \(activity) with me?"
        }
    }

    private var goalPhrase: String {
        if let g = profile.personalGoals.first, !g.isEmpty { return "Still working toward: \(g)." }
        switch profile.preset {
        case .miner: return "Need more blocks."
        case .explorer, .adventurer, .treasureHunter: return "Something's out there."
        case .builder, .architect: return "Gathering for the next build."
        default: return "Let's make today count."
        }
    }
}
