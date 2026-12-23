import Foundation

public struct AiError: LocalizedError, Equatable {
    public let errorDescription: String?
    public init(_ message: String) { errorDescription = message }
}

/// The AI services that can read a typed sentence, using the person's own key.
public enum AiProvider: String, CaseIterable, Sendable {
    case gemini, openai, claude

    public var label: String {
        switch self {
        case .gemini: return "Gemini"
        case .openai: return "OpenAI"
        case .claude: return "Claude"
        }
    }

    /// Each service's small, low-cost model. The person can type a different one.
    public var defaultModel: String {
        switch self {
        case .gemini: return "gemini-flash-lite-latest"
        case .openai: return "gpt-6-luna"
        case .claude: return "claude-haiku-5-5"
        }
    }

    public var keyPage: URL {
        switch self {
        case .gemini: return URL(string: "https://aistudio.google.com/apikey")!
        case .openai: return URL(string: "https://platform.openai.com/api-keys")!
        case .claude: return URL(string: "https://platform.claude.com/settings/keys")!
        }
    }

    public func request(sentence: String, reference: Day, key: String, model: String) throws -> URLRequest {
        let prompt = Self.prompt(sentence, reference)
        let message = ["role": "user", "content": prompt]
        let address: String
        let headers: [String: String]
        let body: [String: Any]
        switch self {
        case .gemini:
            let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._"))
            let name = model.addingPercentEncoding(withAllowedCharacters: allowed) ?? defaultModel
            address = "https://generativelanguage.googleapis.com/v1beta/models/\(name):generateContent"
            headers = ["x-goog-api-key": key]
            body = ["contents": [["parts": [["text": prompt]]]],
                    "generationConfig": ["responseMimeType": "application/json"]]
        case .openai:
            address = "https://api.openai.com/v1/chat/completions"
            headers = ["Authorization": "Bearer \(key)"]
            body = ["model": model, "messages": [message], "response_format": ["type": "json_object"]]
        case .claude:
            address = "https://api.anthropic.com/v1/messages"
            headers = ["x-api-key": key, "anthropic-version": "2026-10-21"]
            body = ["model": model, "max_tokens": 8000, "messages": [message]]
        }
        guard let url = URL(string: address) else { throw AiError("The model name is not valid.") }
        var request = URLRequest(url: url, timeoutInterval: 30)
        request.httpMethod = "POST"
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        for (name, value) in headers { request.setValue(value, forHTTPHeaderField: name) }
        return request
    }

