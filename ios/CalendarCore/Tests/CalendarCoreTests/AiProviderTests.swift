import XCTest
@testable import CalendarCore

final class AiProviderTests: XCTestCase {
    private let monday = Day(2026, 11, 16)
    private let answer = """
    ```json
    {"events":[{"title":"Dentist","date":"2026-11-18","startTime":"15:00","endTime":"16:00","category":"BUSY"},
               {"title":"Party","startTime":"22:00","endTime":"01:00","category":"FUN"},
               {"title":"No time","date":"2026-11-18"},
               {"title":"Bad date","date":"2026-02-30","startTime":"10:00","endTime":"11:00"}],
     "recurringRules":[{"title":"Work","daysOfWeek":["MONDAY","Thu"],"startTime":"09:00","endTime":"17:00","category":"WORK"},
                       {"title":"No days","daysOfWeek":[],"startTime":"09:00","endTime":"17:00"}]}
    ```
    """

    private func reply(_ provider: AiProvider, _ text: String) throws -> Data {
        let root: [String: Any]
        switch provider {
        case .gemini:
            root = ["candidates": [["content": ["parts": [["text": "hmm", "thought": true], ["text": text]]]]]]
        case .openai: root = ["choices": [["message": ["content": text]]]]
        case .claude: root = ["content": [["type": "thinking", "thinking": "hmm"], ["type": "text", "text": text]]]
        }
        return try JSONSerialization.data(withJSONObject: root)
    }

    func testEveryProviderAnswerIsRead() throws {
        for provider in AiProvider.allCases {
            let result = try provider.result(status: 200, data: reply(provider, answer), reference: monday)
            XCTAssertEqual(result.events.map(\.title), ["Dentist", "Party"])
            XCTAssertEqual(result.events.map(\.start.basic), ["20261118T150000", "20261116T220000"])
            XCTAssertEqual(result.events[1].end.basic, "20261117T010000")
            XCTAssertEqual(result.events.map(\.category), [.busy, .general])
            XCTAssertEqual(result.rules.map(\.sortedDays), [[.monday, .thursday]])
            XCTAssertEqual(result.warnings.count, 3)
        }
    }

    func testKeysGoOnlyInHeadersToTheRightService() throws {
        let hosts = ["generativelanguage.googleapis.com", "api.openai.com", "api.anthropic.com"]
        for (provider, host) in zip(AiProvider.allCases, hosts) {
            let request = try provider.request(sentence: "gym \"6pm\"", reference: monday, key: "SECRET", model: provider.defaultModel)
            XCTAssertEqual(request.url?.scheme, "https")
            XCTAssertEqual(request.url?.host(), host)
            XCTAssertFalse(request.url!.absoluteString.contains("SECRET"))
            let body = String(decoding: request.httpBody!, as: UTF8.self)
            XCTAssertFalse(body.contains("SECRET"))
            XCTAssertTrue(body.contains("2026-11-16"))
            XCTAssertTrue(request.allHTTPHeaderFields!.values.contains { $0.hasSuffix("SECRET") })
        }
        let odd = try AiProvider.gemini.request(sentence: "x", reference: monday, key: "k", model: "../a b?c")
        XCTAssertEqual(odd.url?.host(), hosts[0])
        XCTAssertNil(odd.url?.query())
    }

    func testProblemsAreExplained() throws {
        func message(_ status: Int, _ body: String) -> String? {
            do {
                _ = try AiProvider.gemini.result(status: status, data: Data(body.utf8), reference: monday)
                return nil
            } catch { return error.localizedDescription }
        }
        XCTAssertEqual(message(400, "{\"reason\":\"API_KEY_INVALID\"}"), "Gemini did not accept the key.")
        XCTAssertEqual(message(401, ""), "Gemini did not accept the key.")
        XCTAssertEqual(message(404, ""), "Gemini does not have that model.")
        XCTAssertEqual(message(429, ""), "Gemini says the key has reached its limit.")
        XCTAssertEqual(message(503, ""), "Gemini is too busy right now.")
        XCTAssertEqual(message(500, ""), "Gemini returned error 500.")
        XCTAssertEqual(message(200, "{}"), "Gemini sent an empty answer.")
        XCTAssertThrowsError(try AiProvider.openai.result(status: 200, data: reply(.openai, "sorry"), reference: monday))
    }
}
