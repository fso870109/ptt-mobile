import Foundation
import Security

/// 登入 token 與推播 token 存在 iOS 鑰匙圈（Keychain），不再放 UserDefaults。
/// 只有這台裝置解鎖過後能讀（kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly），不會跟著備份或換機搬走。
enum KeychainStore {
    private static let service = "app.ptt.mobile"

    static func get(_ key: String) -> String? {
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }

    @discardableResult
    static func set(_ value: String, for key: String) -> Bool {
        remove(key)
        if value.isEmpty { return true }
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: Data(value.utf8),
        ]
        return SecItemAdd(q as CFDictionary, nil) == errSecSuccess
    }

    static func remove(_ key: String) {
        let q: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
        ]
        SecItemDelete(q as CFDictionary)
    }

    /// 舊版存在 UserDefaults 的值：搬進鑰匙圈後刪掉
    static func migrate(_ key: String, from defaults: UserDefaults) -> String {
        if let v = get(key), !v.isEmpty { defaults.removeObject(forKey: key); return v }
        let old = defaults.string(forKey: key) ?? ""
        if !old.isEmpty, set(old, for: key) { defaults.removeObject(forKey: key) }
        return old
    }
}
