import CalendarCore
import SwiftUI

extension Day {
    static var today: Day { LocalStamp(date: .now, in: .current).day }
    var date: Date { LocalStamp(self, ClockTime(12, 0)).date(in: .current) }
}

extension LocalStamp {
    static var now: LocalStamp { LocalStamp(date: .now, in: .current) }
    var date: Date { date(in: .current) }
}

extension ClockTime {
    /// Follows the phone's 12 or 24 hour setting.
    var text: String { LocalStamp(Day(2001, 1, 1), self).date.formatted(date: .omitted, time: .shortened) }
}

extension EventColor {
    var color: Color {
        Color(red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255)
    }

    /// Menus draw icons in one color unless the image insists on its own.
    func dot(or calendar: EventColor?) -> UIImage {
        let shown = self == .calendarDefault ? calendar ?? .slate : self
        return UIImage(systemName: self == .calendarDefault ? "calendar.circle.fill" : "circle.fill")!
            .withTintColor(UIColor(shown.color), renderingMode: .alwaysOriginal)
    }
}

extension CalendarEvent {
    var timeText: String {
        let sameDay = start.day == end.day || end == LocalStamp(start.day + 1)
        let range = "\(start.time.text) – \(end.time.text)"
        return sameDay || end.seconds - start.seconds < 86_400
            ? range
            : "\(start.day.date.formatted(.dateTime.month().day())) – \(end.day.date.formatted(.dateTime.month().day()))"
    }
}

extension RecurringRule {
    var daysText: String {
        switch days {
        case Set(Weekday.allCases): return "Every day"
        case [.monday, .tuesday, .wednesday, .thursday, .friday]: return "Weekdays"
        case [.saturday, .sunday]: return "Weekends"
        default: return sortedDays.map(\.shortName).joined(separator: ", ")
        }
    }

    var timeText: String { "\(startTime.text) – \(endTime.text)" }
}
