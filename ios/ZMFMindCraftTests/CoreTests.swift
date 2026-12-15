import XCTest
@testable import ZMFMindCraft

final class JSONValueTests: XCTestCase {
    func testRoundTripKeepsBoolsAndNumbersApart() throws {
        let src = #"{"a":true,"b":1,"c":"x","d":[1,null,false],"e":{"f":2.5}}"#
        let v = try JSONDecoder().decode(JSONValue.self, from: Data(src.utf8))
        XCTAssertEqual(v["a"].bool, true)
        XCTAssertNil(v["a"].double)
        XCTAssertEqual(v["b"].int, 1)
        XCTAssertEqual(v["d"][1], .null)
        XCTAssertEqual(v["d"][2].bool, false)
        XCTAssertEqual(v["e"]["f"].double, 2.5)
        let again = try JSONDecoder().decode(JSONValue.self, from: try JSONEncoder().encode(v))
        XCTAssertEqual(v, again)
    }

    func testMissingKeysAreNull() {
        let v: JSONValue = ["x": 1]
        XCTAssertTrue(v["missing"]["deeper"].isNull)
        XCTAssertEqual(v["x"].text, "1")
    }
}

final class KeychainStoreTests: XCTestCase {
    let store = KeychainStore(service: "com.zmftechnologies.mindcraft.tests")

    override func tearDown() { try? store.deleteAll() }

    func testSetGetUpdateDelete() throws {
        try store.set("zmf.auth.acct_test.msa", "token-1")
        XCTAssertEqual(try store.get("zmf.auth.acct_test.msa"), "token-1")
        try store.set("zmf.auth.acct_test.msa", "token-2")
        XCTAssertEqual(try store.get("zmf.auth.acct_test.msa"), "token-2")
        try store.delete("zmf.auth.acct_test.msa")
        XCTAssertNil(try store.get("zmf.auth.acct_test.msa"))
    }

    func testOnlyEngineAuthKeysAreAllowedOverTheBridge() {
        XCTAssertTrue(KeychainStore.isAllowedKey("zmf.auth.acct_1.live"))
        XCTAssertFalse(KeychainStore.isAllowedKey("com.apple.something"))
        XCTAssertFalse(KeychainStore.isAllowedKey(""))
    }
}

final class POVMeshTests: XCTestCase {
    private func payload(_ values: [Int16], palette: JSONValue) -> JSONValue {
        let data = values.withUnsafeBufferPointer { Data(buffer: $0) }
        return ["blocks": .string(data.base64EncodedString()), "palette": palette,
                "origin": ["x": 100, "y": 64, "z": -20], "size": ["radius": 8, "up": 4, "down": 4]]
    }

    func testFaceMaskProducesOnlyVisibleFaces() {
        let palette: JSONValue = [["name": "stone", "rgb": [120, 120, 120], "transparent": false, "liquid": false],
                                  ["name": "water", "rgb": [40, 80, 200], "transparent": true, "liquid": true]]
        // One stone block with all 6 faces, one with only the top face, one water block with its top face.
        let m = POVRenderer.build(mesh: payload([0, 0, 0, 0, 63, 1, 0, 0, 0, 4, 0, 1, 0, 1, 4], palette: palette))
        XCTAssertNotNil(m)
        XCTAssertEqual(m?.blocks, 3)
        XCTAssertEqual(m?.faces, 8)
        XCTAssertEqual(m?.origin, SIMD3<Int32>(100, 64, -20))
        XCTAssertEqual(m?.opaque?.sources(for: .vertex).first?.vectorCount, 7 * 4)
        XCTAssertEqual(m?.translucent?.sources(for: .vertex).first?.vectorCount, 4)
    }

    func testEmptyMeshHasNoGeometry() {
        let m = POVRenderer.build(mesh: payload([], palette: []))
        XCTAssertNotNil(m)
        XCTAssertNil(m?.opaque)
        XCTAssertNil(m?.translucent)
    }
}
