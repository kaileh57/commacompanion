import SwiftUI

/// The scripted tour behind `-showcase`: what happens, and how many seconds after the first frame.
/// Every step sets what a tap would set, through the same call the tap makes.
enum Showcase {
    static let timeline: [(at: Double, step: @MainActor (Session) -> Void)] = [
        (2.5, { $0.showFleet(true) }),
        (4.6, { $0.showFleet(false) }),
        (6.2, { $0.open(.access) }),
        (8.8, { $0.back() }),
        (10.3, { $0.open(.drives) }),
        (12.9, { $0.router.scroll = DrivesPage.below }),
        (14.8, { $0.back() }),
        (16.4, { $0.open(.places) }),
        (18.9, { $0.back() }),
        (20.5, { $0.open(.device) }),
        (23.1, { $0.router.scroll = DevicePage.hardware }),
        (25.5, { $0.back() }),
        (27.1, { $0.open(.app) }),
        (29.7, { $0.choose(.blueprint) }),
        (31.7, { $0.choose(.daylight) }),
        (33.8, { $0.choose(.obsidian) }),
        (35.9, { $0.choose(pace: 8) }),
        (37.9, { $0.back() }),
        (39.4, { $0.primary() }),
        (42.0, { $0.choose(destinations[0]) }),
        (46.6, { $0.primary() }),
        (55.6, { $0.showTurns(true) }),
        (59.7, { $0.showTurns(false) }),
        (62.2, { $0.router.overview = true }),
        (66.3, { $0.router.overview = false }),
        (82.0, { $0.end() }),
    ]

    @MainActor
    static func play(_ session: Session) {
        Task { @MainActor in
            let start = ContinuousClock.now
            for (at, step) in timeline {
                try? await Task.sleep(until: start + .seconds(at), tolerance: .zero)
                step(session)
            }
        }
    }
}
