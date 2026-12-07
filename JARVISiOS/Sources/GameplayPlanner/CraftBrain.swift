import Foundation

enum AgentActivity: Equatable {
    case idle(until: Date)
    case wandering
    case following(UUID, String)
    case visiting(String)
    case gathering(BlockPos, String)
    case digging(BlockPos, String, Date, Double)
    case fighting(Int32)
    case fleeing
    case returningHome(BlockPos)
    case paused

    var label: String {
        switch self {
        case .idle: return "taking a break"
        case .wandering: return "exploring"
        case .following(_, let n): return "following \(n)"
        case .visiting(let n): return "visiting \(n)"
        case .gathering(_, let b): return "heading to \(b.replacingOccurrences(of: "_", with: " "))"
        case .digging(_, let b, _, _): return "mining \(b.replacingOccurrences(of: "_", with: " "))"
        case .fighting: return "fighting"
        case .fleeing: return "running away"
        case .returningHome: return "returning to base"
        case .paused: return "paused"
        }
    }

    var isBusyWork: Bool {
        switch self {
        case .gathering, .digging, .fighting, .fleeing: return true
        default: return false
        }
    }
}

/// JARVIS CRAFT BRAIN V1 — layered decision system:
///  1. Reflex FSM (every tick): combat, fleeing, death handling.
///  2. Activity executor (every tick): pathing, digging, following.
///  3. Utility planner (every 1–4 s, scaled by performance profile): chooses the next goal from
///     personality weights, traits, nearby world state and memories.
final class CraftBrain {
    unowned let agent: JarvisAgent
    private(set) var activity: AgentActivity = .idle(until: Date())
    private var followTarget: (uuid: UUID, name: String)?
    private var nextDecision = Date()
    private var lastSpokeAt = Date.distantPast
    private var lastAttack = Date.distantPast
    private var lastSwing = Date.distantPast
    private var lastRepath = Date.distantPast
    private var unreachable = Set<BlockPos>()
    private var greetedAt: [String: Date] = [:]
    private var lastReplyTo: [String: Date] = [:]
    private var lastHostileWarning = Date.distantPast
    private(set) var minedThisSession: [String: Int] = [:]
    private(set) var decisions = 0
    private var pausedUntil = Date.distantPast
    var decisionIntervalMultiplier: Double = 1.0
    var allowChatter = true

    init(agent: JarvisAgent) { self.agent = agent }

    var totalMined: Int { minedThisSession.values.reduce(0, +) }
    private var profile: AIPlayerProfile { agent.profile }
    private var weights: BehaviorWeights { profile.preset.weights }

    private var dialogue: PersonaDialogue { PersonaDialogue(profile: profile) }

    func say(_ s: DialogueSituation, force: Bool = false) {
        let minGap = 6.0 + (1 - profile.traits.socialConfidence) * 10
        guard force || (allowChatter && Date().timeIntervalSince(lastSpokeAt) > minGap) else { return }
        lastSpokeAt = Date()
        agent.say(dialogue.line(for: s))
    }

    func setActivity(_ a: AgentActivity, announce: Bool = false) {
        if case .digging = activity, case .digging = a {} else if case .digging(let pos, _, _, _) = activity {
            agent.client?.dig(status: 1, at: pos)  // cancel unfinished dig
        }
        activity = a
        agent.recorder?.record(type: ReplayEventType.activity, text: a.label, at: agent.position)
        if announce, Double.random(in: 0...1) < profile.traits.socialConfidence * 0.6 {
            say(.startingActivity(a.label))
        }
    }

    // MARK: - Tick

    func tick(now: Date) {
        if profile.aiPaused {
            if activity != .paused { agent.mover.stop(); activity = .paused }
            return
        }
        if activity == .paused { activity = .idle(until: now) }

        if reflexes(now: now) { return }
        execute(now: now)

        if now >= nextDecision {
            let base = 1.5 + Double.random(in: 0...1.5)
            nextDecision = now.addingTimeInterval(base * decisionIntervalMultiplier)
            decide(now: now)
        }
    }

