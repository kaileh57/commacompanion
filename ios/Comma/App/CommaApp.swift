import SwiftUI

@main
struct CommaApp: App {
    @State private var store: Store
    @State private var session: Session

    private let launch = Launch()

    init() {
        let store = Store(reset: launch.reset)
        _store = State(initialValue: store)
        _session = State(initialValue: Session(store: store))
        #if DEBUG
        Icon.audit()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            Themed(store: store) {
                Root().environment(session).task {
                    launch.apply(to: session)
                    if launch.showcase { Showcase.play(session) }
                }
            }
        }
    }
}

/// Resolves the palette from the saved theme and hands it, and the user's preferences, to every view.
struct Themed<Content: View>: View {
    let store: Store
    @ViewBuilder var content: () -> Content
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var systemReduced

    var body: some View {
        let state = store.state
        let palette = state.theme.palette(dark: scheme == .dark)
        ZStack {
            palette.bg.ignoresSafeArea()
            content()
        }
        .environment(\.palette, palette)
        .environment(\.reduced, state.reducedMotion || systemReduced)
        .environment(\.metric, state.metric)
        .preferredColorScheme(state.theme == .auto ? nil : palette.dark ? .dark : .light)
        .tint(palette.active)
        .onChange(of: state.haptics, initial: true) { _, on in Haptics.enabled = on }
    }
}
