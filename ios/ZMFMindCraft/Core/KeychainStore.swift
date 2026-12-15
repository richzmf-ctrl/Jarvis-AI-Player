import Foundation
import Security

/// iOS Keychain storage for Microsoft / Xbox Live / Minecraft session tokens.
///
/// The engine never writes tokens to disk; prismarine-auth's cache is backed by these calls through
/// the bridge (keychain.get / keychain.set / keychain.delete). Items are this-device-only, so they
/// are not migrated to other devices or included in unencrypted backups, and are readable after the
/// first unlock so a running session can refresh tokens while the screen is locked.
struct KeychainStore {
    let service: String

    init(service: String = "com.zmftechnologies.mindcraft.auth") { self.service = service }

    enum KeychainError: LocalizedError {
        case status(OSStatus)
        var errorDescription: String? {
            if case .status(let s) = self {
                return (SecCopyErrorMessageString(s, nil) as String?) ?? "Keychain error \(s)"
            }
            return nil
        }
    }

    /// Only engine auth-cache keys are accepted, so the bridge cannot be used to read other items.
    static func isAllowedKey(_ key: String) -> Bool {
        key.hasPrefix("zmf.auth.") && key.count < 200
    }

    private func base(_ key: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword,
         kSecAttrService as String: service,
         kSecAttrAccount as String: key]
    }

    func get(_ key: String) throws -> String? {
        var q = base(key)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var out: CFTypeRef?
        let s = SecItemCopyMatching(q as CFDictionary, &out)
        if s == errSecItemNotFound { return nil }
        guard s == errSecSuccess, let data = out as? Data else { throw KeychainError.status(s) }
        return String(data: data, encoding: .utf8)
    }

    func set(_ key: String, _ value: String) throws {
        let data = Data(value.utf8)
        let attrs: [String: Any] = [kSecValueData as String: data,
                                    kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var s = SecItemUpdate(base(key) as CFDictionary, attrs as CFDictionary)
        if s == errSecItemNotFound {
            var add = base(key)
            add.merge(attrs) { $1 }
            s = SecItemAdd(add as CFDictionary, nil)
        }
        guard s == errSecSuccess else { throw KeychainError.status(s) }
    }

    func delete(_ key: String) throws {
        let s = SecItemDelete(base(key) as CFDictionary)
        guard s == errSecSuccess || s == errSecItemNotFound else { throw KeychainError.status(s) }
    }

    /// Number of stored token entries (for Diagnostics; values are never shown).
    func count() -> Int {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: service,
                                kSecReturnAttributes as String: true,
                                kSecMatchLimit as String: kSecMatchLimitAll]
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let items = out as? [[String: Any]] else { return 0 }
        return items.count
    }

    func deleteAll() throws {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service]
        let s = SecItemDelete(q as CFDictionary)
        guard s == errSecSuccess || s == errSecItemNotFound else { throw KeychainError.status(s) }
    }
}