    private func reflexes(now: Date) -> Bool {
        guard let hostile = agent.entities.nearestHostile(to: agent.position, within: 6) else {
            if case .fighting = activity { setActivity(.idle(until: now)) }
            if case .fleeing = activity, !agent.mover.isMoving { setActivity(.idle(until: now)) }
            return false
        }
        let dist = hostile.position.distance(to: agent.position)
        let brave = weights.combat * (0.5 + profile.traits.combatAbility) + profile.traits.riskTolerance * 0.3
        if brave > 0.45 && agent.health > 8 {
            if case .fighting = activity {} else {
                setActivity(.fighting(hostile.id))
                if now.timeIntervalSince(lastHostileWarning) > 20 {
                    lastHostileWarning = now
                    say(.spottedHostile(name: EntityNames.name(for: hostile.type)))
                }
            }
            agent.lookAt(hostile.position.offsetY(1.0))
            if dist > 2.8 {
                if now.timeIntervalSince(lastRepath) > 0.8 {
                    lastRepath = now
                    agent.pathTo(hostile.position.blockPos, tolerance: 1.8)
                }
            } else {
                agent.mover.stop()
                let cooldown = 0.65 - profile.traits.combatAbility * 0.1
                if now.timeIntervalSince(lastAttack) > cooldown {
                    lastAttack = now
                    agent.client?.attack(entityID: hostile.id)
                    agent.recorder?.record(type: ReplayEventType.attack, text: EntityNames.name(for: hostile.type), at: agent.position)
                }
            }
            return true
        } else if dist < 5 {
            if case .fleeing = activity, agent.mover.isMoving { return true }
            let away = Vec3(x: agent.position.x * 2 - hostile.position.x, y: agent.position.y, z: agent.position.z * 2 - hostile.position.z)
            let pf = Pathfinder(world: agent.world, maxNodes: 1500)
            if let dest = pf.randomDestination(around: away.blockPos, radius: 6) {
                setActivity(.fleeing)
                agent.pathTo(dest)
                if now.timeIntervalSince(lastHostileWarning) > 20 {
                    lastHostileWarning = now
                    say(.spottedHostile(name: EntityNames.name(for: hostile.type)))
                }
            }
            return true
        }
        return false
    }

