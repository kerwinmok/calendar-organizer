import CalendarCore
import SwiftUI

struct AiSettingsScreen: View {
    @AppStorage(AiAssistant.providerSetting) private var choice = ""

    var body: some View {
        Form {
            Section {
                Picker("Service", selection: $choice) {
                    Text("Off").tag("")
                    ForEach(AiProvider.allCases, id: \.rawValue) { Text($0.label).tag($0.rawValue) }
                }
                .accessibilityIdentifier("aiService")
            } footer: {
                Text(choice.isEmpty
                     ? "Typed sentences are read on your phone, with no internet needed."
                     : "Sentences you type are sent to this service, and it may charge your account. Nothing else in your calendar is sent.")
            }
            if let provider = AiProvider(rawValue: choice) {
                AiKeySection(provider: provider).id(provider)
            }
        }
        .navigationTitle("AI assistant")
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct AiKeySection: View {
    let provider: AiProvider
    @AppStorage private var model: String
    @State private var saved: Bool
    @State private var key = ""
    @State private var status = ""
    @State private var checking = false

    init(provider: AiProvider) {
        self.provider = provider
        _model = AppStorage(wrappedValue: "", AiAssistant.modelSetting(provider))
        _saved = State(initialValue: AiKeys.read(provider) != nil)
    }

    var body: some View {
        Section {
            if saved {
                LabeledContent("API key", value: "Saved")
                Button("Check key", action: check).disabled(checking)
                Button("Remove key", role: .destructive) {
                    AiKeys.delete(provider)
                    saved = false
                    status = ""
                }
            } else {
                SecureField("Paste your \(provider.label) API key", text: $key)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                    .onSubmit(save)
                    .accessibilityIdentifier("aiKey")
                Button("Save key", action: save).disabled(cleanKey.isEmpty)
                Link("Get a key", destination: provider.keyPage)
            }
        } footer: {
            Text(status.isEmpty ? "Kept in this iPhone's Keychain." : status)
        }
        Section("Model") {
            TextField(provider.defaultModel, text: $model)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
        }
    }

    private var cleanKey: String { key.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func save() {
        guard !cleanKey.isEmpty else { return }
        saved = AiKeys.save(cleanKey, for: provider)
        status = saved ? "" : "The key could not be saved."
        if saved { key = "" }
    }

    private func check() {
        guard let stored = AiKeys.read(provider) else { return }
        checking = true
        status = "Checking…"
        Task {
            do {
                _ = try await AiAssistant(provider: provider, key: stored).read("meeting tomorrow 3-4pm", reference: .today)
                status = "The key works."
            } catch {
                status = error.localizedDescription
            }
            checking = false
        }
    }
}