    /// Reads the service's reply, or explains in plain words what went wrong.
    public func result(status: Int, data: Data, reference: Day) throws -> ParseResult {
        switch status {
        case 200: break
        case 401, 403: throw AiError("\(label) did not accept the key.")
        case 400 where String(decoding: data, as: UTF8.self).contains("API_KEY_INVALID"):
            throw AiError("\(label) did not accept the key.")
        case 404: throw AiError("\(label) does not have that model.")
        case 402, 429: throw AiError("\(label) says the key has reached its limit.")
        case 503, 529: throw AiError("\(label) is too busy right now.")
        default: throw AiError("\(label) returned error \(status).")
        }
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any], let text = answer(in: root) else {
            throw AiError("\(label) sent an empty answer.")
        }
        return try Self.schedule(from: text, label: label, reference: reference)
    }

    private func answer(in root: [String: Any]) -> String? {
        switch self {
        case .gemini:
            let first = (root["candidates"] as? [[String: Any]])?.first
            let parts = (first?["content"] as? [String: Any])?["parts"] as? [[String: Any]] ?? []
            return parts.first { $0["text"] is String && $0["thought"] as? Bool != true }?["text"] as? String
        case .openai:
            let first = (root["choices"] as? [[String: Any]])?.first
            return (first?["message"] as? [String: Any])?["content"] as? String
        case .claude:
            let blocks = root["content"] as? [[String: Any]] ?? []
            return blocks.first { $0["type"] as? String == "text" }?["text"] as? String
        }
    }

    static func schedule(from text: String, label: String, reference: Day) throws -> ParseResult {
        guard let open = text.firstIndex(of: "{"), let close = text.lastIndex(of: "}"), open < close,
              let root = try? JSONSerialization.jsonObject(with: Data(text[open...close].utf8)) as? [String: Any] else {
            throw AiError("\(label) sent an answer the app could not read.")
        }
        var result = ParseResult()
        for item in root["events"] as? [[String: Any]] ?? [] {
            let title = readTitle(item, fallback: "Event")
            guard let start = time(item["startTime"]), let end = time(item["endTime"]) else {
                result.warnings.append("Skipped \(title): no clear start and end time.")
                continue
            }
            let day: Day
            if let raw = item["date"] as? String, !raw.trimmed.isEmpty {
                guard let read = date(raw) else {
                    result.warnings.append("Skipped \(title): the date was not clear.")
                    continue
                }
                day = read
            } else {
                day = reference
            }
            result.events.append(CalendarEvent(title: title, start: LocalStamp(day, start),
                                               end: LocalStamp(end > start ? day : day + 1, end), category: readCategory(item)))
        }
        for item in root["recurringRules"] as? [[String: Any]] ?? [] {
            let title = readTitle(item, fallback: "Recurring event")
            let days = Set((item["daysOfWeek"] as? [String] ?? []).compactMap { name in
                Weekday.allCases.first { name.trimmed.lowercased().hasPrefix($0.shortName.lowercased()) }
            })
            guard !days.isEmpty, let start = time(item["startTime"]), let end = time(item["endTime"]) else {
                result.warnings.append("Skipped \(title): no clear days and times.")
                continue
            }
            result.rules.append(RecurringRule(title: title, days: days, startTime: start, endTime: end, category: readCategory(item)))
        }
        return result
    }

    private static func readTitle(_ item: [String: Any], fallback: String) -> String {
        let title = (item["title"] as? String ?? "").trimmed
        return title.isEmpty ? fallback : title
    }

    private static func readCategory(_ item: [String: Any]) -> EventCategory {
        (item["category"] as? String).flatMap { EventCategory(rawValue: $0.trimmed.uppercased()) } ?? .general
    }

    private static let timePattern = Pattern(#"^([01]\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?$"#)
    private static let datePattern = Pattern(#"^(\d{4})-(\d{2})-(\d{2})$"#)

    private static func time(_ raw: Any?) -> ClockTime? {
        guard let m = (raw as? String).flatMap({ timePattern.first(in: $0.trimmed) }) else { return nil }
        return ClockTime(Int(m[1]!)!, Int(m[2]!)!)
    }

    private static func date(_ raw: String) -> Day? {
        guard let m = datePattern.first(in: raw.trimmed), let y = Int(m[1]!), let mo = Int(m[2]!), let d = Int(m[3]!),
              (1...12).contains(mo), (1...31).contains(d) else { return nil }
        let day = Day(y, mo, d)
        return day.ymd.month == mo ? day : nil
    }

    private static func prompt(_ sentence: String, _ reference: Day) -> String {
        let weekdays = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"]
        return """
        Convert the scheduling request into JSON only. No explanation.
        Reference date: \(reference.iso) (\(weekdays[reference.weekday.rawValue - 1])).
        Schedule concrete events and recurringRules directly into realistic non-late-night slots \
        (respecting any sleep, wake-up, work, study, or workout timing hints the user gives).
        Output schema:
        {
          "events": [{"title": "string", "date": "YYYY-MM-DD", "startTime": "HH:mm", "endTime": "HH:mm", "category": "WORK|BUSY|WORKOUT|STUDY|GENERAL"}],
          "recurringRules": [{"title": "string", "daysOfWeek": ["MONDAY", "TUESDAY"], "startTime": "HH:mm", "endTime": "HH:mm", "category": "WORK|BUSY|WORKOUT|STUDY|GENERAL"}]
        }
        Use 24-hour HH:mm times.
        Input: \(sentence)
        """
    }
}