    private func execute(now: Date) {
        switch activity {
        case .following(let uuid, let name):
            guard let target = agent.entities.entity(uuid: uuid) else { return }
            let d = target.position.distance(to: agent.position)
            agent.mover.sprinting = d > 8
            if d > 3.2 {
                let stale = (agent.mover.destination.map { $0.distanceSquared(to: target.position.blockPos) > 9 } ?? true)
                if (stale || !agent.mover.isMoving) && now.timeIntervalSince(lastRepath) > 0.75 {
                    lastRepath = now
                    agent.pathTo(target.position.blockPos, tolerance: 2.0)
                }
            } else {
                agent.mover.stop()
                agent.lookAt(target.position.offsetY(1.6))
            }
            _ = name
        case .visiting(let name):
            guard let target = agent.entities.player(named: name) else { setActivity(.idle(until: now)); return }
            let d = target.position.distance(to: agent.position)
            if d <= 3.5 {
                agent.mover.stop()
                agent.lookAt(target.position.offsetY(1.6))
                greet(name)
                setActivity(.idle(until: now.addingTimeInterval(8)))
            } else if !agent.mover.isMoving && now.timeIntervalSince(lastRepath) > 1 {
                lastRepath = now
                agent.pathTo(target.position.blockPos, tolerance: 2.5)
            }
        case .wandering, .returningHome, .fleeing:
            if !agent.mover.isMoving { setActivity(.idle(until: now.addingTimeInterval(Double.random(in: 1...4)))) }
        case .gathering(let pos, let name):
            guard let state = agent.world.blockState(pos), BlockRegistry.shared.name(state: state) == name else {
                setActivity(.idle(until: now)); return
            }
            let eye = agent.position.offsetY(1.62)
            let center = Vec3(x: Double(pos.x) + 0.5, y: Double(pos.y) + 0.5, z: Double(pos.z) + 0.5)
            if eye.distance(to: center) <= 4.3 {
                agent.mover.stop()
                agent.lookAt(center)
                let secs = (BlockRegistry.shared.handDigSeconds(state: state) ?? 1) / profile.skillLevel.speedMultiplier
                agent.client?.dig(status: 0, at: pos)
                agent.client?.swingArm()
                setActivity(.digging(pos, name, now, max(0.1, secs) + 0.1))
            } else if !agent.mover.isMoving {
                if now.timeIntervalSince(lastRepath) < 1 { return }
                lastRepath = now
                let pf = Pathfinder(world: agent.world, maxNodes: 3000)
                guard let spot = pf.standingSpot(near: pos, from: agent.position.blockPos) else {
                    unreachable.insert(pos); setActivity(.idle(until: now)); return
                }
                let result = agent.pathTo(spot, tolerance: 0.5)
                if !result { unreachable.insert(pos); setActivity(.idle(until: now)) }
            }
        case .digging(let pos, let name, let started, let duration):
            if now.timeIntervalSince(lastSwing) > 0.3 { lastSwing = now; agent.client?.swingArm() }
            if now.timeIntervalSince(started) >= duration {
                agent.client?.dig(status: 2, at: pos)
                activity = .idle(until: now.addingTimeInterval(0.3))
                let n = (minedThisSession[name] ?? 0) + 1
                minedThisSession[name] = n
                agent.recorder?.record(type: ReplayEventType.mined, text: name, value: Double(n),
                                       at: Vec3(x: Double(pos.x), y: Double(pos.y), z: Double(pos.z)))
                if n == 1 || n % 16 == 0 {
                    say(.minedMilestone(block: name, count: n))
                    MemoryStore.shared.remember(profile.id, .inventory, "Collected \(n) \(name.replacingOccurrences(of: "_", with: " ")) on \(agent.server.name)",
                                                subject: name, importance: 0.3, server: agent.server.name, at: pos)
                }
            }
        case .idle, .fighting, .paused:
            break
        }
    }

    // MARK: - Utility planner

    private func decide(now: Date) {
        decisions += 1
        if let f = followTarget {
            if case .following = activity {} else { setActivity(.following(f.uuid, f.name)) }
            return
        }
        switch activity {
        case .idle(let until) where until <= now: break
        case .idle: return
        case .wandering, .returningHome, .visiting, .gathering, .digging: return
        default: return
        }
        if now < pausedUntil { return }

        let w = weights
        let jitter = { Double.random(in: 0.6...1.4) }
        var options: [(Double, () -> Bool)] = []

        options.append((w.gather * jitter() + (profile.preset == .miner ? 0.3 : 0), { [self] in startGathering(now: now) }))
        options.append((w.explore * jitter(), { [self] in startWandering(radius: 10 + Int(w.explore * 22)) }))
        options.append((w.build * 0.6 * jitter(), { [self] in startGathering(now: now) })) // V0.1.0: builders gather materials
        options.append((w.rest * 0.8 * jitter(), { [self] in
            setActivity(.idle(until: now.addingTimeInterval(Double.random(in: 4...10))))
            if let p = agent.entities.nearestPlayer(to: agent.position, excluding: agent.uuid) { agent.lookAt(p.position.offsetY(1.6)) }
            return true
        }))
        if let p = agent.entities.nearestPlayer(to: agent.position, excluding: agent.uuid),
           let name = agent.entities.name(of: p), (greetedAt[name].map { now.timeIntervalSince($0) > 300 } ?? true) {
            options.append((w.social * (0.5 + profile.traits.socialConfidence) * jitter(), { [self] in
                setActivity(.visiting(name), announce: false)
                return true
            }))
        }
        if let home = agent.homeBase, home.distanceSquared(to: agent.position.blockPos) > 64 * 64 {
            options.append((0.35 * jitter(), { [self] in
                setActivity(.returningHome(home), announce: true)
                return agent.pathTo(home, tolerance: 2)
            }))
        }
        for (_, action) in options.sorted(by: { $0.0 > $1.0 }) {
            if action() { return }
        }
        setActivity(.idle(until: now.addingTimeInterval(3)))
    }

