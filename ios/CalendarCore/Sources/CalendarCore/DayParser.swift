import Foundation

struct DayParser {
    private static let token = "(?:mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:r|rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?)"
    private static let range = Pattern("\\b(\(token))\\s*(?:-|–|to|through|thru)\\s*(\(token))\\b")
    private static let single = Pattern("\\b(\(token))\\b")
    private static let mwf = Pattern("\\bm\\s*/\\s*w\\s*/\\s*f\\b")
    private static let tuesThurs = Pattern("\\bt\\s*/\\s*th\\b")

    func recurringDays(_ text: String) -> Set<Weekday> {
        var days: Set<Weekday> = []
        if text.contains("weekdays") { days.formUnion([.monday, .tuesday, .wednesday, .thursday, .friday]) }
        if text.contains("weekends") { days.formUnion([.saturday, .sunday]) }
        if text.containsAny("every day", "everyday", "daily") { days.formUnion(Weekday.allCases) }
        if Self.mwf.found(in: text) { days.formUnion([.monday, .wednesday, .friday]) }
        if Self.tuesThurs.found(in: text) { days.formUnion([.tuesday, .thursday]) }
        for match in Self.range.all(in: text) {
            guard let start = day(match[1]), let end = day(match[2]) else { continue }
            var cursor = start
            days.insert(cursor)
            while cursor != end {
                cursor = cursor.next
                days.insert(cursor)
            }
        }
        for match in Self.single.all(in: text) {
            if let day = day(match[1]) { days.insert(day) }
        }
        return days
    }

    func explicitDate(_ text: String, reference: Day) -> Day? {
        if text.contains("tomorrow") { return reference + 1 }
        if text.contains("today") { return reference }
        if text.containsAny(" on ", "this ", "next "), let day = day(Self.single.first(in: text)?[1]) {
            return reference.nextOrSame(day)
        }
        return nil
    }

    func mentionsSingleWeekdayOnly(_ text: String) -> Bool {
        if text.containsAny("every", "weekdays", "weekends", "daily") { return false }
        return text.containsAny("today", "tomorrow", " on ", "this ", "next ")
    }

    private func day(_ word: String?) -> Weekday? {
        guard let word else { return nil }
        return Weekday.allCases.first { word.hasPrefix($0.shortName.lowercased()) }
    }
}
