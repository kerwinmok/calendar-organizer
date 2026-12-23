import XCTest
@testable import CalendarCore

final class CalendarTests: XCTestCase {
    private let monday = Day(2026, 11, 16)

    private func event(_ title: String, _ from: ClockTime, _ to: ClockTime, day: Int = 0, calendar: Int = 1) -> CalendarEvent {
        CalendarEvent(uid: title, title: title, start: LocalStamp(monday + day, from),
                      end: LocalStamp(monday + (to > from ? day : day + 1), to), calendarId: calendar)
    }

    func testDatesMatchFoundationAcrossLeapYears() {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        for number in stride(from: -40_000, through: 60_000, by: 37) {
            let c = calendar.dateComponents([.year, .month, .day, .weekday], from: Date(timeIntervalSince1970: Double(number) * 86_400))
            let day = Day(number: number)
            XCTAssertEqual([day.ymd.year, day.ymd.month, day.ymd.day], [c.year, c.month, c.day])
            XCTAssertEqual(day.weekday.rawValue, (c.weekday! + 5) % 7 + 1)
            XCTAssertEqual(Day(c.year!, c.month!, c.day!), day)
        }
        XCTAssertEqual(Day(2026, 11, 22).weekStart, monday)
        XCTAssertEqual(monday.weekStart, monday)
        XCTAssertEqual(LocalStamp(seconds: -1).day, Day(1969, 12, 31))
    }

    func testRepeatingEventStaysWithinItsDates() {
        let rule = RecurringRule(id: 1, title: "Work", days: [.monday, .tuesday, .wednesday, .thursday],
                                 startTime: ClockTime(7, 0), endTime: ClockTime(18, 0), category: .work,
                                 startDate: Day(2026, 11, 17), endDate: Day(2026, 11, 19))
        let events = rule.expand(from: monday, to: monday + 6)
        XCTAssertEqual(events.map(\.start.basic), ["20261117T070000", "20261118T070000", "20261119T070000"])
        XCTAssertEqual(events[0].end.basic, "20261117T180000")
    }

    func testRepeatPastMidnightShowsOnTheNextDay() {
        let rule = RecurringRule(id: 2, title: "Night Shift", days: [.sunday], startTime: ClockTime(22, 0), endTime: ClockTime(6, 0))
        let events = rule.expand(from: monday, to: monday)
        XCTAssertEqual(events.map(\.start.basic), ["20261115T220000"])
        XCTAssertEqual(events.map(\.end.basic), ["20261116T060000"])
        let placed = DayLayout.place(events, on: monday)
        XCTAssertEqual(placed.map { [$0.start, $0.end] }, [[0, 6 * 3600]])
    }

    func testOverlappingEventsShareTheWidth() {
        let placed = DayLayout.place([
            event("a", ClockTime(9, 0), ClockTime(12, 0)), event("b", ClockTime(10, 0), ClockTime(11, 0)),
            event("c", ClockTime(11, 0), ClockTime(13, 0)), event("d", ClockTime(13, 0), ClockTime(14, 0))
        ], on: monday)
        XCTAssertEqual(placed.map(\.id), ["a", "b", "c", "d"])
        XCTAssertEqual(placed.map(\.lane), [0, 1, 1, 0])
        XCTAssertEqual(placed.map(\.lanes), [2, 2, 2, 1])
    }

    func testAllDayEventIsNotInTheGrid() {
        let allDay = event("x", ClockTime(0, 0), ClockTime(0, 0))
        XCTAssertTrue(DayLayout.coversWholeDay(allDay, monday))
        XCTAssertTrue(DayLayout.place([allDay], on: monday).isEmpty)
        XCTAssertFalse(DayLayout.coversWholeDay(allDay, monday + 1))
    }

    func testHiddenCalendarsAndColors() {
        var data = CalendarData()
        data.save(event("b", ClockTime(10, 0), ClockTime(11, 0), calendar: 2))
        data.save(event("a", ClockTime(9, 0), ClockTime(10, 0)))
        XCTAssertEqual(data.visibleEvents(from: monday, to: monday).map(\.title), ["a", "b"])
        XCTAssertEqual(data.color(of: data.events[0]), .teal)
        var work = data.calendars[1]
        work.visible = false
        data.update(work)
        XCTAssertEqual(data.visibleEvents(from: monday, to: monday).map(\.title), ["a"])
    }

