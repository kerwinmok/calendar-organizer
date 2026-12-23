import CalendarCore
import SwiftUI

struct CalendarScreen: View {
    enum Mode: String, CaseIterable { case day = "Day", week = "Week" }

    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @AppStorage("calendarMode") private var mode = Mode.day
    @State private var selected = Day.today
    @State private var today = Day.today
    @State private var movingForward = true
    @State private var editing: EventDraft?
    @State private var deleting: EventDraft?
    @State private var sentence = ""
    @State private var reading: Task<Void, Never>?
    @State private var parsed: ParsedSentence?
    @FocusState private var typing: Bool

    private var days: [Day] {
        mode == .day ? [selected] : (0..<7).map { selected.weekStart + $0 }
    }

    var body: some View {
        VStack(spacing: 0) {
            header
            WeekStrip(week: selected.weekStart, selected: mode == .day ? selected : nil, today: today) { day in
                show(day, mode: .day)
            }
            .gesture(swipe(weeks: true))
            Divider()
            TimeGrid(days: days, today: today, transition: transition) { stamp in
                typing = false
                editing = EventDraft(newAt: stamp)
            } onHold: { stamp in
                typing = false
                editing = EventDraft(newAt: stamp, quick: true)
            } onEdit: { event in
                typing = false
                editing = EventDraft(event, in: model.data)
            } onCopy: { event in
                editing = EventDraft(copying: event, in: model.data)
            } onDelete: { event in
                deleting = EventDraft(event, in: model.data)
            }
            .simultaneousGesture(swipe(weeks: mode == .week))
        }
        .safeAreaInset(edge: .bottom) { addBar }
        .sheet(item: $editing) { EventEditor(draft: $0) }
        .sheet(item: $parsed) { item in
            SentencePreview(result: item.result, reader: item.reader) { sentence = "" }
        }
        .confirmationDialog("Delete “\(deleting?.title ?? "")”?",
                            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
                            titleVisibility: .visible, presenting: deleting) { draft in
            Button(draft.repeats ? "Delete every repeat" : "Delete", role: .destructive) {
                model.change { draft.delete(from: &$0) }
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged).receive(on: RunLoop.main)) { _ in
            let followed = selected == today
            today = .today
            if followed { selected = today }
        }
    }

    private var header: some View {
        HStack(spacing: 12) {
            ViewThatFits(in: .horizontal) {
                Text(selected.date, format: .dateTime.month(.wide).year())
                Text(selected.date, format: .dateTime.month(.abbreviated).year())
                Text(selected.date, format: .dateTime.month(.abbreviated))
            }
            .font(.title2.bold())
            .lineLimit(1)
            .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            Button("Today") { show(today, mode: mode) }
                .disabled(days.contains(today))
            Picker("View", selection: $mode) {
                ForEach(Mode.allCases, id: \.self) { Text($0.rawValue) }
            }
            .pickerStyle(.segmented)
            .frame(width: 120)
            Button("Add event", systemImage: "plus") { editing = EventDraft(newAt: nextHour) }
                .labelStyle(.iconOnly)
                .font(.title3)
        }
        .padding(.horizontal)
        .padding(.vertical, 8)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    private var addBar: some View {
        HStack(spacing: 10) {
            Image(systemName: "text.badge.plus").foregroundStyle(.secondary)
            TextField("Try “work mon-thurs 9-5pm”", text: $sentence)
                .focused($typing)
                .submitLabel(.done)
                .autocorrectionDisabled()
                .onSubmit(readSentence)
                .accessibilityIdentifier("sentenceField")
            if reading != nil {
                ProgressView()
                Button("Stop", systemImage: "xmark.circle.fill", action: stopReading).labelStyle(.iconOnly)
            } else if !sentence.isEmpty {
                Button("Preview", systemImage: "arrow.up.circle.fill", action: readSentence)
                    .labelStyle(.iconOnly)
                    .font(.title2)
            }
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 48)
        .glassEffect(.regular.interactive(), in: .capsule)
        .padding(.horizontal)
        .padding(.bottom, 8)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    private var transition: AnyTransition {
        reduceMotion ? .opacity : .push(from: movingForward ? .trailing : .leading)
    }

    private var nextHour: LocalStamp {
        let hour = selected == today ? min(LocalStamp.now.time.hour + 1, 23) : 9
        return LocalStamp(selected, ClockTime(hour, 0))
    }

    private func readSentence() {
        guard reading == nil, !sentence.trimmingCharacters(in: .whitespaces).isEmpty else { return }
        typing = false
        // Matches the desktop app: a sentence with no date means today.
        let (typed, day) = (sentence, today)
        guard let ai = AiAssistant.current else {
            parsed = ParsedSentence(result: RuleParser().parse(typed, reference: day), reader: nil)
            return
        }
        reading = Task {
            var item: ParsedSentence
            do {
                let result = try await ai.read(typed, reference: day)
                item = ParsedSentence(result: result, reader: ai.provider.label)
                if result.isEmpty { throw AiError("\(ai.provider.label) found nothing to add.") }
            } catch {
                item = ParsedSentence(result: RuleParser().parse(typed, reference: day), reader: nil)
                item.result.warnings.insert("\(error.localizedDescription) The phone's own rules were used instead.", at: 0)
            }
            guard !Task.isCancelled else { return }
            reading = nil
            parsed = item
        }
    }

    private func stopReading() {
        reading?.cancel()
        reading = nil
    }

    private func show(_ day: Day, mode newMode: Mode) {
        movingForward = day >= selected
        withAnimation(.snappy(duration: 0.28)) {
            selected = day
            mode = newMode
        }
    }

    private func swipe(weeks: Bool) -> some Gesture {
        DragGesture(minimumDistance: 30).onEnded { drag in
            let (x, y) = (drag.translation.width, drag.translation.height)
            guard abs(x) > 60, abs(x) > abs(y) * 1.5 else { return }
            show(selected + (x < 0 ? 1 : -1) * (weeks ? 7 : 1), mode: mode)
        }
    }
}

struct ParsedSentence: Identifiable {
    let id = UUID()
    var result: ParseResult
    let reader: String?
}

/// The seven days above the grid. In week view they line up with the columns.
private struct WeekStrip: View {
    let week: Day
    let selected: Day?
    let today: Day
    let onPick: (Day) -> Void

    var body: some View {
        HStack(spacing: 0) {
            Color.clear.frame(width: TimeGrid.gutter, height: 1)
            ForEach(0..<7, id: \.self) { offset in
                let day = week + offset
                Button { onPick(day) } label: {
                    VStack(spacing: 4) {
                        Text(day.weekday.shortName)
                            .font(.caption2)
                            .foregroundStyle(day == today ? Color.accentColor : .secondary)
                        Text("\(day.ymd.day)")
                            .font(.callout.weight(day == today || day == selected ? .bold : .regular))
                            .foregroundStyle(day == selected ? .white : day == today ? Color.accentColor : .primary)
                            .frame(width: 32, height: 32)
                            .background(day == selected ? Color.accentColor : .clear, in: .circle)
                    }
                    .frame(maxWidth: .infinity)
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(day.date.formatted(.dateTime.weekday(.wide).month().day()))
                .accessibilityAddTraits(day == selected ? .isSelected : [])
            }
        }
        .padding(.bottom, 6)
        .contentShape(.rect)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }
}
