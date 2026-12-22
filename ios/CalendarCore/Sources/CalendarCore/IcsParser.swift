import Foundation

public struct IcsParseResult: Sendable {
    public var events: [CalendarEvent] = []
    public var rules: [RecurringRule] = []
    public var warnings: [String] = []
}

public struct IcsParser {
    private static let windowsZones = [
        "Mountain Standard Time": "America/Denver",
        "Pacific Standard Time": "America/Los_Angeles",
        "Eastern Standard Time": "America/New_York",
        "Central Standard Time": "America/Chicago",
        "UTC": "UTC",
        "GMT Standard Time": "Europe/London"
    ]
    private static let durationPattern = Pattern(
        #"^([-+]?)[Pp](?:([-+]?\d{1,9})[Dd])?(?:[Tt](?:([-+]?\d{1,9})[Hh])?(?:([-+]?\d{1,9})[Mm])?(?:([-+]?\d{1,9})(?:[.,]\d{0,9})?[Ss])?)?$"#)

    private let zone: TimeZone

    public init(zone: TimeZone = .current) { self.zone = zone }

    private struct RawEvent {
        var uid: String?
        var summary: String?
        var description = ""
        var start: String?
        var startZone: String?
        var end: String?
        var endZone: String?
        var duration: String?
        var rrule: String?
    }

    public func parse(_ text: String) -> IcsParseResult {
        var result = IcsParseResult()
        guard !text.trimmed.isEmpty else {
            result.warnings.append("Empty .ics input.")
            return result
        }
        var raw: RawEvent?
        var depth = 0
        for line in unfold(text) {
            let upper = line.trimmed.uppercased()
            if upper == "BEGIN:VEVENT" {
                raw = RawEvent()
                depth = 0
            } else if upper == "END:VEVENT" {
                if let raw { process(raw, &result) }
                raw = nil
                depth = 0
            } else if raw == nil {
                continue
            } else if upper.hasPrefix("BEGIN:") {
                depth += 1
            } else if upper.hasPrefix("END:") {
                depth = max(0, depth - 1)
            } else if depth == 0 {
                read(line, into: &raw!)
            }
        }
        if result.events.isEmpty && result.rules.isEmpty && result.warnings.isEmpty {
            result.warnings.append("No VEVENT blocks found in .ics input.")
        }
        return result
    }

    private func unfold(_ text: String) -> [String] {
        let normal = text.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        var lines: [String] = []
        for line in normal.components(separatedBy: "\n") {
            if !lines.isEmpty, line.hasPrefix(" ") || line.hasPrefix("\t") {
                lines[lines.count - 1] += line.dropFirst()
            } else {
                lines.append(line)
            }
        }
        return lines
    }

    private func read(_ line: String, into raw: inout RawEvent) {
        guard let colon = line.firstIndex(of: ":"), colon != line.startIndex else { return }
        let value = String(line[line.index(after: colon)...])
        let parts = line[..<colon].components(separatedBy: ";")
        var zoneName: String?
        for part in parts.dropFirst() {
            let pair = part.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            if pair.count == 2, String(pair[0]).trimmed.uppercased() == "TZID" { zoneName = String(pair[1]).trimmed }
        }
        switch parts[0].trimmed.uppercased() {
        case "UID": raw.uid = value.trimmed
        case "SUMMARY": raw.summary = unescape(value)
        case "DESCRIPTION": raw.description = unescape(value)
        case "DTSTART":
            raw.start = value.trimmed
            raw.startZone = zoneName
        case "DTEND":
            raw.end = value.trimmed
            raw.endZone = zoneName
        case "DURATION": raw.duration = value.trimmed
        case "RRULE": raw.rrule = value.trimmed
        default: break
        }
    }

    private func process(_ raw: RawEvent, _ result: inout IcsParseResult) {
        var title = raw.summary ?? ""
        if title.trimmed.isEmpty { title = "Imported Event" }
        guard let startText = raw.start, !startText.isEmpty else {
            result.warnings.append("Skipped event without DTSTART: \(title)")
            return
        }
        guard let start = dateTime(startText, raw.startZone) else {
            result.warnings.append("Skipped event with invalid DTSTART '\(startText)': \(title)")
            return
        }
        let end = endTime(raw, start.stamp, start.allDay, title, &result.warnings)
        if let rrule = raw.rrule, !rrule.isEmpty,
           let rule = weeklyRule(title, start.stamp, end, rrule, raw.description, &result.warnings) {
            result.rules.append(rule)
            return
        }
        result.events.append(CalendarEvent(uid: raw.uid, title: title, start: start.stamp, end: end,
                                           category: .imported, source: .imported, notes: raw.description))
    }

    private func endTime(_ raw: RawEvent, _ start: LocalStamp, _ allDay: Bool,
                         _ title: String, _ warnings: inout [String]) -> LocalStamp {
        if let endText = raw.end, !endText.isEmpty {
            if let end = dateTime(endText, raw.endZone), end.stamp > start { return end.stamp }
            warnings.append("Invalid DTEND for '\(title)', using default duration.")
        }
        if let text = raw.duration, !text.isEmpty {
            if let seconds = durationSeconds(text) {
                if seconds > 0 { return start.adding(seconds: seconds) }
            } else {
                warnings.append("Invalid DURATION for '\(title)', using default duration.")
            }
        }
        return start.adding(seconds: allDay ? 86_400 : 3600)
    }

    private func durationSeconds(_ text: String) -> Int? {
        guard let m = Self.durationPattern.first(in: text),
              m[2] != nil || m[3] != nil || m[4] != nil || m[5] != nil else { return nil }
        let n = [m[2], m[3], m[4], m[5]].map { $0.flatMap { Int($0) } ?? 0 }
        let total = n[0] * 86_400 + n[1] * 3600 + n[2] * 60 + n[3]
        return m[1] == "-" ? -total : total
    }

    private func weeklyRule(_ title: String, _ start: LocalStamp, _ end: LocalStamp, _ rrule: String,
                            _ notes: String, _ warnings: inout [String]) -> RecurringRule? {
        var tokens: [String: String] = [:]
        for part in rrule.components(separatedBy: ";") {
            guard let eq = part.firstIndex(of: "="), eq != part.startIndex else { continue }
            tokens[String(part[..<eq]).trimmed.uppercased()] = String(part[part.index(after: eq)...]).trimmed
        }
        guard tokens["FREQ"]?.uppercased() == "WEEKLY" else {
            warnings.append("Unsupported RRULE frequency for '\(title)', imported single occurrence.")
            return nil
        }
        let codes = ["MO", "TU", "WE", "TH", "FR", "SA", "SU"]
        var days = Set((tokens["BYDAY"] ?? "").components(separatedBy: ",").compactMap { code in
            codes.firstIndex(of: String(code.trimmed.uppercased().suffix(2))).flatMap { Weekday(rawValue: $0 + 1) }
        })
        if days.isEmpty { days = [start.day.weekday] }
        let until = tokens["UNTIL"].flatMap { dateTime($0, nil)?.stamp.day }
        return RecurringRule(title: title, days: days, startTime: start.time, endTime: end.time,
                             category: .imported, startDate: start.day, endDate: until, notes: notes)
    }

    private func dateTime(_ text: String, _ zoneName: String?) -> (stamp: LocalStamp, allDay: Bool)? {
        let value = text.trimmed
        if value.count == 16, value.hasSuffix("Z") {
            guard let utc = basicStamp(String(value.dropLast())) else { return nil }
            return (convert(utc, from: TimeZone(identifier: "UTC")!), false)
        }
        if value.count == 15 {
            guard let local = basicStamp(value) else { return nil }
            guard let zoneName, !zoneName.isEmpty else { return (local, false) }
            return (convert(local, from: resolveZone(zoneName)), false)
        }
        if value.count == 8, let day = basicDay(value) { return (LocalStamp(day), true) }
        return nil
    }

    private func convert(_ stamp: LocalStamp, from source: TimeZone) -> LocalStamp {
        LocalStamp(date: stamp.date(in: source), in: zone)
    }

    private func resolveZone(_ name: String) -> TimeZone {
        let clean = name.replacingOccurrences(of: "\"", with: "").trimmed
        return TimeZone(identifier: Self.windowsZones[clean] ?? clean) ?? zone
    }

    private func basicDay(_ text: String) -> Day? {
        guard text.count == 8, text.allSatisfy({ $0.isASCII && $0.isNumber }), let n = Int(text) else { return nil }
        let (year, month, day) = (n / 10_000, n / 100 % 100, n % 100)
        guard year > 0, (1...12).contains(month), (1...31).contains(day) else { return nil }
        // A date like 30 February becomes the last day of that month, as on the desktop.
        let nextMonth = month == 12 ? Day(year + 1, 1, 1) : Day(year, month + 1, 1)
        return min(Day(year, month, day), nextMonth + -1)
    }

    private func basicStamp(_ text: String) -> LocalStamp? {
        let clock = String(text.suffix(6))
        guard text.count == 15, text.dropFirst(8).first == "T", let day = basicDay(String(text.prefix(8))),
              clock.allSatisfy({ $0.isASCII && $0.isNumber }), let n = Int(clock),
              n / 10_000 < 24, n / 100 % 100 < 60, n % 100 < 60 else { return nil }
        return LocalStamp(day, ClockTime(n / 10_000, n / 100 % 100, n % 100))
    }

    private func unescape(_ raw: String) -> String {
        var out = ""
        var escaped = false
        for c in raw {
            if escaped {
                out.append(c == "n" || c == "N" ? "\n" : c)
                escaped = false
            } else if c == "\\" {
                escaped = true
            } else {
                out.append(c)
            }
        }
        return escaped ? out + "\\" : out
    }
}
