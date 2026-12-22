import Foundation

public enum PomodoroPhase: String, Codable, CaseIterable, Sendable {
    case focus = "FOCUS", shortBreak = "SHORT_BREAK", longBreak = "LONG_BREAK"

    public var label: String {
        switch self {
        case .focus: return "Focus"
        case .shortBreak: return "Short break"
        case .longBreak: return "Long break"
        }
    }

    public var isBreak: Bool { self != .focus }
}

/// Phase lengths, rounds per cycle and sound choice. Out-of-range values are clamped.
public struct PomodoroSettings: Hashable, Codable, Sendable {
    public private(set) var seconds: [String: Int]
    public private(set) var rounds: Int
    public var soundOn: Bool

    public static let defaults = PomodoroSettings(focus: 25 * 60, shortBreak: 5 * 60, longBreak: 15 * 60, rounds: 4)

    public init(focus: Int, shortBreak: Int, longBreak: Int, rounds: Int, soundOn: Bool = true) {
        seconds = [:]
        self.rounds = 1
        self.soundOn = soundOn
        set(.focus, seconds: focus)
        set(.shortBreak, seconds: shortBreak)
        set(.longBreak, seconds: longBreak)
        set(rounds: rounds)
    }

    public func seconds(for phase: PomodoroPhase) -> Int { seconds[phase.rawValue] ?? 25 * 60 }

    public mutating func set(_ phase: PomodoroPhase, seconds value: Int) {
        seconds[phase.rawValue] = min(max(value, 1), Durations.maxSeconds)
    }

    public mutating func set(rounds value: Int) { rounds = min(max(value, 1), 12) }
}

/// Pomodoro cycle built on a saved end time, so nothing has to run while the app is closed.
/// When a phase runs out the next one is loaded but not started.
public struct PomodoroSession: Codable, Hashable, Sendable {
    public enum State: String, Codable, Sendable { case idle, running, paused }

    public private(set) var settings: PomodoroSettings
    public private(set) var phase: PomodoroPhase = .focus
    public private(set) var round = 1
    public private(set) var completedFocusCount = 0
    public private(set) var nextPhaseReady = false
    public private(set) var state: State = .idle
    public private(set) var duration: Double
    public private(set) var endDate: Date?
    private var pausedRemaining: Double

    public init(settings: PomodoroSettings = .defaults) {
        self.settings = settings
        duration = Double(settings.seconds(for: .focus))
        pausedRemaining = duration
    }

    public mutating func start(now: Date) {
        guard state != .running else { return }
        nextPhaseReady = false
        endDate = now.addingTimeInterval(pausedRemaining)
        state = .running
    }

    /// True if the phase had already run out, so the session moved on instead of pausing.
    @discardableResult
    public mutating func pause(now: Date) -> Bool {
        guard state == .running else { return false }
        if tick(now: now) { return true }
        pausedRemaining = remaining(now: now)
        endDate = nil
        state = .paused
        return false
    }

    /// True only on the call that finishes the current phase.
    @discardableResult
    public mutating func tick(now: Date) -> Bool {
        guard state == .running, let endDate, now >= endDate else { return false }
        if phase == .focus { completedFocusCount += 1 }
        advance()
        nextPhaseReady = true
        return true
    }

    public mutating func reset() { load(phase) }
    public mutating func skip() { advance() }
    public mutating func select(_ phase: PomodoroPhase) { load(phase) }
    public mutating func clearCompleted() { completedFocusCount = 0 }

    /// A new length applies now if the current phase has not started, otherwise the next time it loads.
    public mutating func apply(_ newSettings: PomodoroSettings) {
        settings = newSettings
        round = min(round, newSettings.rounds)
        if state == .idle {
            duration = Double(newSettings.seconds(for: phase))
            pausedRemaining = duration
        }
    }

    public func remaining(now: Date) -> Double {
        guard state == .running, let endDate else { return pausedRemaining }
        // Capped so moving the phone's clock back cannot show more than the full phase.
        return min(max(endDate.timeIntervalSince(now), 0), duration)
    }

    public func wholeSeconds(now: Date) -> Int { Int(remaining(now: now).rounded(.up)) }
    public func progress(now: Date) -> Double { duration > 0 ? 1 - remaining(now: now) / duration : 0 }

    private mutating func advance() {
        let lastRound = round >= settings.rounds
        if phase == .focus {
            load(lastRound ? .longBreak : .shortBreak)
            return
        }
        round = phase == .longBreak || lastRound ? 1 : round + 1
        load(.focus)
    }

    private mutating func load(_ newPhase: PomodoroPhase) {
        phase = newPhase
        nextPhaseReady = false
        state = .idle
        endDate = nil
        duration = Double(settings.seconds(for: newPhase))
        pausedRemaining = duration
    }
}

public enum Durations {
    public static let maxSeconds = 12 * 3600

    private static let plain = Pattern(#"^(\d+)$"#)
    private static let hms = Pattern(#"^(\d{1,2}):(\d{1,2}):(\d{1,2})$"#)
    private static let ms = Pattern(#"^(\d{1,3}):(\d{1,2})$"#)
    private static let units = Pattern(
        #"^(?:(\d+)\s*(?:h|hr|hrs|hour|hours))?\s*(?:(\d+)\s*(?:m|min|mins|minute|minutes))?\s*(?:(\d+)\s*(?:s|sec|secs|second|seconds))?$"#)

    /// Accepts 25, 15m, 1h 30m and 05:30. Nil if it is not a length from 1 second to 12 hours.
    public static func parse(_ raw: String) -> Int? {
        let text = raw.trimmed.lowercased()
        if text.isEmpty { return nil }
        // An unreadably large number becomes one over the limit, so it is rejected below.
        func n(_ s: String?) -> Int { s.map { min(Int($0) ?? .max, maxSeconds + 1) } ?? 0 }
        var total = 0
        if let m = plain.first(in: text) {
            total = n(m[1]) * 60
        } else if let m = hms.first(in: text) {
            guard n(m[2]) < 60, n(m[3]) < 60 else { return nil }
            total = n(m[1]) * 3600 + n(m[2]) * 60 + n(m[3])
        } else if let m = ms.first(in: text) {
            guard n(m[2]) < 60 else { return nil }
            total = n(m[1]) * 60 + n(m[2])
        } else if let m = units.first(in: text) {
            total = n(m[1]) * 3600 + n(m[2]) * 60 + n(m[3])
        } else {
            return nil
        }
        return (1...maxSeconds).contains(total) ? total : nil
    }

    /// 25:00, or 1:05:00 from an hour up.
    public static func clock(_ seconds: Int) -> String {
        let s = max(0, seconds)
        return s >= 3600
            ? String(format: "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60)
            : String(format: "%02d:%02d", s / 60, s % 60)
    }

    /// 25 min, 1h 30m, 45 sec
    public static func short(_ seconds: Int) -> String {
        if seconds < 60 { return "\(seconds) sec" }
        if seconds < 3600, seconds % 60 == 0 { return "\(seconds / 60) min" }
        let parts = [(seconds / 3600, "h"), (seconds % 3600 / 60, "m"), (seconds % 60, "s")]
        return parts.filter { $0.0 > 0 }.map { "\($0.0)\($0.1)" }.joined(separator: " ")
    }
}
