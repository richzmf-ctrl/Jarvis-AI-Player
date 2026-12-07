import XCTest
@testable import JARVIS

final class ProtocolTests: XCTestCase {
    func testVarIntVectors() throws {
        let vectors: [(Int32, [UInt8])] = [
            (0, [0x00]), (1, [0x01]), (127, [0x7F]), (128, [0x80, 0x01]), (255, [0xFF, 0x01]),
            (25565, [0xDD, 0xC7, 0x01]), (2097151, [0xFF, 0xFF, 0x7F]), (2147483647, [0xFF, 0xFF, 0xFF, 0xFF, 0x07]),
            (-1, [0xFF, 0xFF, 0xFF, 0xFF, 0x0F]), (-2147483648, [0x80, 0x80, 0x80, 0x80, 0x08])
        ]
        for (value, bytes) in vectors {
            var w = PacketWriter()
            w.writeVarInt(value)
            XCTAssertEqual(w.bytes, bytes, "encode \(value)")
            var r = PacketReader(bytes)
            XCTAssertEqual(try r.readVarInt(), value, "decode \(value)")
        }
    }

    func testPrimitivesRoundTrip() throws {
        var w = PacketWriter()
        w.writeString("Hello JARVIS ✓")
        w.writeI64(-1234567890123)
        w.writeF64(64.5)
        w.writeF32(-12.25)
        w.writeU16(25565)
        w.writeBool(true)
        let id = UUID()
        w.writeUUID(id)
        w.writePosition(x: -1234, y: -60, z: 98765)
        var r = PacketReader(w.bytes)
        XCTAssertEqual(try r.readString(), "Hello JARVIS ✓")
        XCTAssertEqual(try r.readI64(), -1234567890123)
        XCTAssertEqual(try r.readF64(), 64.5)
        XCTAssertEqual(try r.readF32(), -12.25)
        XCTAssertEqual(try r.readU16(), 25565)
        XCTAssertTrue(try r.readBool())
        XCTAssertEqual(try r.readUUID(), id)
        XCTAssertEqual(try r.readPosition(), BlockPos(x: -1234, y: -60, z: 98765))
        XCTAssertEqual(r.remaining, 0)
    }

    func testOfflineUUIDMatchesVanilla() {
        XCTAssertEqual(JavaClient.offlineUUID(for: "Notch").uuidString.lowercased(), "b50ad385-829d-3141-a216-7e7d7539ba7f")
        XCTAssertEqual(JavaClient.offlineUUID(for: "JarvisTest").uuidString.lowercased(), "b212f8b6-c6ec-3e95-9649-5d610812e34a")
    }

    func testUsernameValidation() {
        XCTAssertTrue(JavaClient.isValidUsername("Ava_Pixel"))
        XCTAssertFalse(JavaClient.isValidUsername("ab"))
        XCTAssertFalse(JavaClient.isValidUsername("this_name_is_too_long"))
        XCTAssertFalse(JavaClient.isValidUsername("bad name"))
    }

    func testZlibDecompressesRealZlibStream() throws {
        // Produced by CPython zlib.compress(b"JARVIS " * 40)
        let compressed: [UInt8] = [0x78, 0x9c, 0xf3, 0x72, 0x0c, 0x0a, 0xf3, 0x0c, 0x56, 0xf0, 0x1a, 0xa5, 0x50, 0x29, 0x00, 0x85, 0xd2, 0x4d, 0x59]
        let out = try Zlib.decompress(compressed, expectedSize: 280)
        XCTAssertEqual(out, Array(String(repeating: "JARVIS ", count: 40).utf8))
    }

    func testZlibRoundTripAndAdler() throws {
        XCTAssertEqual(Zlib.adler32(Array("Wikipedia".utf8)), 0x11E60398)
        let input = (0..<5000).map { UInt8(truncatingIfNeeded: $0 * 7 % 251) }
        let c = try Zlib.compress(input)
        XCTAssertEqual(c[0], 0x78)
        XCTAssertEqual(try Zlib.decompress(c, expectedSize: input.count), input)
    }

    func testNBTTextComponent() throws {
        // Compound { text: "Hi ", extra: [ { text: "there" } ] } in network (anonymous) NBT
        var w = PacketWriter()
        w.writeByte(10)
        w.writeByte(8); w.writeU16(4); w.writeBytes(Array("text".utf8)); w.writeU16(3); w.writeBytes(Array("Hi ".utf8))
        w.writeByte(9); w.writeU16(5); w.writeBytes(Array("extra".utf8)); w.writeByte(10); w.writeI32(1)
        w.writeByte(8); w.writeU16(4); w.writeBytes(Array("text".utf8)); w.writeU16(5); w.writeBytes(Array("there".utf8)); w.writeByte(0)
        w.writeByte(0)
        var r = PacketReader(w.bytes)
        XCTAssertEqual(try NBT.readAnonymous(&r).plainText, "Hi there")
        XCTAssertEqual(r.remaining, 0)
    }

