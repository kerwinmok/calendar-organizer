import Foundation

/// Monday = 1 ... Sunday = 7, the same numbering as the desktop app.
public enum Weekday: Int, Codable, CaseIterable, Comparable, Sendable {
    case monday = 1, tuesday, wednesday, thursday, friday, saturday, sunday

    public static func < (a: Weekday, b: Weekday) -> Bool { a.rawValue < b.rawValue }

    public var next: Weekday { Weekday(rawValue: rawValue % 7 + 1)! }
    public var shortName: String { ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"][rawValue - 1] }
}

/// A calendar date with no time zone, stored as days since 1970-01-01.
public struct Day: Hashable, Comparable, Codable, Sendable {
    public var number: Int

    public init(number: Int) { self.number = number }

    public init(_ year: Int, _ month: Int, _ day: Int) {
        let y = month <= 2 ? year - 1 : year
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let doy = (153 * (month + (month > 2 ? -3 : 9)) + 2) / 5 + day - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        number = era * 146_097 + doe - 719_468
    }

    public var ymd: (year: Int, month: Int, day: Int) {
        let z = number + 719_468
        let era = (z >= 0 ? z : z - 146_096) / 146_097
        let doe = z - era * 146_097
        let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let month = mp < 10 ? mp + 3 : mp - 9
        return (yoe + era * 400 + (month <= 2 ? 1 : 0), month, doy - (153 * mp + 2) / 5 + 1)
    }

    public var weekday: Weekday {
        let mod = (number + 3) % 7
        return Weekday(rawValue: (mod + 7) % 7 + 1)!
    }

    public var weekStart: Day { self + (1 - weekday.rawValue) }

    public func nextOrSame(_ target: Weekday) -> Day {
        self + (target.rawValue - weekday.rawValue + 7) % 7
    }

    /// yyyyMMdd
    public var basic: String {
        let p = ymd
        return String(format: "%04d%02d%02d", p.year, p.month, p.day)
    }

    public var iso: String {
        let p = ymd
        return String(format: "%04d-%02d-%02d", p.year, p.month, p.day)
    }

    public static func + (day: Day, days: Int) -> Day { Day(number: day.number + days) }
    public static func < (a: Day, b: Day) -> Bool { a.number < b.number }

    public init(from decoder: Decoder) throws { number = try decoder.singleValueContainer().decode(Int.self) }
    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(number)
    }
}

/// A time of day in whole seconds after midnight.
public struct ClockTime: Hashable, Comparable, Codable, Sendable {
    public var seconds: Int

    public init(seconds: Int) { self.seconds = seconds }
    public init(_ hour: Int, _ minute: Int, _ second: Int = 0) { seconds = hour * 3600 + minute * 60 + second }

    public var hour: Int { seconds / 3600 }
    public var minute: Int { seconds % 3600 / 60 }

    /// Wraps past midnight.
    public func adding(minutes: Int) -> ClockTime {
        let total = (seconds + minutes * 60) % 86_400
        return ClockTime(seconds: total < 0 ? total + 86_400 : total)
    }

    public var hhmm: String { String(format: "%02d:%02d", hour, minute) }

    public static func < (a: ClockTime, b: ClockTime) -> Bool { a.seconds < b.seconds }

    public init(from decoder: Decoder) throws { seconds = try decoder.singleValueContainer().decode(Int.self) }
    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(seconds)
    }
}

/// A wall-clock date and time with no time zone, so events never shift when the phone travels.
public struct LocalStamp: Hashable, Comparable, Codable, Sendable {
    public var seconds: Int

    public init(seconds: Int) { self.seconds = seconds }
    public init(_ day: Day, _ time: ClockTime = ClockTime(seconds: 0)) { seconds = day.number * 86_400 + time.seconds }

    public var day: Day { Day(number: Int((Double(seconds) / 86_400).rounded(.down))) }
    public var time: ClockTime { ClockTime(seconds: seconds - day.number * 86_400) }

    public func adding(seconds extra: Int) -> LocalStamp { LocalStamp(seconds: seconds + extra) }

    /// yyyyMMdd'T'HHmmss
    public var basic: String {
        let t = time
        return day.basic + String(format: "T%02d%02d%02d", t.hour, t.minute, t.seconds % 60)
    }

    public static func < (a: LocalStamp, b: LocalStamp) -> Bool { a.seconds < b.seconds }

    public init(date: Date, in zone: TimeZone) {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let c = calendar.dateComponents([.year, .month, .day, .hour, .minute, .second], from: date)
        self.init(Day(c.year!, c.month!, c.day!), ClockTime(c.hour!, c.minute!, c.second!))
    }

    public func date(in zone: TimeZone) -> Date {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let p = day.ymd
        let t = time
        let parts = DateComponents(year: p.year, month: p.month, day: p.day,
                                   hour: t.hour, minute: t.minute, second: t.seconds % 60)
        return calendar.date(from: parts) ?? Date(timeIntervalSince1970: TimeInterval(seconds))
    }

    public init(from decoder: Decoder) throws { seconds = try decoder.singleValueContainer().decode(Int.self) }
    public func encode(to encoder: Encoder) throws {
        var c = encoder.singleValueContainer()
        try c.encode(seconds)
    }
}
