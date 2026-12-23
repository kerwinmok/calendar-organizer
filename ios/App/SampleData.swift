#if DEBUG
import CalendarCore
import Foundation
import SwiftUI

/// Made-up data for screenshots and UI tests. Not part of the installed app.
enum SampleData {
    @MainActor
    static func modelForTests() -> AppModel? {
        let env = ProcessInfo.processInfo.environment
        guard let name = env["UI_STORE"] else { return nil }
        UserDefaults.standard.removeObject(forKey: "calendarMode")
        let model = AppModel(store: CalendarStore(file: .temporaryDirectory.appending(path: "ui-\(name).json")))
        if env["UI_SAMPLE"] != nil { model.change { fill(&$0) } }
        if let seconds = env["UI_FOCUS_SECONDS"].flatMap({ Int($0) }) {
            model.applyTimerSettings { $0.set(.focus, seconds: seconds) }
        }
        return model
    }

    /// The simulator ignores the system appearance setting in screen tests.
    static var colorScheme: ColorScheme? {
        ProcessInfo.processInfo.environment["UI_DARK"] == nil ? nil : .dark
    }

    private static func fill(_ data: inout CalendarData) {
        let monday = Day.today.weekStart
        func rule(_ title: String, _ days: Set<Weekday>, _ from: ClockTime, _ to: ClockTime, _ color: EventColor, _ calendar: Int) {
            data.save(RecurringRule(title: title, days: days, startTime: from, endTime: to, calendarId: calendar, color: color))
        }
        func event(_ title: String, _ day: Int, _ from: ClockTime, _ to: ClockTime, _ color: EventColor, _ calendar: Int) {
            data.save(CalendarEvent(title: title, start: LocalStamp(monday + day, from), end: LocalStamp(monday + day, to),
                                    calendarId: calendar, color: color))
        }
        rule("CMPT 201 Lecture", [.monday, .wednesday, .friday], ClockTime(9, 30), ClockTime(11, 0), .blue, 3)
        rule("MATH 240 Lecture", [.tuesday, .thursday], ClockTime(13, 30), ClockTime(15, 0), .purple, 3)
        rule("Work", [.saturday, .sunday], ClockTime(10, 0), ClockTime(16, 0), .calendarDefault, 2)
        rule("Gym", [.monday, .tuesday, .wednesday, .thursday, .friday], ClockTime(17, 0), ClockTime(18, 0), .green, 1)
        event("STAT 201 Lab", 1, ClockTime(10, 30), ClockTime(12, 30), .teal, 3)
        for day in 0..<7 {
            event("Study block", day, ClockTime(14, 0), ClockTime(15, 30), .amber, 3)
        }
        event("Coffee with Sam", 3, ClockTime(11, 30), ClockTime(12, 30), .pink, 1)
        data.save(CalendarEvent(title: "Reading day", start: LocalStamp(monday + 4), end: LocalStamp(monday + 5), color: .slate))
    }
}
#endif
