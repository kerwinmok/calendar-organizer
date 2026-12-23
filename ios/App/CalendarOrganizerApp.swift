import SwiftUI

@main
struct CalendarOrganizerApp: App {
    @State private var model = AppModel.launch()
    @AppStorage("theme") private var theme = Theme.auto
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .theme(theme)
                .onChange(of: scenePhase, initial: true) { _, phase in
                    if phase == .active { model.becameActive() } else { model.stopWatchingTimer() }
                }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var model
    @State private var tab = "calendar"

    var body: some View {
        @Bindable var model = model
        TabView(selection: $tab) {
            Tab("Calendar", systemImage: "calendar", value: "calendar") { CalendarScreen() }
            Tab("Timer", systemImage: "timer", value: "timer") { TimerScreen(isShown: tab == "timer") }
            Tab("Settings", systemImage: "gearshape", value: "settings") { SettingsScreen() }
        }
        .alert("Calendar Organizer", isPresented: Binding(get: { model.message != nil },
                                                          set: { if !$0 { model.message = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(model.message ?? "")
        }
    }
}
