import Foundation

struct TrackedEntity {
    let id: Int32
    let uuid: UUID
    let type: Int32
    var position: Vec3
    var lastSeen: Date

    var isPlayer: Bool { type == EntityTypeID.player }
    var isHostile: Bool { EntityTracker.hostileTypes.contains(type) }
}

/// Tracks entities and the tab-list (player names) from real server packets.
final class EntityTracker {
    private(set) var entities: [Int32: TrackedEntity] = [:]
    private(set) var playerNames: [UUID: String] = [:]

    // 1.21.4 entity type IDs for common hostile mobs.
    static let hostileTypes: Set<Int32> = [143 /* zombie */, 108 /* skeleton */, 30 /* creeper */, 117 /* spider */,
                                            36 /* drowned */, 64 /* husk */, 121 /* stray */, 21 /* cave_spider */,
                                            137 /* witch */, 110 /* slime */, 93 /* phantom */, 97 /* pillager */,
                                            145 /* zombie_villager */]
    static let passiveAnimals: Set<Int32> = [25 /* chicken */, 28 /* cow */, 94 /* pig */, 104 /* sheep */]

    func clear() { entities.removeAll() }

    func name(of entity: TrackedEntity) -> String? { playerNames[entity.uuid] }

    func player(named name: String) -> TrackedEntity? {
        guard let uuid = playerNames.first(where: { $0.value.caseInsensitiveCompare(name) == .orderedSame })?.key else { return nil }
        return entities.values.first { $0.uuid == uuid }
    }

    func entity(uuid: UUID) -> TrackedEntity? { entities.values.first { $0.uuid == uuid } }

    func nearestPlayer(to p: Vec3, excluding selfUUID: UUID) -> TrackedEntity? {
        entities.values.filter { $0.isPlayer && $0.uuid != selfUUID }
            .min { $0.position.distance(to: p) < $1.position.distance(to: p) }
    }

    func nearestHostile(to p: Vec3, within r: Double) -> TrackedEntity? {
        entities.values.filter { $0.isHostile && $0.position.distance(to: p) <= r }
            .min { $0.position.distance(to: p) < $1.position.distance(to: p) }
    }

    func nearestItem(to p: Vec3, within r: Double) -> TrackedEntity? {
        entities.values.filter { $0.type == EntityTypeID.item && $0.position.distance(to: p) <= r }
            .min { $0.position.distance(to: p) < $1.position.distance(to: p) }
    }

    @discardableResult
    func handle(_ id: Int32, _ reader: PacketReader) throws -> TrackedEntity? {
        var r = reader
        switch id {
        case PlayIn.spawnEntity:
            let eid = try r.readVarInt()
            let uuid = try r.readUUID()
            let type = try r.readVarInt()
            let pos = Vec3(x: try r.readF64(), y: try r.readF64(), z: try r.readF64())
            let e = TrackedEntity(id: eid, uuid: uuid, type: type, position: pos, lastSeen: Date())
            entities[eid] = e
            return e
        case PlayIn.entityMove, PlayIn.entityMoveRotate:
            let eid = try r.readVarInt()
            let dx = Double(try r.readI16()) / 4096, dy = Double(try r.readI16()) / 4096, dz = Double(try r.readI16()) / 4096
            if var e = entities[eid] {
                e.position.x += dx; e.position.y += dy; e.position.z += dz
                e.lastSeen = Date()
                entities[eid] = e
            }
        case PlayIn.entityPositionSync:
            let eid = try r.readVarInt()
            let pos = Vec3(x: try r.readF64(), y: try r.readF64(), z: try r.readF64())
            if var e = entities[eid] { e.position = pos; e.lastSeen = Date(); entities[eid] = e }
        case PlayIn.teleportEntity:
            let eid = try r.readVarInt()
            let pos = Vec3(x: try r.readF64(), y: try r.readF64(), z: try r.readF64())
            if var e = entities[eid] { e.position = pos; e.lastSeen = Date(); entities[eid] = e }
        case PlayIn.removeEntities:
            let n = Int(try r.readVarInt())
            for _ in 0..<max(0, n) { entities.removeValue(forKey: try r.readVarInt()) }
        case PlayIn.playerInfoUpdate:
            try handlePlayerInfo(&r)
        case PlayIn.playerInfoRemove:
            let n = Int(try r.readVarInt())
            for _ in 0..<max(0, n) { playerNames.removeValue(forKey: try r.readUUID()) }
        default:
            break
        }
        return nil
    }

    private func handlePlayerInfo(_ r: inout PacketReader) throws {
        let actions = try r.readByte()
        let n = Int(try r.readVarInt())
        for _ in 0..<max(0, n) {
            let uuid = try r.readUUID()
            if actions & 0x01 != 0 {
                let name = try r.readString()
                playerNames[uuid] = name
                let props = Int(try r.readVarInt())
                for _ in 0..<max(0, props) {
                    _ = try r.readString(); _ = try r.readString()
                    if try r.readBool() { _ = try r.readString() }
                }
            }
            if actions & 0x02 != 0 {
                if try r.readBool() {
                    _ = try r.readUUID(); _ = try r.readI64()
                    try r.skip(Int(try r.readVarInt()))
                    try r.skip(Int(try r.readVarInt()))
                }
            }
            if actions & 0x04 != 0 { _ = try r.readVarInt() }
            if actions & 0x08 != 0 { _ = try r.readBool() }
            if actions & 0x10 != 0 { _ = try r.readVarInt() }
            if actions & 0x20 != 0 { _ = try NBT.readOptionalAnonymous(&r) }
            if actions & 0x40 != 0 { _ = try r.readVarInt() }
            if actions & 0x80 != 0 { _ = try r.readBool() }
        }
    }
}
