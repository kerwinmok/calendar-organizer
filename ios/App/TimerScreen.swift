import CalendarCore
import SwiftUI

struct TimerScreen: View {
    @Environment(AppModel.self) private var model
    let isShown: Bool

    private var timer: PomodoroSession { model.data.timer }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    Picker("Phase", selection: Binding(get: { timer.phase }, set: { model.selectPhase($0) })) {
                        ForEach(PomodoroPhase.allCases, id: \.self) { Text($0.label) }
                    }
                    .pickerStyle(.segmented)
                    dial
                    controls
                    HStack {
                        Text("Round \(timer.round) of \(timer.settings.rounds)")
                        Spacer()
                        Text("\(timer.completedFocusCount) session\(timer.completedFocusCount == 1 ? "" : "s") today")
                    }
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    TimerSettingsCard()
                }
                .padding()
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("Timer")
        }
        .sensoryFeedback(.success, trigger: timer.nextPhaseReady) { _, ready in ready }
    }

    /// Ticks only while running and on screen.
    @ViewBuilder
    private var dial: some View {
        if isShown && timer.state == .running {
            TimelineView(.periodic(from: .now, by: 0.5)) { context in face(at: context.date) }
        } else {
            face(at: .now)
        }
    }

    private func face(at now: Date) -> some View {
        ZStack {
            Circle().stroke(Color(.tertiarySystemFill), lineWidth: 12)
            Circle()
                .trim(from: 0, to: 1 - timer.progress(now: now))
                .stroke(tint, style: StrokeStyle(lineWidth: 12, lineCap: .round))
                .rotationEffect(.degrees(-90))
                .animation(.linear(duration: 0.5), value: timer.wholeSeconds(now: now))
            VStack(spacing: 4) {
                Text(Durations.clock(timer.wholeSeconds(now: now)))
                    .font(.system(size: 60, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .accessibilityIdentifier("timeLeft")
                Text(status)
                    .foregroundStyle(timer.nextPhaseReady ? tint : .secondary)
                    .accessibilityIdentifier("timerStatus")
            }
            .padding(28)
        }
        .frame(width: 260, height: 260)
        .padding(.vertical, 8)
    }

    private var controls: some View {
        HStack(spacing: 12) {
            Button("Reset") { model.resetTimer() }.buttonStyle(.bordered)
            Button {
                if timer.state == .running { model.pauseTimer() } else { model.startTimer() }
            } label: {
                Text(startLabel).frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .accessibilityIdentifier("startButton")
            Button("Skip") { model.skipPhase() }.buttonStyle(.bordered)
        }
        .controlSize(.large)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private var tint: Color { timer.phase.isBreak ? .green : .accentColor }

    private var startLabel: String {
        switch timer.state {
        case .running: return "Pause"
        case .paused: return "Resume"
        case .idle: return "Start"
        }
    }

    private var status: String {
        if timer.nextPhaseReady { return timer.phase.isBreak ? "Break ready" : "Focus ready" }
        switch timer.state {
        case .running: return "Running"
        case .paused: return "Paused"
        case .idle: return "Ready"
        }
    }
}

private struct TimerSettingsCard: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let settings = model.data.timer.settings
        VStack(spacing: 0) {
            ForEach(PomodoroPhase.allCases, id: \.self) { phase in
                LengthRow(phase: phase, seconds: settings.seconds(for: phase))
                Divider()
            }
            Stepper("Rounds before long break: \(settings.rounds)",
                    value: Binding(get: { settings.rounds },
                                   set: { new in model.applyTimerSettings { $0.set(rounds: new) } }), in: 1...12)
                .padding(.vertical, 8)
            Divider()
            Toggle("Sound", isOn: Binding(get: { settings.soundOn },
                                          set: { new in model.applyTimerSettings { $0.soundOn = new } }))
                .padding(.vertical, 8)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 6)
        .background(Color(.secondarySystemBackground), in: .rect(cornerRadius: 18))
    }
}

/// Accepts 25, 15m, 1h 30m or 05:30. Anything else is explained and changes nothing.
private struct LengthRow: View {
    @Environment(AppModel.self) private var model
    let phase: PomodoroPhase
    let seconds: Int
    @State private var text = ""
    @State private var invalid = false
    @FocusState private var editing: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(phase.label)
                TextField("Length", text: $text)
                    .multilineTextAlignment(.trailing)
                    .keyboardType(.numbersAndPunctuation)
                    .submitLabel(.done)
                    .autocorrectionDisabled()
                    .focused($editing)
                    .accessibilityLabel("\(phase.label) length")
                    .accessibilityIdentifier("length-\(phase.rawValue)")
            }
            .frame(minHeight: 44)
            if invalid {
                Text("Use a length like 25, 1h 30m or 05:30, up to 12 hours.")
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .padding(.bottom, 8)
            }
        }
        .onAppear { text = Durations.short(seconds) }
        .onChange(of: seconds) { _, new in text = Durations.short(new) }
        .onChange(of: editing) { _, now in if !now { commit() } }
    }

    private func commit() {
        guard let length = Durations.parse(text) else {
            invalid = true
            return
        }
        invalid = false
        // Unchanged text such as "25 min" parses back to the same length.
        model.applyTimerSettings { $0.set(phase, seconds: length) }
        text = Durations.short(length)
    }
}
