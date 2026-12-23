import Foundation

/// Everything the app saves.
public struct CalendarData: Codable, Hashable, Sendable {
    public var version = 1
    public private(set) var calendars = [
        CalendarLayer(id: 1, name: "General", color: .blue),
        CalendarLayer(id: 2, name: "Work", color: .teal),
        CalendarLayer(id: 3, name: "School", color: .amber)
    ]
    public private(set) var events: [CalendarEvent] = []
    public private(set) var rules: [RecurringRule] = []
    private var nextId = 4
    public var timer = PomodoroSession()
    public var timerDay: Day?

    public init() {}

    // MARK: Events

    /// Adds the event, or replaces the one with the same uid.
    public mutating func save(_ event: CalendarEvent) {
        if let i = events.firstIndex(where: { $0.uid == event.uid }) {
            events[i] = event
        } else {
            events.append(event)
        }
    }

    public mutating func save(_ rule: RecurringRule) {
        if rule.id > 0, let i = rules.firstIndex(where: { $0.id == rule.id }) {
            rules[i] = rule
        } else {
            var added = rule
            added.id = takeId()
            rules.append(added)
        }
    }

    public mutating func deleteEvent(uid: String) { events.removeAll { $0.uid == uid } }
    public mutating func deleteRule(id: Int) { rules.removeAll { $0.id == id } }
    public func rule(id: Int) -> RecurringRule? { rules.first { $0.id == id } }

    /// Visible events touching any day from `from` through `to`, earliest first.
    public func visibleEvents(from: Day, to: Day) -> [CalendarEvent] {
        let shown = Set(calendars.filter(\.visible).map(\.id))
        let start = LocalStamp(from), end = LocalStamp(to + 1)
        let single = events.filter { $0.start < end && $0.end > start }
        let repeated = rules.flatMap { $0.expand(from: from, to: to) }
        return (single + repeated)
            .filter { shown.contains($0.calendarId) }
            .sorted { ($0.start, $0.end, $0.title, $0.uid) < ($1.start, $1.end, $1.title, $1.uid) }
    }

    /// The event's own color, or its calendar's.
    public func color(of event: CalendarEvent) -> EventColor {
        if event.color != .calendarDefault { return event.color }
        return calendars.first { $0.id == event.calendarId }?.color ?? .slate
    }

    // MARK: Adding from text and files

    public mutating func add(_ parsed: ParseResult, calendarId: Int, color: EventColor = .calendarDefault) {
        for var event in parsed.events {
            event.calendarId = calendarId
            event.color = color
            save(event)
        }
        for var rule in parsed.rules {
            rule.calendarId = calendarId
            rule.color = color
            save(rule)
        }
    }

    /// Recolors the event, or its whole series if it repeats.
    public mutating func setColor(_ color: EventColor, of event: CalendarEvent) {
        if let i = rules.firstIndex(where: { $0.id == event.ruleId }) {
            rules[i].color = color
        } else if let i = events.firstIndex(where: { $0.uid == event.uid }) {
            events[i].color = color
        }
    }

    /// Returns how many events and repeating events were added or updated.
    /// Importing the same file twice does not duplicate anything.
    @discardableResult
    public mutating func importIcs(_ parsed: IcsParseResult, calendarId: Int) -> Int {
        for var event in parsed.events {
            event.calendarId = calendarId
            save(event)
        }
        var added = parsed.events.count
        for var rule in parsed.rules {
            rule.calendarId = calendarId
            let exists = rules.contains { old in
                rule.id = old.id
                return old == rule
            }
            if exists { continue }
            rule.id = 0
            save(rule)
            added += 1
        }
        return added
    }

    // MARK: Calendars

    public mutating func addCalendar(name: String, color: EventColor) {
        calendars.append(CalendarLayer(id: takeId(), name: name, color: color))
    }

    public mutating func update(_ calendar: CalendarLayer) {
        if let i = calendars.firstIndex(where: { $0.id == calendar.id }) { calendars[i] = calendar }
    }

    /// Moves the calendar's events to the first remaining calendar. The last calendar cannot be deleted.
    public mutating func deleteCalendar(id: Int) {
        guard let fallback = calendars.first(where: { $0.id != id })?.id else { return }
        for i in events.indices where events[i].calendarId == id { events[i].calendarId = fallback }
        for i in rules.indices where rules[i].calendarId == id { rules[i].calendarId = fallback }
        calendars.removeAll { $0.id == id }
    }

    private mutating func takeId() -> Int {
        defer { nextId += 1 }
        return nextId
    }
}

/// One JSON file. Saves replace the file in a single step, so a crash cannot leave half of it.
public struct CalendarStore: Sendable {
    public let file: URL

    public init(file: URL) { self.file = file }

    public enum Loaded: Sendable {
        case new
        case data(CalendarData)
        /// The file could not be read and was moved to this place, untouched.
        case damaged(URL)
    }

    public func load() throws -> Loaded {
        guard FileManager.default.fileExists(atPath: file.path) else { return .new }
        let bytes = try Data(contentsOf: file)
        if let data = try? JSONDecoder().decode(CalendarData.self, from: bytes), data.version == 1 {
            return .data(data)
        }
        let stamp = Int(Date().timeIntervalSince1970 * 1000)
        let aside = file.deletingPathExtension().appendingPathExtension("damaged-\(stamp).json")
        try FileManager.default.moveItem(at: file, to: aside)
        return .damaged(aside)
    }

    public func save(_ data: CalendarData) throws {
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(data).write(to: file, options: .atomic)
    }
}
