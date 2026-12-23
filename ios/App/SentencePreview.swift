import CalendarCore
import SwiftUI

/// Shows what a typed sentence means before anything is saved.
struct SentencePreview: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    let result: ParseResult
    let reader: String?
    let onAdded: () -> Void
    @State private var calendarId = 1
    @State private var color = EventColor.calendarDefault

    var body: some View {
        NavigationStack {
            List {
                if !result.isEmpty {
                    Section {
                        ForEach(result.events) { event in
                            row(event.title, event.start.day.date.formatted(.dateTime.weekday(.wide).month().day()), event.timeText)
                        }
                        ForEach(result.rules, id: \.self) { rule in
                            row(rule.title, "Repeats: \(rule.daysText)", rule.timeText)
                        }
                    } footer: {
                        if let reader { Text("Read by \(reader). Check the times before adding.") }
                    }
                    Section {
                        Picker("Add to", selection: $calendarId) {
                            ForEach(model.data.calendars) { Text($0.name).tag($0.id) }
                        }
                        ColorChooser(selection: $color, choices: EventColor.allCases, defaultColor: model.calendarColor(calendarId))
                    }
                }
                if !notes.isEmpty {
                    Section(result.isEmpty ? "Nothing to add" : "Not added") {
                        ForEach(notes, id: \.self) { Text($0).foregroundStyle(.secondary) }
                    }
                }
            }
            .navigationTitle("Preview")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Add") {
                        model.change { $0.add(result, calendarId: calendarId, color: color) }
                        onAdded()
                        dismiss()
                    }
                    .disabled(result.isEmpty)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .onAppear { calendarId = model.data.calendars.first?.id ?? 1 }
    }

    private var notes: [String] {
        var notes = result.goals.map { "\($0) goals are not supported on the phone yet. Add a day and time instead." }
        if result.sleepTime != nil { notes.append("Sleep times are not supported on the phone yet.") }
        return notes + result.warnings
    }

    private func row(_ title: String, _ when: String, _ time: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.headline)
            Text(when)
            Text(time).foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .combine)
    }
}
