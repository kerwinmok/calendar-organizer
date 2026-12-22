import Foundation

/// Small wrapper so the regular expressions stay identical to the desktop app's.
struct Pattern: @unchecked Sendable {
    private let regex: NSRegularExpression

    init(_ source: String) {
        regex = try! NSRegularExpression(pattern: source)
    }

    /// Every match as its groups, where index 0 is the whole match and unused groups are nil.
    func all(in text: String) -> [[String?]] {
        let ns = text as NSString
        return regex.matches(in: text, range: NSRange(location: 0, length: ns.length)).map { match in
            (0..<match.numberOfRanges).map { i in
                let r = match.range(at: i)
                return r.location == NSNotFound ? nil : ns.substring(with: r)
            }
        }
    }

    func first(in text: String) -> [String?]? { all(in: text).first }
    func found(in text: String) -> Bool { first(in: text) != nil }

    func split(_ text: String) -> [String] {
        let ns = text as NSString
        var parts: [String] = []
        var cursor = 0
        for match in regex.matches(in: text, range: NSRange(location: 0, length: ns.length)) {
            parts.append(ns.substring(with: NSRange(location: cursor, length: match.range.location - cursor)))
            cursor = match.range.location + match.range.length
        }
        parts.append(ns.substring(from: cursor))
        return parts
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    func containsAny(_ words: String...) -> Bool { words.contains { contains($0) } }
}
