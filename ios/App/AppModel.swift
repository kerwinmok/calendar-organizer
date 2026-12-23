import CalendarCore
import Foundation
import Observation
import SwiftUI

/// Holds the saved data and writes it only when something changes.
@MainActor @Observable
final class AppModel {
    private(set) var data = CalendarData()
    var message: String?

    @ObservationIgnored private let store: CalendarStore
    @ObservationIgnored private let alerts = PhaseAlerts()
    @ObservationIgnored private var canSave = true
    @ObservationIgnored private var phaseEnd: Task<Void, Never>?

    init(store: CalendarStore) {
        self.store = store
        do {
            switch try store.load() {
            case .new: break
            case .data(let saved): data = saved
            case .damaged(let copy):
                message = "Your saved calendar could not be read, so the app started empty. "
                    + "The old file was kept as \(copy.lastPathComponent)."
            }
        } catch {
            // Saving now could replace a calendar that is only temporarily unreadable.
            canSave = false
            message = "Your calendar could not be opened. Close the app and try again. Changes will not be saved."
        }
    }

    static func launch() -> AppModel {
        #if DEBUG
        if let testing = SampleData.modelForTests() { return testing }
        #endif
        let folder = URL.applicationSupportDirectory
        return AppModel(store: CalendarStore(file: folder.appending(path: "calendar.json")))
    }

    func change(_ edit: (inout CalendarData) -> Void) {
        edit(&data)
        guard canSave else { return }
        do {
            try store.save(data)
        } catch {
            message = "Your last change could not be saved: \(error.localizedDescription)"
        }
    }

    func calendarColor(_ id: Int) -> Color {
        (data.calendars.first { $0.id == id }?.color ?? .slate).color
    }

    // MARK: Timer

    func startTimer() {
        change { $0.timer.start(now: .now) }
        watchTimer()
        let timer = data.timer
        Task { await alerts.schedule(timer) }
    }

    func pauseTimer() { stopTimer { $0.pause(now: .now) } }
    func resetTimer() { stopTimer { $0.reset() } }
    func skipPhase() { stopTimer { $0.skip() } }
    func selectPhase(_ phase: PomodoroPhase) { stopTimer { $0.select(phase) } }

    func applyTimerSettings(_ edit: (inout PomodoroSettings) -> Void) {
        var settings = data.timer.settings
        edit(&settings)
        guard settings != data.timer.settings else { return }
        let soundChanged = settings.soundOn != data.timer.settings.soundOn
        change { $0.timer.apply(settings) }
        let timer = data.timer
        if soundChanged, timer.state == .running { Task { await alerts.schedule(timer) } }
    }

    func becameActive() {
        let today = Day.today
        if data.timerDay != today {
            // A session that ended yesterday still finishes first, then the daily count starts over.
            change {
                $0.timer.tick(now: .now)
                if $0.timerDay != nil { $0.timer.clearCompleted() }
                $0.timerDay = today
            }
        }
        watchTimer()
    }

    func stopWatchingTimer() { phaseEnd?.cancel() }

    private func stopTimer(_ edit: (inout PomodoroSession) -> Void) {
        phaseEnd?.cancel()
        alerts.cancel()
        change { edit(&$0.timer) }
    }

    /// Sleeps until the phase ends. Only used while the app is open; otherwise the notification covers it.
    private func watchTimer() {
        phaseEnd?.cancel()
        guard data.timer.state == .running, let end = data.timer.endDate else { return }
        phaseEnd = Task { [weak self] in
            let wait = end.timeIntervalSinceNow
            if wait > 0 { try? await Task.sleep(for: .seconds(wait)) }
            guard !Task.isCancelled, let self else { return }
            if data.timer.endDate.map({ $0 <= .now }) == true {
                change { $0.timer.tick(now: .now) }
            } else {
                watchTimer()
            }
        }
    }
}
