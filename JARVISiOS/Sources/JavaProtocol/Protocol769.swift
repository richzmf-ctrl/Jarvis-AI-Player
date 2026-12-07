import Foundation

/// Packet identifiers for Minecraft: Java Edition 1.21.4 (protocol 769).
/// Verified against the 1.21.4 protocol tables during development.
enum MCVersion {
    static let protocolNumber: Int32 = 769
    static let name = "1.21.4"
    static let supported: [(name: String, proto: Int32)] = [("1.21.4", 769)]
}

enum HandshakeOut { static let handshake: Int32 = 0x00 }

enum StatusOut {
    static let request: Int32 = 0x00
    static let ping: Int32 = 0x01
}

enum StatusIn {
    static let response: Int32 = 0x00
    static let pong: Int32 = 0x01
}

enum LoginIn {
    static let disconnect: Int32 = 0x00
    static let encryptionRequest: Int32 = 0x01
    static let success: Int32 = 0x02
    static let setCompression: Int32 = 0x03
    static let pluginRequest: Int32 = 0x04
    static let cookieRequest: Int32 = 0x05
}

enum LoginOut {
    static let start: Int32 = 0x00
    static let pluginResponse: Int32 = 0x02
    static let acknowledged: Int32 = 0x03
    static let cookieResponse: Int32 = 0x04
}

enum ConfigIn {
    static let cookieRequest: Int32 = 0x00
    static let pluginMessage: Int32 = 0x01
    static let disconnect: Int32 = 0x02
    static let finish: Int32 = 0x03
    static let keepAlive: Int32 = 0x04
    static let ping: Int32 = 0x05
    static let registryData: Int32 = 0x07
    static let addResourcePack: Int32 = 0x09
    static let selectKnownPacks: Int32 = 0x0E
}

enum ConfigOut {
    static let clientInformation: Int32 = 0x00
    static let cookieResponse: Int32 = 0x01
    static let pluginMessage: Int32 = 0x02
    static let finishAck: Int32 = 0x03
    static let keepAlive: Int32 = 0x04
    static let pong: Int32 = 0x05
    static let resourcePackResponse: Int32 = 0x06
    static let selectKnownPacks: Int32 = 0x07
}

enum PlayIn {
    static let spawnEntity: Int32 = 0x01
    static let blockUpdate: Int32 = 0x09
    static let chunkBatchFinished: Int32 = 0x0C
    static let chunkBatchStart: Int32 = 0x0D
    static let containerContent: Int32 = 0x13
    static let containerSlot: Int32 = 0x15
    static let disconnect: Int32 = 0x1D
    static let disguisedChat: Int32 = 0x1E
    static let entityStatus: Int32 = 0x1F
    static let entityPositionSync: Int32 = 0x20
    static let unloadChunk: Int32 = 0x22
    static let gameEvent: Int32 = 0x23
    static let keepAlive: Int32 = 0x27
    static let chunkData: Int32 = 0x28
    static let login: Int32 = 0x2C
    static let entityMove: Int32 = 0x2F
    static let entityMoveRotate: Int32 = 0x30
    static let ping: Int32 = 0x37
    static let playerChat: Int32 = 0x3B
    static let combatDeath: Int32 = 0x3E
    static let playerInfoRemove: Int32 = 0x3F
    static let playerInfoUpdate: Int32 = 0x40
    static let syncPosition: Int32 = 0x42
    static let removeEntities: Int32 = 0x47
    static let respawn: Int32 = 0x4C
    static let sectionBlocksUpdate: Int32 = 0x4E
    static let spawnPosition: Int32 = 0x5B
    static let setHealth: Int32 = 0x62
    static let setHeldItem: Int32 = 0x63
    static let startConfiguration: Int32 = 0x70
    static let systemChat: Int32 = 0x73
    static let takeItem: Int32 = 0x76
    static let teleportEntity: Int32 = 0x77
}

enum PlayOut {
    static let confirmTeleport: Int32 = 0x00
    static let chatCommand: Int32 = 0x05
    static let chatMessage: Int32 = 0x07
    static let chunkBatchReceived: Int32 = 0x09
    static let clientCommand: Int32 = 0x0A
    static let clientInformation: Int32 = 0x0C
    static let configurationAck: Int32 = 0x0E
    static let interact: Int32 = 0x18
    static let keepAlive: Int32 = 0x1A
    static let movePos: Int32 = 0x1C
    static let movePosRot: Int32 = 0x1D
    static let moveRot: Int32 = 0x1E
    static let moveStatus: Int32 = 0x1F
    static let playerAction: Int32 = 0x27
    static let playerCommand: Int32 = 0x28
    static let playerLoaded: Int32 = 0x2A
    static let pong: Int32 = 0x2B
    static let setHeldItem: Int32 = 0x33
    static let swingArm: Int32 = 0x3A
    static let useItemOn: Int32 = 0x3C
    static let useItem: Int32 = 0x3D
}

enum EntityTypeID {
    static let player: Int32 = 147
    static let item: Int32 = 68
    static let zombie: Int32 = 143
    static let cow: Int32 = 28
    static let villager: Int32 = 132
}
