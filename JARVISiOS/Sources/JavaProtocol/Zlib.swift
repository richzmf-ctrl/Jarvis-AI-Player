import Foundation
import Compression

/// zlib (RFC 1950) framing around Apple's raw-DEFLATE `COMPRESSION_ZLIB` codec.
/// Minecraft Java compresses packets with zlib; Apple's codec omits the 2-byte header
/// and Adler-32 trailer, so they are handled here.
enum Zlib {
    static func decompress(_ input: [UInt8], expectedSize: Int) throws -> [UInt8] {
        guard input.count > 2, expectedSize > 0, expectedSize <= 16 * 1024 * 1024 else {
            throw ProtocolError.decompressionFailed
        }
        let body = Array(input[2...])
        var output = [UInt8](repeating: 0, count: expectedSize)
        let written = output.withUnsafeMutableBufferPointer { dst -> Int in
            body.withUnsafeBufferPointer { src -> Int in
                guard let d = dst.baseAddress, let s = src.baseAddress else { return 0 }
                return compression_decode_buffer(d, expectedSize, s, src.count, nil, COMPRESSION_ZLIB)
            }
        }
        guard written == expectedSize else { throw ProtocolError.decompressionFailed }
        return output
    }

    static func compress(_ input: [UInt8]) throws -> [UInt8] {
        let capacity = input.count * 2 + 128
        var output = [UInt8](repeating: 0, count: capacity)
        let written = output.withUnsafeMutableBufferPointer { dst -> Int in
            input.withUnsafeBufferPointer { src -> Int in
                guard let d = dst.baseAddress, let s = src.baseAddress else { return 0 }
                return compression_encode_buffer(d, capacity, s, src.count, nil, COMPRESSION_ZLIB)
            }
        }
        guard written > 0 else { throw ProtocolError.compressionFailed }
        var result: [UInt8] = [0x78, 0x9C]
        result.append(contentsOf: output[0..<written])
        let a = adler32(input)
        result.append(UInt8((a >> 24) & 0xFF))
        result.append(UInt8((a >> 16) & 0xFF))
        result.append(UInt8((a >> 8) & 0xFF))
        result.append(UInt8(a & 0xFF))
        return result
    }

    static func adler32(_ data: [UInt8]) -> UInt32 {
        var a: UInt32 = 1
        var b: UInt32 = 0
        for byte in data {
            a = (a + UInt32(byte)) % 65521
            b = (b + a) % 65521
        }
        return (b << 16) | a
    }
}