    @discardableResult
    private func startWandering(radius: Int) -> Bool {
        let pf = Pathfinder(world: agent.world, maxNodes: 3500)
        guard let dest = pf.randomDestination(around: agent.position.blockPos, radius: radius) else { return false }
        setActivity(.wandering, announce: true)
        return agent.pathTo(dest)
    }

    private func preferredResource(_ state: UInt16) -> Bool {
        let reg = BlockRegistry.shared
        guard reg.isUsefulHandResource(state) else { return false }
        let n = reg.name(state: state)
        if !profile.favoriteBlocks.isEmpty, profile.favoriteBlocks.contains(where: { n.contains($0.lowercased().replacingOccurrences(of: " ", with: "_")) }) { return true }
        switch profile.preset {
        case .farmer, .animalCollector: return n == "pumpkin" || n == "melon" || n.hasSuffix("_log") || n == "dirt"
        case .builder, .architect, .merchant: return n.hasSuffix("_log") || n == "sand" || n == "clay"
        default: return true
        }
    }

    private func startGathering(now: Date) -> Bool {
        let origin = agent.position.blockPos
        let found = agent.world.findNearest(from: origin, radius: 16, verticalRadius: 6) { [self] s in
            preferredResource(s)
        }
        guard let pos = found, !unreachable.contains(pos), let state = agent.world.blockState(pos) else { return false }
        setActivity(.gathering(pos, BlockRegistry.shared.name(state: state)), announce: true)
        return true
    }

    private func greet(_ name: String) {
        greetedAt[name] = Date()
        let rel = MemoryStore.shared.relationship(profile.id, with: name)
        let shared = MemoryStore.shared.search(profile.id, about: name, limit: 3).first(where: { $0.kind != .conversation })?.text
        say(.greet(player: name, affinity: rel?.affinity ?? 0, sharedMemory: shared.map { $0.lowercasedFirst }), force: true)
        MemoryStore.shared.adjustRelationship(profile.id, with: name, by: 0.03)
        if rel == nil {
            MemoryStore.shared.remember(profile.id, .friendship, "Met \(name) on \(agent.server.name)", subject: name,
                                        importance: 0.6, server: agent.server.name, at: agent.position.blockPos)
        }
    }

    // MARK: - Chat understanding (commands + conversation)

