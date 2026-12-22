import CalendarCore
import UserNotifications

/// One local notification for the end of the running phase. iOS delivers it even if the app is closed.
@MainActor
final class PhaseAlerts: NSObject, UNUserNotificationCenterDelegate {
    private let id = "phase-end"
    private var latest = 0

    override init() {
        super.init()
        UNUserNotificationCenter.current().delegate = self
    }

    func schedule(_ timer: PomodoroSession) async {
        latest += 1
        let request = latest
        let center = UNUserNotificationCenter.current()
        guard (try? await center.requestAuthorization(options: [.alert, .sound])) == true,
              // Paused or restarted while the permission question was open.
              request == latest,
              let wait = timer.endDate?.timeIntervalSinceNow, wait > 0 else { return }
        let content = UNMutableNotificationContent()
        content.title = timer.phase.isBreak ? "Break is over" : "Focus session done"
        content.body = timer.phase.isBreak ? "Ready to focus again?" : "Time for a break."
        content.sound = timer.settings.soundOn ? .default : nil
        content.interruptionLevel = .active
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: wait, repeats: false)
        try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
        if request != latest { center.removePendingNotificationRequests(withIdentifiers: [id]) }
    }

    func cancel() {
        latest += 1
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [id])
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter,
                                            willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }
}
