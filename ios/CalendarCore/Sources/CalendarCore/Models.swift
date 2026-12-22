import Foundation

public enum EventCategory: String, Codable, Sendable {
    case work = "WORK", busy = "BUSY", workout = "WORKOUT", study = "STUDY", imported = "IMPORTED", general = "GENERAL"
}

public enum EventSource: String, Codable, Sendable {
    case manual = "MANUAL", recurring = "RECURRING", imported = "IMPORTED"
}

public enum EventColor: String, Codable, CaseIterable, Sendable {
    case calendarDefault = "DEFAULT"
    case blue = "BLUE", teal = "TEAL", green = "GREEN", amber = "AMBER"
    case red = "RED", purple = "PURPLE", pink = "PINK", slate = "SLATE"

    public static let palette: [EventColor] = [.blue, .teal, .green, .amber, .red, .purple, .pink, .slate]

    public var label: String { self == .calendarDefault ? "Calendar default" : rawValue.capitalized }

    public var hex: UInt32 {
        switch self {
        case .calendarDefault: return 0x6c8ebf
        case .blue: return 0x4882de
        case .teal: return 0x38a8c4
        case .green: return 0x58b05c
        case .amber: return 0xe8c43a
        case .red: return 0xde4848
        case .purple: return 0x9b6be0
        case .pink: return 0xe066a6
        case .slate: return 0x8e99a8
        }
    }
}

public struct CalendarLayer: Identifiable, Hashable, Codable, Sendable {
    public var id: Int
    public var name: String
    public var color: EventColor
    public var visible: Bool

    public init(id: Int, name: String, color: EventColor, visible: Bool = true) {
        self.id = id
        self.name = name
        self.color = color
        self.visible = visible
    }
}

public struct CalendarEvent: Identifiable, Hashable, Codable, Sendable {
    public var uid: String
    public var title: String
    public var start: LocalStamp
    public var end: LocalStamp
    public var category: EventCategory
    public var source: EventSource
    public var notes: String
    public var calendarId: Int
    public var color: EventColor
    /// Set on occurrences built from a repeating event. Never saved on its own.
    public var ruleId: Int?

    public var id: String { uid }

    public init(uid: String? = nil, title: String, start: LocalStamp, end: LocalStamp,
                category: EventCategory = .general, source: EventSource = .manual, notes: String = "",
                calendarId: Int = 1, color: EventColor = .calendarDefault, ruleId: Int? = nil) {
        let clean = uid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.uid = clean.isEmpty ? UUID().uuidString.lowercased() + "@calendar-organizer" : clean
        self.title = title
        self.start = start
        self.end = end
        self.category = category
        self.source = source
        self.notes = notes
        self.calendarId = calendarId
        self.color = color
        self.ruleId = ruleId
    }
}

public struct RecurringRule: Identifiable, Hashable, Codable, Sendable {
    public var id: Int
    public var title: String
    public var days: Set<Weekday>
    public var startTime: ClockTime
    public var endTime: ClockTime
    public var category: EventCategory
    public var startDate: Day?
    public var endDate: Day?
    public var calendarId: Int
    public var color: EventColor
    public var notes: String

    public init(id: Int = 0, title: String, days: Set<Weekday>, startTime: ClockTime, endTime: ClockTime,
                category: EventCategory = .general, startDate: Day? = nil, endDate: Day? = nil,
                calendarId: Int = 1, color: EventColor = .calendarDefault, notes: String = "") {
        self.id = id
        self.title = title
        self.days = days
        self.startTime = startTime
        self.endTime = endTime
        self.category = category
        self.startDate = startDate
        self.endDate = endDate
        self.calendarId = calendarId
        self.color = color
        self.notes = notes
    }

    public var sortedDays: [Weekday] { days.sorted() }

    /// Occurrences that touch any day from `from` through `to`.
    public func expand(from: Day, to: Day) -> [CalendarEvent] {
        guard !days.isEmpty, to >= from else { return [] }
        let rangeStart = LocalStamp(from)
        let rangeEnd = LocalStamp(to + 1)
        var result: [CalendarEvent] = []
        // Starts a day early so an event running past midnight still shows.
        for number in (from.number - 1)...to.number {
            let day = Day(number: number)
            guard applies(on: day) else { continue }
            let event = occurrence(on: day)
            if event.start < rangeEnd && event.end > rangeStart {
                result.append(event)
            }
        }
        return result
    }

    private func applies(on day: Day) -> Bool {
        guard days.contains(day.weekday) else { return false }
        if let startDate, day < startDate { return false }
        if let endDate, day > endDate { return false }
        return true
    }

    private func occurrence(on day: Day) -> CalendarEvent {
        let endDay = endTime > startTime ? day : day + 1
        return CalendarEvent(uid: "rule-\(id)-\(day.iso)@calendar-organizer", title: title,
                             start: LocalStamp(day, startTime), end: LocalStamp(endDay, endTime),
                             category: category, source: .recurring, notes: notes,
                             calendarId: calendarId, color: color, ruleId: id)
    }
}