    func handleChat(from sender: String, message: String) {
        guard sender.caseInsensitiveCompare(agent.username) != .orderedSame else { return }
        let lower = message.lowercased()
        let names = [agent.username.lowercased(), profile.firstName.lowercased(), profile.nickname.lowercased()].filter { !$0.isEmpty }
        let addressedDirectly = names.contains { lower.contains($0) }
        let addressedAll = lower.contains("jarvis") || lower.hasPrefix("everyone") || lower.hasPrefix("all ")
        let fromAgent = agent.isFellowAgent(sender)
        let isOwner = !agent.ownerName.isEmpty && sender.caseInsensitiveCompare(agent.ownerName) == .orderedSame

        MemoryStore.shared.remember(profile.id, .conversation, "\(sender) said: \(message)", subject: sender,
                                    importance: addressedDirectly ? 0.5 : 0.2, server: agent.server.name)
        guard addressedDirectly || addressedAll else { return }
        if fromAgent {
            if let last = lastReplyTo[sender], Date().timeIntervalSince(last) < 25 { return }
            guard Double.random(in: 0...1) < 0.35 else { return }
        }
        lastReplyTo[sender] = Date()
        MemoryStore.shared.adjustRelationship(profile.id, with: sender, by: 0.02)

        if lower.contains("follow") {
            let rel = MemoryStore.shared.relationship(profile.id, with: sender)?.affinity ?? 0
            let willing = isOwner || Double.random(in: 0...1) < profile.traits.loyalty + 0.3 + rel
            if willing, let target = agent.entities.player(named: sender) {
                followTarget = (target.uuid, sender)
                setActivity(.following(target.uuid, sender))
                say(.acceptFollow(player: sender), force: true)
                MemoryStore.shared.remember(profile.id, .promise, "Promised to follow \(sender)", subject: sender, importance: 0.5, server: agent.server.name)
            } else if willing {
                agent.say("I can't see you, \(sender) — come closer?")
            } else {
                say(.declineFollow(player: sender), force: true)
            }
        } else if lower.contains("stop") || lower.contains("stay") || lower.contains("wait") {
            followTarget = nil
            agent.mover.stop()
            pausedUntil = Date().addingTimeInterval(45)
            setActivity(.idle(until: Date().addingTimeInterval(45)))
            say(.stopRequested(player: sender), force: true)
        } else if lower.contains("come here") || lower.contains("come to me") {
            followTarget = nil
            setActivity(.visiting(sender))
            say(.acceptFollow(player: sender), force: true)
        } else if lower.contains("mine") || lower.contains("gather") || lower.contains("wood") || lower.contains("dig") {
            followTarget = nil
            if !startGathering(now: Date()) { agent.say("I don't see anything I can mine by hand nearby.") }
        } else if lower.contains("explore") || lower.contains("adventure") {
            followTarget = nil
            if !startWandering(radius: 30) { agent.say("No loaded terrain to explore right now.") }
        } else if lower.contains("status") || lower.contains("how many") {
            say(.status(activity: activity.label, health: Int(agent.health), food: agent.food, mined: totalMined,
                        memories: MemoryStore.shared.count(profile.id)), force: true)
        } else if (lower.contains("leave") || lower.contains("log off") || lower.contains("go home")) && (isOwner || addressedDirectly) {
            agent.requestLeave(reason: "\(sender) asked me to")
        } else if lower.contains("home") || lower.contains("base") {
            if lower.contains("set") || lower.contains("here") {
                agent.setHomeBase(agent.position.blockPos)
                agent.say("Base marked at \(agent.position.blockPos).")
            } else {
                let mem = MemoryStore.shared.lastBase(profile.id)?.text
                say(.reply(to: sender, message: message, memory: mem), force: true)
            }
        } else {
            let mem = MemoryStore.shared.search(profile.id, about: sender, limit: 5).first(where: { $0.kind != .conversation })?.text
            say(.reply(to: sender, message: message, memory: mem.map { $0.lowercasedFirst }), force: !fromAgent)
        }
    }

    func onDeath(message: String) {
        agent.mover.stop()
        followTarget = nil
        setActivity(.idle(until: Date().addingTimeInterval(2)))
        say(.died(cause: message), force: true)
        MemoryStore.shared.remember(profile.id, .death, message, importance: 0.7, server: agent.server.name, at: agent.position.blockPos)
    }

    func clearFollow() { followTarget = nil }

    func startWanderingPublic(radius: Int) -> Bool { startWandering(radius: radius) }
}

enum EntityNames {
    static func name(for type: Int32) -> String {
        switch type {
        case 143: return "zombie"
        case 108: return "skeleton"
        case 30: return "creeper"
        case 117: return "spider"
        case 36: return "drowned"
        case 64: return "husk"
        case 121: return "stray"
        case 21: return "cave spider"
        case 137: return "witch"
        case 110: return "slime"
        case 93: return "phantom"
        case 97: return "pillager"
        case 145: return "zombie villager"
        case 147: return "player"
        case 25: return "chicken"
        case 28: return "cow"
        case 94: return "pig"
        case 104: return "sheep"
        default: return "mob"
        }
    }
}

extension Vec3 {
    func offsetY(_ dy: Double) -> Vec3 { Vec3(x: x, y: y + dy, z: z) }
}

extension String {
    var lowercasedFirst: String {
        guard let f = first else { return self }
        return String(f).lowercased() + String(dropFirst())
    }
}

extension CraftBrain {
    /// Direct commands from the JARVIS app (Group adventure, Follow me, etc.).
    @discardableResult
    func follow(playerNamed name: String) -> Bool {
        guard let target = agent.entities.player(named: name) else { return false }
        followTarget = (target.uuid, name)
        setActivity(.following(target.uuid, name))
        return true
    }

    func explore() { clearFollow(); _ = startWanderingPublic(radius: 32) }
}
