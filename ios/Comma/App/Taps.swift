import SwiftUI

/// What a tap does, with the animation it uses. The views and the scripted showcase both call these.
extension Session {
    /// Colours cross-fade on a spring of this stiffness, without overshoot.
    private static let themeStiffness = 270.0
    private var menuSpring: Animation { reduced ? .linear(duration: 0.15) : .spring(response: 0.3, dampingFraction: 0.85) }
    private var listSpring: Animation? { reduced ? nil : .spring(response: 0.35, dampingFraction: 0.86) }

    func showFleet(_ shown: Bool) {
        withAnimation(menuSpring) { router.fleet = shown }
    }

    func open(_ page: Page) { router.path.append(.page(page)) }

    func back() {
        if !router.path.isEmpty { router.path.removeLast() }
    }

    func choose(_ theme: Theme) {
        let spring = Animation.interpolatingSpring(stiffness: Self.themeStiffness, damping: 2 * Self.themeStiffness.squareRoot())
        withAnimation(reduced ? nil : spring) { store.edit { $0.with { $0.theme = theme } } }
    }

    func choose(pace: Int) {
        store.edit { $0.with { $0.pace = pace } }
    }

    func showTurns(_ shown: Bool) {
        withAnimation(listSpring) { router.turns = shown }
    }
}
