import Foundation

struct TimeRangeParser {
    private static let range = Pattern(
        #"(?<![\d.])(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s*(?:-|–|to)\s*(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b"#)
    private static let atFor = Pattern(
        #"(?:at|from)?\s*(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s+for\s+(\d+(?:\.\d+)?)\s*(hours?|hrs?|hr|minutes?|mins?|min|h|m)\b"#)
    private static let sleep = Pattern(#"(?:at|by|around)?\s*(midnight|\d{1,2}(?::\d{2})?\s*(?:am|pm)?)"#)
    private static let clock = Pattern(#"^(\d{1,2})(?::(\d{2}))?\s*(am|pm)?$"#)

    func timeRange(_ text: String) -> (start: ClockTime, end: ClockTime)? {
        if let m = Self.atFor.first(in: text),
           let start = clockTime(number(m[1]), number(m[2]), m[3], sleeping: false),
           let amount = Double(m[4]!) {
            let minutes = wholeMinutes(amount, unit: m[5]!)
            if minutes > 0 { return (start, start.adding(minutes: minutes)) }
        }
        guard let m = Self.range.first(in: text) else { return nil }
        return resolve(number(m[1]), number(m[2]), m[3], number(m[4]), number(m[5]), m[6])
    }

    func sleepTime(_ text: String) -> ClockTime? {
        var last: ClockTime?
        for match in Self.sleep.all(in: text) {
            let token = match[1]!.trimmed
            if token == "midnight" {
                last = ClockTime(0, 0)
            } else if let p = Self.clock.first(in: token),
                      let time = clockTime(number(p[1]), number(p[2]), p[3], sleeping: true) {
                last = time
            }
        }
        return last
    }

    func wholeMinutes(_ amount: Double, unit: String) -> Int {
        // Capped so an absurd number typed on the phone cannot overflow.
        Int(min((unit.hasPrefix("h") ? amount * 60 : amount) + 0.5, 1_000_000_000).rounded(.down))
    }

    private func resolve(_ h1: Int, _ m1: Int, _ mer1: String?,
                         _ h2: Int, _ m2: Int, _ mer2: String?) -> (start: ClockTime, end: ClockTime)? {
        guard m1 <= 59, m2 <= 59, h1 <= 23, h2 <= 23 else { return nil }
        var start = mer1.map { hour24(h1, $0) } ?? h1
        var end = mer2.map { hour24(h2, $0) } ?? h2

        // Works out am/pm for shorthand like 7-6pm or 9-5.
        if mer1 == nil, h1 <= 12 {
            if mer2 == "pm" {
                if h1 > h2 % 12 && h1 != 12 {
                    start = h1
                } else {
                    start = h1 < 12 ? h1 + 12 : 12
                }
            } else if mer2 == "am" {
                if h1 == 12 {
                    start = 0
                } else if h1 > h2 {
                    start = h1 + 12
                }
            } else if h2 <= 12, h1 > h2, h2 <= 11 {
                end = h2 + 12
            }
        }
        guard (0...23).contains(start), (0...23).contains(end) else { return nil }
        return (ClockTime(start, m1), ClockTime(end, m2))
    }

    private func clockTime(_ hour: Int, _ minute: Int, _ meridiem: String?, sleeping: Bool) -> ClockTime? {
        guard minute <= 59, hour <= 23 else { return nil }
        if let meridiem {
            let resolved = hour24(hour, meridiem)
            return resolved < 0 ? nil : ClockTime(resolved, minute)
        }
        if sleeping {
            if hour == 12 { return ClockTime(0, minute) }
            if (8...11).contains(hour) { return ClockTime(hour + 12, minute) }
        }
        return ClockTime(hour, minute)
    }

    private func hour24(_ hour: Int, _ meridiem: String) -> Int {
        guard (1...12).contains(hour) else { return -1 }
        return hour % 12 + (meridiem == "am" ? 0 : 12)
    }

    private func number(_ digits: String?) -> Int { digits.flatMap { Int($0) } ?? 0 }
}
