import SwiftUI
import UIKit

enum Theme: String, CaseIterable {
    case auto = "Auto", light = "Light", dim = "Dim", dark = "Dark"
}

extension View {
    func theme(_ theme: Theme) -> some View { background(ThemeApplier(theme: theme)) }
}

/// Sets the look on the whole window, so sheets and alerts match.
/// Dim is dark mode using iOS's own raised greys instead of black.
private struct ThemeApplier: UIViewRepresentable {
    let theme: Theme

    func makeUIView(context: Context) -> Probe { Probe() }

    func updateUIView(_ view: Probe, context: Context) {
        view.theme = theme
        view.apply()
    }

    final class Probe: UIView {
        var theme = Theme.auto

        override func didMoveToWindow() {
            super.didMoveToWindow()
            apply()
        }

        func apply() {
            guard let window else { return }
            window.overrideUserInterfaceStyle = theme == .auto ? .unspecified : theme == .light ? .light : .dark
            if theme == .dim {
                window.traitOverrides.userInterfaceLevel = .elevated
            } else {
                window.traitOverrides.remove(UITraitUserInterfaceLevel.self)
            }
        }
    }
}
