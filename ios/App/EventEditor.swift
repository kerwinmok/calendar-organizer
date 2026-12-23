import CalendarCore
import SwiftUI

/// The editable form of a single or repeating event.
struct EventDraft: Identifiable {
    let id = UUID()
    /// Shows only the title, color and time until more is asked for.
    var quick = false
    var title = ""
    var start: Date
    var end: Date
    var repeats = false
    var days: Set<Weekday> = []
    var hasEndDate = false
    var endDate: Date
    var calendarId = 1
    var color = EventColor.calendarDefault
    var notes = ""
    fileprivate(set) var event: CalendarEvent?
    fileprivate(set) var rule: RecurringRule?

    init(newAt start: LocalStamp, quick: Bool = false) {
        self.quick = quick
        self.start = start.date
        end = start.adding(seconds: 3600).date
        endDate = (start.day + 90).date
        days = [start.day.weekday]
    }

    /// Editing one repeat edits the whole series.
    init(_ event: CalendarEvent, in data: CalendarData) {
        self.init(newAt: event.start)
        title = event.title
        end = event.end.date
        calendarId = event.calendarId
        color = event.color
        notes = event.notes
        if let rule = event.ruleId.flatMap({ data.rule(id: $0) }) {
            self.rule = rule
            repeats = true
            days = rule.days
            if let last = rule.endDate {
                hasEndDate = true
                endDate = last.date
            }
        } else {
            self.event = event
        }
    }

    /// A new event with the same details, ready for a different time.
    init(copying event: CalendarEvent, in data: CalendarData) {
        self.init(event, in: data)
        self.event = nil
        rule = nil
    }

    var isNew: Bool { event == nil && rule == nil }

    var problem: String? {
        if title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Add a title to save." }
        if repeats {
            if days.isEmpty { return "Pick at least one day." }
            if hasEndDate, stamp(endDate).day < firstDay { return "The last day is before the first." }
        } else if stamp(end) <= stamp(start) {
            return "The end must be after the start."
        }
        return nil
    }

    func save(to data: inout CalendarData) {
        let name = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if repeats {
            if let event { data.deleteEvent(uid: event.uid) }
            data.save(RecurringRule(
                id: rule?.id ?? 0, title: name, days: days, startTime: stamp(start).time, endTime: stamp(end).time,
                category: rule?.category ?? event?.category ?? .general,
                startDate: rule == nil ? firstDay : rule?.startDate,
                endDate: hasEndDate ? stamp(endDate).day : nil, calendarId: calendarId, color: color, notes: notes))
        } else {
            if let rule { data.deleteRule(id: rule.id) }
            data.save(CalendarEvent(
                uid: event?.uid, title: name, start: stamp(start), end: stamp(end),
                category: event?.category ?? rule?.category ?? .general, source: event?.source ?? .manual,
                notes: notes, calendarId: calendarId, color: color))
        }
    }

    func delete(from data: inout CalendarData) {
        if let event { data.deleteEvent(uid: event.uid) }
        if let rule { data.deleteRule(id: rule.id) }
    }

    private var firstDay: Day { rule?.startDate ?? stamp(start).day }

    private func stamp(_ date: Date) -> LocalStamp {
        let s = LocalStamp(date: date, in: .current)
        return s.adding(seconds: -(s.seconds % 60))
    }
}

struct EventEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var draft: EventDraft
    @State private var confirmingDelete = false
    @FocusState private var naming: Bool

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Title", text: $draft.title)
                        .focused($naming)
                        .accessibilityIdentifier("eventTitle")
                    ColorChooser(selection: $draft.color, choices: EventColor.allCases,
                                 defaultColor: model.calendarColor(draft.calendarId))
                }
                Section {
                    let parts: DatePickerComponents = draft.repeats ? .hourAndMinute : [.date, .hourAndMinute]
                    DatePicker("Starts", selection: $draft.start, displayedComponents: parts)
                    DatePicker("Ends", selection: $draft.end, displayedComponents: parts)
                    if !draft.quick { Toggle("Repeats weekly", isOn: $draft.repeats.animation()) }
                    if draft.repeats {
                        DayPicker(days: $draft.days)
                        Toggle("Has a last day", isOn: $draft.hasEndDate.animation())
                        if draft.hasEndDate {
                            DatePicker("Last day", selection: $draft.endDate, displayedComponents: .date)
                        }
                    }
                } footer: {
                    if draft.rule != nil { Text("Changes apply to every repeat.") }
                }
                if draft.quick {
                    Button("More options") { withAnimation { draft.quick = false } }
                } else {
                    Section {
                        Picker("Calendar", selection: $draft.calendarId) {
                            ForEach(model.data.calendars) { Text($0.name).tag($0.id) }
                        }
                    }
                    Section("Notes") {
                        TextField("Notes", text: $draft.notes, axis: .vertical).lineLimit(3...8)
                    }
                }
                if !draft.isNew {
                    Button(draft.rule == nil ? "Delete event" : "Delete every repeat", role: .destructive) {
                        confirmingDelete = true
                    }
                    .confirmationDialog("Delete “\(draft.title)”?", isPresented: $confirmingDelete, titleVisibility: .visible) {
                        Button("Delete", role: .destructive) {
                            model.change { draft.delete(from: &$0) }
                            dismiss()
                        }
                    }
                }
                if let problem = draft.problem {
                    Text(problem).font(.footnote).foregroundStyle(.secondary).listRowBackground(Color.clear)
                }
            }
            .onChange(of: draft.start) { old, new in
                // Moving the start keeps the event the same length.
                draft.end = draft.end.addingTimeInterval(new.timeIntervalSince(old))
            }
            .onAppear { naming = draft.isNew && draft.title.isEmpty }
            .navigationTitle(draft.quick ? "Quick add" : draft.isNew ? "New event" : "Edit event")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        model.change { draft.save(to: &$0) }
                        dismiss()
                    }
                    .disabled(draft.problem != nil)
                }
            }
        }
    }
}

private struct DayPicker: View {
    @Binding var days: Set<Weekday>

    var body: some View {
        HStack(spacing: 4) {
            ForEach(Weekday.allCases, id: \.self) { day in
                let on = days.contains(day)
                Button {
                    if on { days.remove(day) } else { days.insert(day) }
                } label: {
                    Text(day.shortName.prefix(2))
                        .font(.footnote.weight(.semibold))
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(on ? Color.accentColor : Color(.tertiarySystemFill), in: .rect(cornerRadius: 9))
                        .foregroundStyle(on ? .white : .primary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(day.shortName)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }
}

struct ColorChooser: View {
    @Binding var selection: EventColor
    let choices: [EventColor]
    var defaultColor = Color.gray

    var body: some View {
        HStack(spacing: 0) {
            ForEach(choices, id: \.self) { choice in
                Button { selection = choice } label: {
                    Circle()
                        .fill(choice == .calendarDefault ? defaultColor : choice.color)
                        .frame(width: 24, height: 24)
                        .overlay {
                            if choice == .calendarDefault {
                                Image(systemName: "calendar").font(.system(size: 11, weight: .bold)).foregroundStyle(.white)
                            }
                        }
                        .padding(3)
                        .overlay { Circle().stroke(selection == choice ? Color.primary : .clear, lineWidth: 2) }
                        .frame(maxWidth: .infinity, minHeight: 40)
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(choice.label)
                .accessibilityAddTraits(selection == choice ? .isSelected : [])
            }
        }
    }
}
