import SwiftUI

struct ThemePage: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.displayScale) private var scale

    var body: some View {
        let state = session.state
        let store = session.store
        ScrollPage {
            ForEach(Theme.allCases, id: \.self) { theme in
                Button { session.choose(theme) } label: {
                    HStack(spacing: Space.lg) {
                        swatch(theme)
                        Line(theme.label).frame(maxWidth: .infinity, alignment: .leading)
                        CheckMark(active: state.theme == theme)
                    }
                    .frame(minHeight: Space.button).contentShape(Rectangle())
                }
                .buttonStyle(Press())
                Rule()
            }
            SectionLabel("Preferences")
            ToggleRow(icon: .volume, title: "Voice guidance", isOn: toggle(\.voice))
            Rule()
            ToggleRow(icon: .gauge, title: "Metric units", detail: state.metric ? "km · km/h" : "mi · mph", isOn: toggle(\.metric))
            Rule()
            ToggleRow(icon: .vibrate, title: "Haptics", isOn: toggle(\.haptics))
            Rule()
            ToggleRow(icon: .activity, title: "Reduce motion", isOn: toggle(\.reducedMotion))
            Rule()
            // The mock has no car to set the pace, so a demo drive can run ahead of the clock.
            Item(icon: .fast, title: "Demo speed") { PaceChips(pace: state.pace) { session.choose(pace: $0) } }
            SectionLabel("About")
            Item(.info, "comma", "0.1.0 · Offline demo")
            Rule()
            Item(.document, "Licenses") { session.router.open(.licenses) }
        }
    }

    @ViewBuilder
    private func swatch(_ theme: Theme) -> some View {
        if theme == .auto {
            Glyph(.auto).frame(width: Space.xl, height: Space.xl)
        } else {
            let sample = theme.palette(dark: true)
            Circle().fill(sample.active).padding(Space.sm)
                .background(sample.bg, in: Circle())
                .overlay { Circle().strokeBorder(palette.muted, lineWidth: 1 / scale) }
                .frame(width: Space.xl, height: Space.xl)
        }
    }

    private func toggle(_ key: WritableKeyPath<CompanionState, Bool>) -> Binding<Bool> {
        Binding(get: { session.state[keyPath: key] },
                set: { on in session.store.edit { $0.with { $0[keyPath: key] = on } } })
    }
}

/// How many times faster than the clock a demo drive runs.
private struct PaceChips: View {
    let pace: Int
    let choose: (Int) -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: Space.xs) {
            ForEach(paces, id: \.self) { option in
                let chosen = option == pace
                Button { Haptics.tick(); choose(option) } label: {
                    Line("\(option)×", .label, chosen ? palette.ink : palette.text)
                        .frame(width: Space.hit, height: Space.hit)
                        .background(chosen ? palette.active.opacity(0.12) : palette.raised, in: Circle())
                }
                .buttonStyle(Press())
                .accessibilityAddTraits(chosen ? .isSelected : [])
            }
        }
    }
}
