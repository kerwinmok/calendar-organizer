import Foundation

public struct IcsExporter {
    public init() {}

    public func export(events: [CalendarEvent], rules: [RecurringRule], today: Day) -> String {
        var lines = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Calendar Organizer//EN", "CALSCALE:GREGORIAN"]
        for event in events {
            lines += ["BEGIN:VEVENT", "UID:" + event.uid, "SUMMARY:" + escape(event.title),
                      "DTSTART:" + event.start.basic, "DTEND:" + event.end.basic]
            if !event.notes.trimmed.isEmpty { lines.append("DESCRIPTION:" + escape(event.notes)) }
            lines += ["CATEGORIES:" + event.category.rawValue, "END:VEVENT"]
        }
        for rule in rules {
            lines += ruleLines(rule, today: today)
        }
        lines.append("END:VCALENDAR")
        return lines.map(fold).joined()
    }

    private func ruleLines(_ rule: RecurringRule, today: Day) -> [String] {
        let days = rule.sortedDays
        guard let first = days.first else { return [] }
        let anchor = (rule.startDate ?? today).nextOrSame(first)
        let end = LocalStamp(rule.endTime > rule.startTime ? anchor : anchor + 1, rule.endTime)
        let codes = days.map { ["MO", "TU", "WE", "TH", "FR", "SA", "SU"][$0.rawValue - 1] }
        var rrule = "RRULE:FREQ=WEEKLY;BYDAY=" + codes.joined(separator: ",")
        if let endDate = rule.endDate { rrule += ";UNTIL=" + endDate.basic }

        var lines = ["BEGIN:VEVENT", "UID:rule-\(rule.id)@calendar-organizer", "SUMMARY:" + escape(rule.title),
                     "DTSTART:" + LocalStamp(anchor, rule.startTime).basic, "DTEND:" + end.basic]
        if !rule.notes.trimmed.isEmpty { lines.append("DESCRIPTION:" + escape(rule.notes)) }
        return lines + [rrule, "CATEGORIES:" + rule.category.rawValue, "END:VEVENT"]
    }

    private func escape(_ text: String) -> String {
        text.replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: ";", with: "\\;")
            .replacingOccurrences(of: ",", with: "\\,")
            .replacingOccurrences(of: "\r\n", with: "\\n")
            .replacingOccurrences(of: "\n", with: "\\n")
            .replacingOccurrences(of: "\r", with: "\\n")
    }

    /// Wraps lines over 75 characters, without cutting an emoji in half.
    private func fold(_ line: String) -> String {
        var out = ""
        var width = 0
        for c in line {
            let size = c.utf16.count
            if width + size > 75, width > 1 {
                out += "\r\n "
                width = 1
            }
            out.append(c)
            width += size
        }
        return out + "\r\n"
    }
}
