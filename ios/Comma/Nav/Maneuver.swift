import SwiftUI

extension Turn {
    var icon: Icon {
        switch self {
        case .left: .turnLeft
        case .right: .turnRight
        case .ahead: .ahead
        case .arrive: .flag
        }
    }
}

/// The next turn: how far, and onto which road.
struct Maneuver: View {
    let g: Guidance
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        HStack(spacing: Space.lg) {
            Glyph(g.turn.icon, palette.active, size: Space.hit)
            VStack(alignment: .leading, spacing: 0) {
                Line(g.arrived ? "Arrived" : distance(g.nextMeters, metric: metric), .hero)
                Line(g.road, .body, palette.muted).id(g.road)
                    .transition(.asymmetric(insertion: .move(edge: .bottom).combined(with: .opacity),
                                            removal: .move(edge: .top).combined(with: .opacity)))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .clipped()
        }
        .padding(.horizontal, Space.gutter).padding(.vertical, Space.lg)
        .animation(.easeInOut(duration: 0.2), value: g.road)
        .accessibilityElement(children: .combine)
    }
}

/// The lane instruction shares the maneuver surface and never floats over the route.
struct LaneBanner: View {
    let prompt: LanePrompt?
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(spacing: 0) {
            if let prompt {
                let color = prompt.tone == .plain ? palette.text : prompt.tone == .active ? palette.active : palette.warn
                Rule()
                HStack(spacing: Space.lg) {
                    LaneArrow(side: prompt.side, color: color).frame(width: Space.hit)
                    Line(prompt.text, .action, color).contentTransition(.opacity)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .frame(minHeight: Space.hit)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(prompt.text.hasSuffix(prompt.side.word) ? prompt.text : "\(prompt.text), \(prompt.side.word)")
                .transition(.opacity)
            }
        }
        .padding(.horizontal, Space.gutter)
        .animation(.easeInOut(duration: 0.15), value: prompt)
    }
}

/// An arrow across a lane line, pointing to the side the car should move to.
private struct LaneArrow: View {
    let side: Side
    let color: Color
    @Environment(\.palette) private var palette
    private static let grid: CGFloat = 24

    var body: some View {
        Canvas { context, size in
            let u = size.width / Self.grid
            func mark(_ a: CGPoint, _ b: CGPoint, _ tint: Color, _ width: CGFloat) {
                var path = Path()
                path.move(to: CGPoint(x: a.x * u, y: a.y * u))
                path.addLine(to: CGPoint(x: b.x * u, y: b.y * u))
                context.stroke(path, with: .color(tint), style: StrokeStyle(lineWidth: u * width, lineCap: .round))
            }
            for y in [2.0, 17.0] { mark(CGPoint(x: 12, y: y), CGPoint(x: 12, y: y + 5), palette.muted, 1.5) }
            mark(CGPoint(x: 3, y: 12), CGPoint(x: 21, y: 12), color, 2)
            mark(CGPoint(x: 16, y: 7), CGPoint(x: 21, y: 12), color, 2)
            mark(CGPoint(x: 16, y: 17), CGPoint(x: 21, y: 12), color, 2)
        }
        .frame(width: Space.xl - Space.xs, height: Space.xl - Space.xs)
        .scaleEffect(x: side == .right ? 1 : -1)
    }
}

/// Speed and engagement, and the switch between following the car and seeing the whole route.
struct MapControls: View {
    let car: CarLive
    let overview: Bool
    let toggle: () -> Void
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        let reading = speed(car.mph, metric: metric).split(separator: " ", maxSplits: 1).map(String.init)
        HStack(spacing: Space.sm) {
            HStack(spacing: Space.md) {
                HStack(alignment: .firstTextBaseline, spacing: Space.xs) {
                    Line(reading[0], .title)
                    Line(reading.count > 1 ? reading[1] : "", .small, palette.muted)
                }
                palette.pressed.frame(width: 1, height: Space.gutter - Space.xs)
                PilotLabel(car: car, style: .label)
            }
            .padding(.horizontal, Space.lg).padding(.vertical, Space.sm)
            .frame(minHeight: Space.xl + Space.lg)
            .background(palette.bg, in: RoundedRectangle(cornerRadius: Space.gutter, style: .continuous))
            .accessibilityElement(children: .combine)
            Spacer(minLength: Space.sm)
            RoundButton(icon: overview ? .locate : .drives, label: overview ? "Recenter" : "Overview", active: overview,
                        action: toggle)
                .background(palette.raised, in: Circle())
        }
        .padding(Space.lg)
    }
}
