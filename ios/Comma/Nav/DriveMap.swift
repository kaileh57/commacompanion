import MapKit
import SwiftUI

extension Palette {
    /// The stretch already driven sits over the route in a quiet grey, as on other maps.
    var driven: Color { muted.mix(with: block, by: 0.3) }
}

/// One live map behind both the picker's window and the drive. It follows the car on every display frame.
struct DriveMap: View, Animatable {
    let plan: RoutePlan
    let trip: Trip?
    let panel: CGRect
    let size: CGSize
    let flight: FlightState
    /// How far the whole-route view has taken over from the following one, and how far the car is lifted.
    var overview: Double
    var raise: CGFloat
    let drop: CGSize
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced
    @State private var rig = CameraRig()
    /// The share of the glide to the whole route in which the heading icon gives way: it stands where the
    /// camera ends, so it only comes back as the camera arrives.
    private static let handover = 0.15 / 0.8

    var animatableData: AnimatablePair<Double, CGFloat> {
        get { AnimatablePair(overview, raise) }
        set { (overview, raise) = (newValue.first, newValue.second) }
    }

    var body: some View {
        if size.width < 1 || size.height < 1 {
            Color.clear
        } else {
            // One map for the picker, the flight and the drive: a second one would start with empty tiles.
            TimelineView(.animation(paused: trip == nil)) { time in
                layers(trip.map { rig.ease(plan.at(seconds: $0.seconds(at: time.date)), at: time.date, pace: $0.pace) }
                       ?? plan.at(0), driving: trip != nil)
            }
        }
    }

    /// The flight and the preview look exactly where the car does. As the car lands the camera turns to the
    /// road ahead, so it never jumps there.
    private func seen(_ g: Guidance, driving: Bool) -> Guidance {
        let settle = !driving ? 0 : reduced ? 1 : flight.settle
        var level = g
        level.view = g.bearing + ((g.view - g.bearing + 540).truncatingRemainder(dividingBy: 360) - 180) * settle
        return level
    }

    private func pose(_ level: Guidance, driving: Bool) -> MapPose {
        let expansion = driving && reduced ? 1 : flight.expansion
        let follow = MapPose.fit(plan.bounds, level, panel: panel, size: size, expansion: expansion, overview: false, raise: raise)
        guard overview > 0 else { return follow }
        let whole = MapPose.fit(plan.bounds, level, panel: panel, size: size, expansion: 1, overview: true, raise: raise)
        return follow.lerp(whole, overview * overview * (3 - 2 * overview))
    }

    private func layers(_ frame: Guidance, driving: Bool) -> some View {
        let g = seen(frame, driving: driving)
        let pose = pose(g, driving: driving)
        let point = CGPoint(x: size.width * HomeLayout.anchor.x, y: size.height * HomeLayout.anchor.y)
        return ZStack(alignment: .topLeading) {
            Streets(pose: pose)
                .saturation(Streets.tint)
                .allowsHitTesting(false)
            RouteLayer(plan: plan, pose: pose, driven: driving ? g : nil, car: g.position)
            if driving {
                HeadingPuck(flight: reduced ? FlightState(progress: 1) : flight, arriving: true)
                    .opacity((1 - overview / Self.handover).clamped(0, 1))
                    .rotationEffect(.degrees(CameraRig.onScreen(g.bearing - g.view) * (1 - overview)))
                    .position(x: point.x - drop.width * (1 - flight.descent),
                              y: point.y - drop.height * (1 - flight.descent) - raise)
            }
        }
        .frame(width: size.width, height: size.height)
    }
}

extension Point {
    var coordinate: CLLocationCoordinate2D { CLLocationCoordinate2D(latitude: lat, longitude: lon) }
}

/// A small ringed dot: where the car stands, or where the route ends.
struct Disc: View {
    let fill: Color
    let ring: Color
    var body: some View {
        Circle().fill(fill).frame(width: Space.md, height: Space.md)
            .overlay { Circle().strokeBorder(ring, lineWidth: Space.xs * 0.75) .padding(-Space.xs * 0.75) }
    }
}

/// The car on the driving map: a white arrow with a dark outline, and one ripple when it lands.
struct HeadingPuck: View {
    let flight: FlightState
    let arriving: Bool
    @Environment(\.palette) private var palette

    var body: some View {
        let ripple = flight.ripple
        Canvas { context, size in
            let r = size.width / 2
            if arriving && ripple > 0 && ripple < 1 {
                let radius = r * (0.28 + 0.68 * ripple)
                context.stroke(Path(ellipseIn: CGRect(x: r - radius, y: r - radius, width: radius * 2, height: radius * 2)),
                               with: .color(palette.text.opacity(1 - ripple)), lineWidth: Space.xs * 0.5)
            }
            for (scale, color) in [(0.42, palette.bg), (0.33, palette.text)] {
                let w = scale * r
                var arrow = Path()
                arrow.move(to: CGPoint(x: r, y: r - w))
                arrow.addLine(to: CGPoint(x: r + w * 0.79, y: r + w * 0.82))
                arrow.addLine(to: CGPoint(x: r, y: r + w * 0.52))
                arrow.addLine(to: CGPoint(x: r - w * 0.79, y: r + w * 0.82))
                arrow.closeSubpath()
                context.fill(arrow, with: .color(color))
                context.stroke(arrow, with: .color(color), style: StrokeStyle(lineWidth: Space.xs, lineJoin: .round))
            }
        }
        .frame(width: Space.row * 2, height: Space.row * 2)
        .scaleEffect(flight.puck >= 0.93 ? 1 : 1.23)
        .animation(.spring(response: 0.28, dampingFraction: 0.7), value: flight.puck >= 0.93)
        .opacity(flight.puck)
        .accessibilityHidden(true)
    }
}
