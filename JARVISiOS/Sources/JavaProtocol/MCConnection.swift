import Foundation
import Network

/// Length-prefixed, optionally zlib-compressed Minecraft Java TCP transport built on Network.framework.
/// All callbacks are delivered on `queue`, in order.
final class MCConnection {
    private let connection: NWConnection
    let queue: DispatchQueue
    private var inbound: [UInt8] = []
    private(set) var compressionThreshold: Int = -1
    private(set) var isClosed = false
    private(set) var bytesReceived: Int = 0
    private(set) var bytesSent: Int = 0

    var onReady: (() -> Void)?
    var onPacket: ((Int32, PacketReader) -> Void)?
    var onClose: ((String) -> Void)?

    init(host: String, port: UInt16, queue: DispatchQueue) {
        self.queue = queue
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        tcp.connectionTimeout = 10
        let params = NWParameters(tls: nil, tcp: tcp)
        connection = NWConnection(host: NWEndpoint.Host(host),
                                  port: NWEndpoint.Port(rawValue: port) ?? 25565,
                                  using: params)
    }

    func start() {
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                self.onReady?()
                self.receiveLoop()
            case .failed(let error):
                self.closeWith("Connection failed: \(error.localizedDescription)")
            case .waiting(let error):
                self.closeWith("Server unreachable: \(error.localizedDescription)")
            case .cancelled:
                self.closeWith("Connection closed")
            default:
                break
            }
        }
        connection.start(queue: queue)
    }

    func enableCompression(threshold: Int) { compressionThreshold = threshold }

    func close() {
        closeWith("Disconnected by JARVIS")
    }

    private func closeWith(_ reason: String) {
        guard !isClosed else { return }
        isClosed = true
        connection.cancel()
        let handler = onClose
        onClose = nil
        onPacket = nil
        onReady = nil
        handler?(reason)
    }

    private func receiveLoop() {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 256 * 1024) { [weak self] data, _, isComplete, error in
            guard let self, !self.isClosed else { return }
            if let data, !data.isEmpty {
                self.bytesReceived += data.count
                self.inbound.append(contentsOf: data)
                self.drain()
            }
            if let error {
                self.closeWith("Network error: \(error.localizedDescription)")
                return
            }
            if isComplete {
                self.closeWith("Server closed the connection")
                return
            }
            if !self.isClosed { self.receiveLoop() }
        }
    }

    private func drain() {
        var offset = 0
        while !isClosed {
            var r = PacketReader(inbound, index: offset)
            let length: Int
            do {
                length = Int(try r.readVarInt())
            } catch ProtocolError.endOfBuffer {
                break
            } catch {
                closeWith("Malformed frame length")
                return
            }
            guard length >= 0, length <= 8 * 1024 * 1024 else {
                closeWith("Frame too large (\(length) bytes)")
                return
            }
            guard r.remaining >= length else { break }
            let start = r.index
            let frame = Array(inbound[start..<(start + length)])
            offset = start + length
            do {
                try handleFrame(frame)
            } catch {
                closeWith("Protocol error: \(error.localizedDescription)")
                return
            }
        }
        if offset > 0 && !isClosed {
            inbound.removeFirst(min(offset, inbound.count))
        }
    }

    private func handleFrame(_ frame: [UInt8]) throws {
        var payload: [UInt8]
        if compressionThreshold >= 0 {
            var r = PacketReader(frame)
            let dataLength = Int(try r.readVarInt())
            let rest = r.readRest()
            payload = dataLength == 0 ? rest : try Zlib.decompress(rest, expectedSize: dataLength)
        } else {
            payload = frame
        }
        var pr = PacketReader(payload)
        let id = try pr.readVarInt()
        onPacket?(id, pr)
    }

    func send(_ id: Int32, _ build: (inout PacketWriter) -> Void = { _ in }) {
        guard !isClosed else { return }
        var body = PacketWriter()
        body.writeVarInt(id)
        build(&body)
        var frame = PacketWriter()
        if compressionThreshold >= 0 {
            var inner = PacketWriter()
            if body.bytes.count >= compressionThreshold, let compressed = try? Zlib.compress(body.bytes) {
                inner.writeVarInt(body.bytes.count)
                inner.writeBytes(compressed)
            } else {
                inner.writeVarInt(0)
                inner.writeBytes(body.bytes)
            }
            frame.writeVarInt(inner.bytes.count)
            frame.writeBytes(inner.bytes)
        } else {
            frame.writeVarInt(body.bytes.count)
            frame.writeBytes(body.bytes)
        }
        bytesSent += frame.bytes.count
        connection.send(content: Data(frame.bytes), completion: .contentProcessed { [weak self] error in
            if let error { self?.queue.async { self?.closeWith("Send failed: \(error.localizedDescription)") } }
        })
    }

    func sendHandshake(host: String, port: UInt16, nextState: Int32) {
        send(HandshakeOut.handshake) { w in
            w.writeVarInt(MCVersion.protocolNumber)
            w.writeString(host)
            w.writeU16(port)
            w.writeVarInt(nextState)
        }
    }
}
