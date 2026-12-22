import Foundation

/// What a typed sentence means, before anything is saved.
public struct ParseResult: Sendable {
    public var events: [CalendarEvent] = []
    public var rules: [RecurringRule] = []
    /// Goals and sleep times are understood but not supported on the phone yet.
    public var goals: [String] = []
    public var sleepTime: ClockTime?
    public var warnings: [String] = []

    public var isEmpty: Bool { events.isEmpty && rules.isEmpty }
}

public struct RuleParser: Sendable {
    private static let splitAnd = Pattern(
        #"\s+and\s+(?=(?:i\s|i'm\s|im\s|sleep\b|bed\b|busy\b|work\s+(?:mon|tue|wed|thu|fri|sat|sun|weekdays|weekends|daily|every|\d)|shift\b|meeting\b|class\b|lecture\b))"#)

    private let dayParser = DayParser()
    private let timeParser = TimeRangeParser()

    public init() {}

    public func parse(_ input: String, reference: Day) -> ParseResult {
        var result = ParseResult()
        guard !input.trimmed.isEmpty else {
            result.warnings.append("Please enter a schedule sentence.")
            return result
        }
        for clause in clauses(input) {
            let lower = clause.lowercased().trimmed
            if lower.isEmpty { continue }
            if lower.containsAny("sleep", "bedtime", "go to bed", "bed at") {
                if let time = timeParser.sleepTime(lower) {
                    result.sleepTime = time
                } else {
                    result.warnings.append("Could not understand sleep time in: \(clause)")
                }
            } else if let range = timeParser.timeRange(lower) {
                addTimed(lower, range.start, range.end, reference, &result)
            } else {
                let found = goalTitles(lower)
                result.goals += found
                if found.isEmpty { result.warnings.append("Unrecognized phrase: \(clause)") }
            }
        }
        return result
    }

    private func clauses(_ input: String) -> [String] {
        input.split(whereSeparator: { ",;.".contains($0) }).flatMap { part in
            Self.splitAnd.split(String(part).trimmed).compactMap { piece -> String? in
                var clean = piece.trimmed
                if clean.hasPrefix("and ") { clean = String(clean.dropFirst(4)).trimmed }
                return clean.isEmpty ? nil : clean
            }
        }
    }

    private func addTimed(_ lower: String, _ start: ClockTime, _ end: ClockTime,
                          _ reference: Day, _ result: inout ParseResult) {
        let category = detectCategory(lower)
        let title = defaultTitle(category, lower)
        let days = dayParser.recurringDays(lower)
        if !days.isEmpty && !dayParser.mentionsSingleWeekdayOnly(lower) {
            result.rules.append(RecurringRule(title: title, days: days, startTime: start, endTime: end, category: category))
            return
        }
        let day = dayParser.explicitDate(lower, reference: reference) ?? reference
        result.events.append(CalendarEvent(title: title, start: LocalStamp(day, start),
                                           end: LocalStamp(end > start ? day : day + 1, end), category: category))
    }

    private func goalTitles(_ lower: String) -> [String] {
        var titles: [String] = []
        if mentionsWorkout(lower) { titles.append("Workout") }
        if lower.contains("study") { titles.append("Study") }
        return titles
    }

    private func mentionsWorkout(_ lower: String) -> Bool {
        lower.containsAny("work out", "workout", "gym", "exercise")
    }

    private func detectCategory(_ lower: String) -> EventCategory {
        if mentionsWorkout(lower) { return .workout }
        if lower.contains("study") { return .study }
        if lower.containsAny("work", "shift", "job") { return .work }
        if lower.containsAny("busy", "meeting", "appointment", "class", "lecture") { return .busy }
        return .general
    }

    private func defaultTitle(_ category: EventCategory, _ lower: String) -> String {
        switch category {
        case .work: return lower.contains("night shift") ? "Night Shift" : "Work"
        case .busy:
            for word in ["meeting", "class", "lecture", "appointment"] where lower.contains(word) {
                return word.capitalized
            }
            return "Busy"
        case .workout: return "Workout"
        case .study: return "Study"
        default: return "Event"
        }
    }
}
