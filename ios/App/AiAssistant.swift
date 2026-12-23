import CalendarCore
import Foundation
import Security

/// The chosen AI service. It is contacted only when a sentence is typed or a key is checked.
struct AiAssistant {
    static let providerSetting = "aiProvider"
    static func modelSetting(_ provider: AiProvider) -> String { "aiModel-\(provider.rawValue)" }

    let provider: AiProvider
    let key: String
    let model: String

    init(provider: AiProvider, key: String) {
        self.provider = provider
        self.key = key
        let typed = UserDefaults.standard.string(forKey: Self.modelSetting(provider))?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        model = typed.isEmpty ? provider.defaultModel : typed
    }

    /// Nil when AI is off or has no key, so the built-in rules are used.
    static var current: AiAssistant? {
        guard let provider = AiProvider(rawValue: UserDefaults.standard.string(forKey: providerSetting) ?? ""),
              let key = AiKeys.read(provider) else { return nil }
        return AiAssistant(provider: provider, key: key)
    }

    func read(_ sentence: String, reference: Day) async throws -> ParseResult {
        #if DEBUG
        if let reply = ProcessInfo.processInfo.environment["UI_AI_REPLY"] {
            return try provider.result(status: 200, data: Data(reply.utf8), reference: reference)
        }
        #endif
        let request = try provider.request(sentence: sentence, reference: reference, key: key, model: model)
        let (data, response) = try await URLSession(configuration: .ephemeral).data(for: request)
        return try provider.result(status: (response as? HTTPURLResponse)?.statusCode ?? 0, data: data, reference: reference)
    }
}

/// Keys live in the iPhone's Keychain, never in the calendar file or in exports.
enum AiKeys {
    private static func query(_ provider: AiProvider) -> [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "ai-key", kSecAttrAccount: provider.rawValue]
    }

    static func read(_ provider: AiProvider) -> String? {
        var found: CFTypeRef?
        let search = query(provider).merging([kSecReturnData: true]) { $1 }
        guard SecItemCopyMatching(search as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return nil }
        return String(decoding: data, as: UTF8.self)
    }

    static func save(_ key: String, for provider: AiProvider) -> Bool {
        SecItemDelete(query(provider) as CFDictionary)
        let item = query(provider).merging([
            kSecValueData: Data(key.utf8),
            kSecAttrAccessible: kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        ]) { $1 }
        return SecItemAdd(item as CFDictionary, nil) == errSecSuccess
    }

    static func delete(_ provider: AiProvider) { SecItemDelete(query(provider) as CFDictionary) }
}