    func testTranslateChat() {
        XCTAssertEqual(NBTTag.translate("chat.type.text", args: ["Steve", "follow me"]), "<Steve> follow me")
        XCTAssertEqual(JarvisAgent.parseVanillaChat("<Zachary> ava follow me")?.sender, "Zachary")
        XCTAssertNil(JarvisAgent.parseVanillaChat("Zachary joined the game"))
    }

    func testServerStatusParse() {
        let json = #"{"version":{"name":"Paper 1.21.4","protocol":769},"players":{"max":20,"online":2,"sample":[{"name":"Zachary","id":"x"}]},"description":{"text":"JARVIS ","extra":[{"text":"SMP"}]}}"#
        let s = ServerListPing.parse(json)
        XCTAssertEqual(s.protocolVersion, 769)
        XCTAssertTrue(s.protocolMatchesJPE)
        XCTAssertEqual(s.onlinePlayers, 2)
        XCTAssertEqual(s.motd, "JARVIS SMP")
        XCTAssertEqual(s.samplePlayers, ["Zachary"])
    }
}

final class WorldTests: XCTestCase {
    /// Builds a chunk-data payload with one stone floor section at y = -64..-49 (overworld).
    static func chunkPacket(cx: Int32, cz: Int32, floorY: Int = 2) -> [UInt8] {
        let stone = UInt16(BlockRegistry.shared.block(named: "stone")!.minState)
        var data = PacketWriter()
        for section in 0..<24 {
            if section == 0 {
                data.writeI16(256)
                // indirect palette, 4 bits: [air, stone]
                data.writeByte(4)
                data.writeVarInt(2); data.writeVarInt(0); data.writeVarInt(Int32(stone))
                var values = [UInt64](repeating: 0, count: 4096)
                for z in 0..<16 { for x in 0..<16 { values[(floorY * 16 + z) * 16 + x] = 1 } }
                data.writeVarInt(256)
                for l in 0..<256 {
                    var long: UInt64 = 0
                    for j in 0..<16 { long |= values[l * 16 + j] << UInt64(j * 4) }
                    data.writeI64(Int64(bitPattern: long))
                }
            } else {
                data.writeI16(0)
                data.writeByte(0); data.writeVarInt(0); data.writeVarInt(0)
            }
            data.writeByte(0); data.writeVarInt(0); data.writeVarInt(0) // biomes: single value
        }
        var w = PacketWriter()
        w.writeI32(cx); w.writeI32(cz)
        w.writeByte(10); w.writeByte(0) // empty heightmaps compound
        w.writeVarInt(data.bytes.count); w.writeBytes(data.bytes)
        w.writeVarInt(0) // block entities (unused by parser)
        return w.bytes
    }

    func testBlockRegistryLoaded() {
        let reg = BlockRegistry.shared
        XCTAssertTrue(reg.loaded)
        XCTAssertEqual(reg.name(state: 0), "air")
        XCTAssertEqual(reg.name(state: 1), "stone")
        XCTAssertTrue(reg.isSolid(1))
        XCTAssertFalse(reg.isSolid(0))
        XCTAssertEqual(reg.name(state: 86), "water")
    }

    func testChunkDecodeAndPathfinding() throws {
        let world = WorldState()
        world.setDimension("minecraft:overworld")
        for cx in -1...1 { for cz in -1...1 {
            try world.loadChunkPacket(PacketReader(WorldTests.chunkPacket(cx: Int32(cx), cz: Int32(cz))))
        } }
        XCTAssertEqual(world.loadedChunkCount, 9)
        XCTAssertEqual(BlockRegistry.shared.name(state: world.blockState(BlockPos(x: 5, y: -62, z: 5))!), "stone")
        XCTAssertTrue(world.isStandable(BlockPos(x: 5, y: -61, z: 5)))
        // Wall with a one-block step.
        let stone = UInt16(BlockRegistry.shared.block(named: "stone")!.minState)
        for z in -16..<32 { world.setBlock(BlockPos(x: 8, y: -61, z: z), state: stone) }
        let pf = Pathfinder(world: world)
        let r = pf.findPath(from: BlockPos(x: 2, y: -61, z: 2), to: BlockPos(x: 14, y: -61, z: 2))
        XCTAssertTrue(r.reachedGoal)
        XCTAssertTrue(r.path.contains { $0.y == -60 }, "path should step up over the wall")
        // Movement controller follows the path to the end.
        let mover = MovementController()
        mover.setPath(r.path)
        var pos = Vec3(x: 2.5, y: -61, z: 2.5)
        for _ in 0..<600 where mover.isMoving { pos = mover.tick(position: pos, world: world).0 }
        XCTAssertFalse(mover.isMoving)
        XCTAssertLessThan(pos.horizontalDistance(to: Vec3(x: 14.5, y: -61, z: 2.5)), 2.0)
    }

