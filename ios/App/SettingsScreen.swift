import CalendarCore
import SwiftUI
import UniformTypeIdentifiers

struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage("theme") private var theme = Theme.auto
    @AppStorage(AiAssistant.providerSetting) private var ai = ""
    @State private var editing: CalendarLayer?

    var body: some View {
        NavigationStack {
            List {
                Section("Appearance") {
                    Picker("Appearance", selection: $theme) {
                        ForEach(Theme.allCases, id: \.self) { Text($0.rawValue) }
                    }
                    .pickerStyle(.segmented)
                    .labelsHidden()
                }
                Section {
                    ForEach(model.data.calendars) { calendar in
                        HStack(spacing: 12) {
                            Button {
                                model.change {
                                    var changed = calendar
                                    changed.visible.toggle()
                                    $0.update(changed)
                                }
                            } label: {
                                HStack(spacing: 12) {
                                    Image(systemName: calendar.visible ? "checkmark.circle.fill" : "circle")
                                        .font(.title2)
                                        .foregroundStyle(calendar.color.color)
                                    Text(calendar.name).foregroundStyle(calendar.visible ? .primary : .secondary)
                                    Spacer()
                                }
                                .contentShape(.rect)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(calendar.name)
                            .accessibilityValue(calendar.visible ? "Shown" : "Hidden")
                            Button("Edit \(calendar.name)", systemImage: "info.circle") { editing = calendar }
                                .labelStyle(.iconOnly)
                                .buttonStyle(.borderless)
                        }
                    }
                    Button("Add calendar", systemImage: "plus") {
                        editing = CalendarLayer(id: 0, name: "", color: .green)
                    }
                } header: {
                    Text("Calendars")
                } footer: {
                    Text("Tap a calendar to show or hide its events.")
                }
                Section {
                    NavigationLink { AiSettingsScreen() } label: {
                        LabeledContent {
                            Text(AiProvider(rawValue: ai)?.label ?? "Off")
                        } label: {
                            Label("AI assistant", systemImage: "sparkles")
                        }
                    }
                    NavigationLink { FilesScreen() } label: {
                        Label("Import and export", systemImage: "square.and.arrow.up.on.square")
                    }
                }
            }
            .navigationTitle("Settings")
        }
        .sheet(item: $editing) { CalendarEditor(calendar: $0) }
    }
}

/// Moves events in and out as .ics files.
private struct FilesScreen: View {
    @Environment(AppModel.self) private var model
    @State private var importing = false
    @State private var importTarget = 1
    @State private var export: IcsFile?

    var body: some View {
        List {
            Section {
                Picker("Import into", selection: $importTarget) {
                    ForEach(model.data.calendars) { Text($0.name).tag($0.id) }
                }
                Button("Import .ics file", systemImage: "square.and.arrow.down") { importing = true }
                Button("Export everything", systemImage: "square.and.arrow.up") {
                    export = IcsFile(text: IcsExporter().export(events: model.data.events, rules: model.data.rules, today: .today))
                }
                .disabled(model.data.events.isEmpty && model.data.rules.isEmpty)
            } footer: {
                Text("Your calendar is stored only on this phone. Export a copy before deleting the app. "
                     + "Exports keep titles, times, repeats and notes, but not colors or calendars.")
            }
        }
        .navigationTitle("Import and export")
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $importing, allowedContentTypes: [IcsFile.type]) { importFile($0) }
        .fileExporter(isPresented: Binding(get: { export != nil }, set: { if !$0 { export = nil } }),
                      document: export, contentType: IcsFile.type, defaultFilename: "calendar") { result in
            if case .failure(let error) = result { model.message = "Export failed: \(error.localizedDescription)" }
        }
        .onChange(of: model.data.calendars.map(\.id), initial: true) { _, ids in
            if !ids.contains(importTarget) { importTarget = ids.first ?? 1 }
        }
    }

    private func importFile(_ picked: Result<URL, Error>) {
        do {
            let url = try picked.get()
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let parsed = IcsParser().parse(String(decoding: try Data(contentsOf: url), as: UTF8.self))
            var added = 0
            model.change { added = $0.importIcs(parsed, calendarId: importTarget) }
            var lines = ["Imported \(added) event\(added == 1 ? "" : "s")."]
            lines += parsed.warnings.prefix(5)
            if parsed.warnings.count > 5 { lines.append("And \(parsed.warnings.count - 5) more notes.") }
            model.message = lines.joined(separator: "\n")
        } catch {
            model.message = "Import failed: \(error.localizedDescription)"
        }
    }
}

private struct CalendarEditor: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State var calendar: CalendarLayer
    @State private var confirmingDelete = false

    private var name: String { calendar.name.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        NavigationStack {
            Form {
                TextField("Name", text: $calendar.name)
                ColorChooser(selection: $calendar.color, choices: EventColor.palette)
                if calendar.id != 0 && model.data.calendars.count > 1 {
                    Section {
                        Button("Delete calendar", role: .destructive) { confirmingDelete = true }
                            .confirmationDialog("Delete this calendar?", isPresented: $confirmingDelete, titleVisibility: .visible) {
                                Button("Delete", role: .destructive) {
                                    model.change { $0.deleteCalendar(id: calendar.id) }
                                    dismiss()
                                }
                            }
                    } footer: {
                        Text("Its events move to another calendar.")
                    }
                }
            }
            .navigationTitle(calendar.id == 0 ? "New calendar" : "Edit calendar")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        model.change {
                            if calendar.id == 0 {
                                $0.addCalendar(name: name, color: calendar.color)
                            } else {
                                var changed = calendar
                                changed.name = name
                                $0.update(changed)
                            }
                        }
                        dismiss()
                    }
                    .disabled(name.isEmpty)
                }
            }
        }
        .presentationDetents([.medium])
    }
}

struct IcsFile: FileDocument {
    static let type = UTType(filenameExtension: "ics") ?? .calendarEvent
    static var readableContentTypes: [UTType] { [type] }
    var text: String

    init(text: String) { self.text = text }
    init(configuration: ReadConfiguration) throws {
        text = String(decoding: configuration.file.regularFileContents ?? Data(), as: UTF8.self)
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: Data(text.utf8))
    }
}
