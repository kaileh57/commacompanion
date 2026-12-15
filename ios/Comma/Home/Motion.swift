import SwiftUI

/// Hands its content the flight and the picker's reveal as they are on this display frame.
struct Motion<Content: View>: View, Animatable {
    var progress: Double
    var reveal: Double
    @ViewBuilder var content: (FlightState, Double) -> Content

    var animatableData: AnimatablePair<Double, Double> {
        get { AnimatablePair(progress, reveal) }
        set { (progress, reveal) = (newValue.first, newValue.second) }
    }

    var body: some View { content(FlightState(progress: progress.clamped(0, 1)), reveal.clamped(0, 1)) }
}

/// The parts of Home that step aside when the car takes off.
struct Lifted: ViewModifier {
    let flight: FlightState
    func body(content: Content) -> some View {
        content.opacity(1 - flight.lift).offset(y: Space.lg * flight.lift)
    }
}

/// A clock for labels that count: it redraws its content on a fixed beat.
struct Ticking<Content: View>: View {
    var every = 0.5
    @ViewBuilder var content: (Int) -> Content
    var body: some View {
        TimelineView(.periodic(from: .now, by: every)) { time in
            content(Int(time.date.timeIntervalSince1970 * 1000))
        }
    }
}

/// How the portrait Home screen divides its height, and how it gives way to the destination picker.
struct HomeLayout {
    let stage: CGFloat
    let collapse: CGFloat
    let shift: CGFloat
    let gap: CGFloat
    let space: CGFloat
    let panel: CGFloat
    let insets: CGFloat
    let heading: Double

    /// Where the car lands on the driving map, as a fraction of the screen.
    static let anchor = UnitPoint(x: 0.5, y: 0.68)
    /// The car's stage takes this share of the height, between a least that grows with the width and a most.
    private static let stageShare = 0.30, stageWidthShare = 0.52
    private static let stageLeast: CGFloat = 184, stageLeastMost: CGFloat = 352, stageMost: CGFloat = 384
    /// Screens shorter or narrower than these get the tighter spacing, and a shorter search block.
    private static let short: CGFloat = 800, narrow: CGFloat = 370, squat: CGFloat = 700

    init(width: CGFloat, height: CGFloat, reveal: Double, keyboard: CGFloat) {
        space = height < Self.short ? Space.lg : Space.gutter
        insets = width < Self.narrow ? Space.lg : Space.gutter
        let least = min(max(Self.stageLeast, width * Self.stageWidthShare), Self.stageLeastMost)
        stage = (height * Self.stageShare).clamped(least, Self.stageMost)
        gap = space + (Space.lg - space) * reveal
        let rest = height - stage - Space.lg - Space.row - Space.button - Space.lg
        panel = max(rest, Space.row * 4)
        let input = height >= Self.squat ? Space.row * 3 + Space.gutter : Space.row * 2 + Space.lg
        let needed = max(panel - rest, keyboard - rest + input, 0) * reveal
        collapse = min(needed, stage - Space.row)
        shift = min(needed - collapse, Space.row * 2)
        heading = Double(1 - shift / Space.hit).clamped(0, 1)
    }
}
