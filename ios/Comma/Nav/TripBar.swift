import SwiftUI

/// The bar under the map. Pulled up, it lists every turn still ahead; pulled down while closed, it ends the drive.
struct TripBar: View {
    let trip: Trip
    let g: Guidance
    let handoff: Handoff
    let bottom: CGFloat
    let retry: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced
    @State private var pull: CGFloat = 0
    private static let fling: CGFloat = 1300
    private static let rows = 4

    /// How tall the list of turns stands over the resting bar.
    static func listHeight(_ plan: RoutePlan, _ trip: Trip?) -> CGFloat {
        guard let trip else { return 0 }
        let ahead = plan.ahead(plan.at(trip.elapsed(now()))).count
        return min(Turns.row * CGFloat(ahead), Space.row * CGFloat(rows)) + Space.sm
    }

    var body: some View {
        let router = session.router
        let open = router.turns && !g.arrived
        VStack(spacing: 0) {
            if router.leaving {
                EndPrompt(keep: { router.leaving = false }, end: session.end).transition(.opacity)
            } else {
                TripInformation(trip: trip, g: g, handoff: handoff, open: open, retry: retry) {
                    session.showTurns(!open && !g.arrived)
                }
                .simultaneousGesture(drag(open), isEnabled: true)
                .transition(.opacity)
                if open {
                    Turns(steps: trip.plan.ahead(g), destination: trip.destination.name)
                        .frame(height: Self.listHeight(trip.plan, trip))
                        .transition(.opacity)
                }
            }
        }
        .padding(.horizontal, Space.gutter)
        .padding(.bottom, bottom)
        .frame(maxWidth: .infinity)
        .background(palette.bg, in: UnevenRoundedRectangle(topLeadingRadius: Space.xl, topTrailingRadius: Space.xl, style: .continuous))
        .offset(y: open ? 0 : max(pull, 0))
        .animation(reduced ? nil : .easeInOut(duration: 0.18), value: router.leaving)
    }

    private func drag(_ open: Bool) -> some Gesture {
        DragGesture(minimumDistance: Space.sm).onChanged { pull = $0.translation.height }.onEnded { drag in
            let threshold = Space.button
            let speed = drag.velocity.height
            let router = session.router
            if open {
                if pull > threshold / 2 || speed > Self.fling { session.showTurns(false) }
            } else if pull < -threshold / 2 || speed < -Self.fling {
                session.showTurns(!g.arrived)
            } else if pull >= threshold || speed > Self.fling {
                session.end()
            }
            withAnimation(.spring(response: 0.3, dampingFraction: 0.75)) { pull = 0 }
        }
    }
}

private struct TripInformation: View {
    let trip: Trip
    let g: Guidance
    let handoff: Handoff
    let open: Bool
    let retry: () -> Void
    let toggle: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        let state = session.state
        VStack(spacing: 0) {
            Button(action: toggle) {
                Capsule().fill(palette.pressed).frame(width: Space.xl, height: Space.xs)
                    .padding(.top, Space.xs)
                    .frame(maxWidth: .infinity, minHeight: Space.gutter).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(open ? "Hide turns" : "Show turns")
            HStack(spacing: Space.md) {
                VStack(alignment: .leading, spacing: 0) {
                    Line(g.arrived ? trip.destination.name : duration(Int((Double(g.secondsLeft) / 60).rounded(.up)) * 60),
                         .title, palette.ink)
                    Line(g.arrived ? "Destination" : "\(distance(g.remaining, metric: metric))  ·  \(date(trip.started + trip.plan.durationMs, "h:mm a"))",
                         .detail, palette.muted)
                    if !g.arrived { HandoffLine(handoff: handoff, retry: retry) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                RoundButton(icon: state.voice ? .volume : .muted, label: state.voice ? "Mute" : "Unmute") {
                    session.store.edit { $0.with { $0.voice.toggle() } }
                }
                Button { Haptics.tap(); session.end() } label: {
                    Line("End", .action, palette.error).padding(.horizontal, Space.gutter)
                        .frame(height: Space.hit).background(palette.error.opacity(0.14), in: Capsule())
                }
                .buttonStyle(Press())
            }
        }
        .padding(.bottom, g.arrived ? Space.gutter : Space.xs)
        .contentShape(Rectangle())
    }
}

/// Every turn still ahead, nearest first, ending at the destination.
struct Turns: View {
    let steps: [Step]
    let destination: String
    @Environment(\.metric) private var metric
    /// A compact row: its two lines and the room above and below them.
    static let row = TextStyle.body.line + TextStyle.detail.line + Space.lg

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ForEach(Array(steps.enumerated()), id: \.offset) { i, step in
                    if i > 0 { Rule() }
                    Item(step.turn.icon, step.turn == .arrive ? destination : step.road,
                         distance(step.meters, metric: metric), compact: true)
                        .frame(height: Self.row)
                }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .padding(.top, Space.sm)
    }
}

/// Keeps a stable touch target so a failed delivery never shifts the route or the End button.
private struct HandoffLine: View {
    let handoff: Handoff
    let retry: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        let (icon, tint): (Icon, Color) = switch handoff {
        case .sending: (.send, palette.text)
        case .onCar: (.checkCircle, palette.ink)
        case .phone: (.phone, palette.muted)
        case .failed: (.retry, palette.error)
        }
        Button(action: retry) {
            HStack(spacing: Space.sm) {
                Glyph(icon, tint, size: Space.lg)
                Line(handoff.label, .label, tint).contentTransition(.opacity)
            }
            .padding(.top, Space.sm).padding(.trailing, Space.sm)
            .frame(minHeight: Space.hit, alignment: .leading)
        }
        .buttonStyle(Press(dim: 1)).disabled(handoff != .failed)
        .accessibilityLabel(handoff == .failed ? "Retry" : handoff.label)
        .animation(.easeInOut(duration: 0.15), value: handoff)
    }
}

/// Asked before a drive ends by accident. End still works in one tap.
struct EndPrompt: View {
    let keep: () -> Void
    let end: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            Line("End drive?", .title)
            HStack(spacing: Space.md) {
                Button { Haptics.tap(); end() } label: {
                    Line("End drive", .action, palette.error).frame(maxWidth: .infinity, minHeight: Space.button)
                        .background(palette.error.opacity(0.14), in: Capsule())
                }
                .buttonStyle(Press())
                ActionButton(title: "Keep driving", action: keep)
            }
        }
        .padding(.vertical, Space.gutter)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
