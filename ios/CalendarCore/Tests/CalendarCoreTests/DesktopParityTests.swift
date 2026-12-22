import XCTest
@testable import CalendarCore

/// desktop.json holds what the Windows app's own code produced for these inputs.
final class DesktopParityTests: XCTestCase {
    struct Event: Codable, Equatable { var uid, title, start, end, category, notes: String }
    struct Rule: Codable, Equatable {
        var title: String, days: [Int], start, end, category: String, first, last: String?, notes: String
    }
    struct Sentence: Codable {
        var input: String, events: [Event], rules: [Rule], goals: [String], sleep: String?, warnings: [String]
    }
    struct Ics: Codable { var text: String, events: [Event], rules: [Rule], warnings: [String] }
    struct Duration: Codable { var input: String, seconds: Int? }
    struct Fixture: Codable { var sentences: [Sentence], ics: Ics, export: String, durations: [Duration] }

    private func fixture() throws -> Fixture {
        let url = try XCTUnwrap(Bundle.module.url(forResource: "desktop", withExtension: "json", subdirectory: "Fixtures"))
        return try JSONDecoder().decode(Fixture.self, from: Data(contentsOf: url))
    }

    private func plain(_ e: CalendarEvent, uid: Bool = true) -> Event {
        Event(uid: uid ? e.uid : "", title: e.title, start: e.start.basic, end: e.end.basic,
              category: e.category.rawValue, notes: e.notes)
    }

    private func plain(_ r: RecurringRule) -> Rule {
        Rule(title: r.title, days: r.sortedDays.map(\.rawValue), start: r.startTime.hhmm, end: r.endTime.hhmm,
             category: r.category.rawValue, first: r.startDate?.iso, last: r.endDate?.iso, notes: r.notes)
    }

    func testSentencesMatchDesktop() throws {
        let sentences = try fixture().sentences
        XCTAssertGreaterThan(sentences.count, 40)
        for expected in sentences {
            let result = RuleParser().parse(expected.input, reference: Day(2026, 11, 16))
            XCTAssertEqual(result.events.map { plain($0, uid: false) }, expected.events, expected.input)
            XCTAssertEqual(result.rules.map(plain), expected.rules, expected.input)
            XCTAssertEqual(result.goals, expected.goals, expected.input)
            XCTAssertEqual(result.sleepTime?.hhmm, expected.sleep, expected.input)
            XCTAssertEqual(result.warnings, expected.warnings, expected.input)
        }
    }

    func testIcsImportMatchesDesktop() throws {
        let expected = try fixture().ics
        let result = IcsParser(zone: TimeZone(identifier: "America/Denver")!).parse(expected.text)
        XCTAssertEqual(result.events.map { plain($0) }, expected.events)
        XCTAssertEqual(result.rules.map(plain), expected.rules)
        XCTAssertEqual(result.warnings, expected.warnings)
    }

    func testIcsExportMatchesDesktop() throws {
        let event = CalendarEvent(
            uid: "evt-10@calendar-organizer", title: "Dentist, Checkup; Room 2",
            start: LocalStamp(Day(2026, 11, 18), ClockTime(15, 0)), end: LocalStamp(Day(2026, 11, 18), ClockTime(16, 0)),
            category: .busy,
            notes: "First line\nSecond very long line with plenty of text to trigger folding at seventy five characters, twice over if it can possibly be managed here")
        let rule = RecurringRule(id: 4, title: "Night \\ Shift", days: [.friday, .wednesday],
                                 startTime: ClockTime(22, 0), endTime: ClockTime(6, 0), category: .work,
                                 startDate: Day(2026, 11, 16), endDate: Day(2026, 12, 31), notes: "Badge")
        XCTAssertEqual(IcsExporter().export(events: [event], rules: [rule], today: Day(2026, 11, 16)), try fixture().export)
    }

    func testDurationsMatchDesktop() throws {
        for expected in try fixture().durations {
            XCTAssertEqual(Durations.parse(expected.input), expected.seconds, expected.input)
        }
    }
}