    func testSectionUpdate() throws {
        let world = WorldState()
        try world.loadChunkPacket(PacketReader(WorldTests.chunkPacket(cx: 0, cz: 0)))
        var w = PacketWriter()
        let sx: Int64 = 0, sz: Int64 = 0, sy: Int64 = -4
        w.writeI64(((sx & 0x3FFFFF) << 42) | ((sz & 0x3FFFFF) << 20) | (sy & 0xFFFFF))
        w.writeVarInt(1)
        let state: Int64 = 1
        let rec = (state << 12) | (3 << 8) | (4 << 4) | 5
        w.writeVarInt(Int32(rec))
        let changed = try world.applySectionUpdate(PacketReader(w.bytes))
        XCTAssertEqual(changed, [BlockPos(x: 3, y: -59, z: 4)])
        XCTAssertEqual(world.blockState(BlockPos(x: 3, y: -59, z: 4)), 1)
    }
}

final class CoreTests: XCTestCase {
    func testRandomizerProducesValidUniqueProfiles() {
        var list: [AIPlayerProfile] = []
        for _ in 0..<20 {
            let p = PlayerRandomizer.make(existing: list)
            XCTAssertTrue(JavaClient.isValidUsername(p.username), p.username)
            XCTAssertFalse(list.contains { $0.username.lowercased() == p.username.lowercased() })
            list.append(p)
        }
        XCTAssertEqual(PersonalityPreset.allCases.count, 20)
    }

    func testMemoryStorePersistsPerPlayer() {
        let a = UUID(), b = UUID()
        MemoryStore.shared.remember(a, .base, "Base at spawn", importance: 0.9, server: "Test", at: BlockPos(x: 1, y: 2, z: 3))
        MemoryStore.shared.remember(b, .promise, "Promised to help", subject: "Zachary")
        XCTAssertEqual(MemoryStore.shared.lastBase(a)?.position, BlockPos(x: 1, y: 2, z: 3))
        XCTAssertEqual(MemoryStore.shared.recent(b).count, 1)
        MemoryStore.shared.adjustRelationship(a, with: "Zachary", by: 0.4)
        MemoryStore.shared.adjustRelationship(a, with: "Zachary", by: 0.4)
        XCTAssertEqual(MemoryStore.shared.relationship(a, with: "Zachary")?.affinity ?? 0, 0.8, accuracy: 0.001)
        MemoryStore.shared.forget(a); MemoryStore.shared.forget(b)
        XCTAssertEqual(MemoryStore.shared.count(a), 0)
    }

    func testSkinGeneratorProducesValid64x64PNG() {
        for model in SkinModel.allCases {
            let img = SkinGenerator.generate(SkinRecipe.random(seed: 42, outfit: .christmas), model: model, seed: 42)
            let png = img.pngData
            XCTAssertNotNil(png)
            let back = SkinImage(png: png!, model: model)
            XCTAssertNotNil(back)
            XCTAssertEqual(back?[8 + 2, 8 + 4].3, 255) // face pixel opaque
        }
    }

    func testModForgeGeneratesValidPacks() throws {
        let p = try ModForge.generate(prompt: "Create a Christmas update that adds candy cane tools, presents, decorative trees, snowball competitions and new village traditions.")
        XCTAssertGreaterThan(p.testsTotal, 5)
        let report = (try? String(contentsOf: p.folder.appendingPathComponent("TEST-RESULTS.txt"), encoding: .utf8)) ?? ""
        XCTAssertEqual(p.testsPassed, p.testsTotal, report)
        XCTAssertTrue(FileManager.default.fileExists(atPath: p.folder.appendingPathComponent("\(p.namespace)-datapack.zip").path))
        XCTAssertTrue(p.features.contains { $0.name.contains("Candy Cane") })
    }

    func testServerPackage() throws {
        let s = ServerProfile(name: "UnitTest SMP", host: "127.0.0.1", edition: .crossplay)
        let dir = try ServerPackageBuilder.build(s, agents: [], owner: "Zachary")
        let props = try String(contentsOf: dir.appendingPathComponent("server.properties"), encoding: .utf8)
        XCTAssertTrue(props.contains("online-mode=false"))
        XCTAssertTrue(FileManager.default.fileExists(atPath: dir.appendingPathComponent("plugins/Geyser-Spigot/config.yml").path))
    }
}