    func testRecoloringAnEventOrAWholeSeries() {
        var data = CalendarData()
        data.add(RuleParser().parse("work weekdays 9-5, meeting today 6-7pm", reference: monday), calendarId: 2, color: .pink)
        XCTAssertEqual([data.rules[0].color, data.events[0].color], [.pink, .pink])
        let shown = data.visibleEvents(from: monday, to: monday)
        data.setColor(.red, of: shown[0])
        XCTAssertEqual([data.rules[0].color, data.events[0].color], [.red, .pink])
        data.setColor(.green, of: shown[1])
        XCTAssertEqual([data.rules[0].color, data.events[0].color], [.red, .green])
    }

    func testDeletingACalendarKeepsItsEvents() {
        var data = CalendarData()
        data.save(event("a", ClockTime(9, 0), ClockTime(10, 0)))
        data.save(RecurringRule(title: "r", days: [.monday], startTime: ClockTime(1, 0), endTime: ClockTime(2, 0)))
        data.deleteCalendar(id: 1)
        XCTAssertEqual(data.events[0].calendarId, 2)
        XCTAssertEqual(data.rules[0].calendarId, 2)
        data.deleteCalendar(id: 2)
        data.deleteCalendar(id: 3)
        XCTAssertEqual(data.calendars.map(\.id), [3])
    }

    func testImportingTwiceDoesNotDuplicate() {
        var data = CalendarData()
        data.save(event("a", ClockTime(9, 0), ClockTime(10, 0)))
        data.save(RecurringRule(title: "r", days: [.monday], startTime: ClockTime(1, 0), endTime: ClockTime(2, 0),
                                startDate: monday, notes: "Emoji 🎓 " + String(repeating: "🎓é", count: 60)))
        let text = IcsExporter().export(events: data.events, rules: data.rules, today: monday)
        for line in text.components(separatedBy: "\r\n") { XCTAssertLessThanOrEqual(line.utf16.count, 75) }

        var other = CalendarData()
        let parsed = IcsParser().parse(text)
        XCTAssertEqual(other.importIcs(parsed, calendarId: 3), 2)
        XCTAssertEqual(other.importIcs(parsed, calendarId: 3), 1)
        XCTAssertEqual(other.events.count, 1)
        XCTAssertEqual(other.rules.count, 1)
        XCTAssertEqual(other.rules[0].notes, data.rules[0].notes)
        XCTAssertEqual(other.events[0].calendarId, 3)
    }

    // MARK: Saving

    private func store() -> CalendarStore {
        CalendarStore(file: FileManager.default.temporaryDirectory
            .appendingPathComponent(UUID().uuidString).appendingPathComponent("calendar.json"))
    }

    func testSaveAndReload() throws {
        let store = store()
        guard case .new = try store.load() else { return XCTFail("expected no file") }
        var data = CalendarData()
        data.save(event("a", ClockTime(9, 0), ClockTime(10, 0)))
        data.add(RuleParser().parse("i work mon-thurs 7-6pm", reference: monday), calendarId: 2)
        data.addCalendar(name: "Gym", color: .green)
        data.timer.start(now: Date(timeIntervalSince1970: 1000))
        try store.save(data)
        guard case .data(let loaded) = try store.load() else { return XCTFail("expected data") }
        XCTAssertEqual(loaded, data)
    }

    func testDamagedFileIsKept() throws {
        let store = store()
        try store.save(CalendarData())
        let bad = Data("{\"version\":1,\"events\":[".utf8)
        try bad.write(to: store.file)
        guard case .damaged(let copy) = try store.load() else { return XCTFail("expected damaged") }
        XCTAssertEqual(try Data(contentsOf: copy), bad)
        XCTAssertFalse(FileManager.default.fileExists(atPath: store.file.path))
    }
}
