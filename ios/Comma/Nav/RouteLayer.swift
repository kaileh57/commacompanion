import SwiftUI

/// The route, drawn over the map with the camera's own projection, so the line, the car and the
/// streets move as one on every frame however fast the demo drive runs.
struct RouteLayer: View {
    let plan: RoutePlan
    let pose: MapPose
    /// Where the car is on the route, while a drive is running.
    let driven: Guidance?
    let car: Point
    @Environment(\.palette) private var palette
    /// The zoom at which the line is at full width, and the levels over which it thins as the camera pulls away.
    private static let fullZoom = 16.0, zooms = 3.0, thinnest = 0.4
    /// How much of its dark casing the line fills, and how much of a dot's ring its middle fills.
    private static let fill = 11.0 / 16, core = 0.62
    /// The destination shows while the camera is far; the car's dot stays until the camera is nearly on the car,
    /// where the heading icon takes over.
    private static let farZoom = 14.5, dotZoom = 15.6

    var body: some View {
        Canvas { context, size in
            let zoom = pose.zoom(height: size.height)
            let width = Self.thinnest + (1 - Self.thinnest) * ((zoom - (Self.fullZoom - Self.zooms)) / Self.zooms).clamped(0, 1)
            func stroke(_ points: [Point], _ color: Color, _ thickness: CGFloat) {
                context.stroke(line(points, size), with: .color(color),
                               style: StrokeStyle(lineWidth: thickness * width, lineCap: .round, lineJoin: .round))
            }
            if plan.real {
                stroke(plan.points, palette.bg, Space.lg)
                stroke(plan.points, palette.route, Space.lg * Self.fill)
                if let driven { stroke(plan.driven(driven), palette.driven, Space.lg * Self.fill) }
            }
            if zoom < Self.farZoom, !plan.idle, let last = plan.points.last {
                disc(&context, last, size, fill: palette.bg, ring: palette.text)
            }
            if zoom < Self.dotZoom { disc(&context, car, size, fill: palette.active, ring: palette.bg) }
        }
        .allowsHitTesting(false)
    }

    /// The points as one screen path, cut where the ground passes behind the camera.
    private func line(_ points: [Point], _ size: CGSize) -> Path {
        let near = pose.distance / Space.lg
        var path = Path()
        var last: SIMD3<Double>?
        var drawing = false
        for point in points {
            let next = pose.sight(point)
            defer { last = next }
            guard let from = last else { continue }
            if from.z < near && next.z < near {
                drawing = false
                continue
            }
            func cut(_ a: SIMD3<Double>, _ b: SIMD3<Double>) -> SIMD3<Double> { a + (b - a) * ((near - a.z) / (b.z - a.z)) }
            let a = from.z < near ? cut(from, next) : from
            let b = next.z < near ? cut(next, from) : next
            if !drawing || from.z < near { path.move(to: MapPose.screen(a, size)) }
            path.addLine(to: MapPose.screen(b, size))
            drawing = next.z >= near
        }
        return path
    }

    private func disc(_ context: inout GraphicsContext, _ point: Point, _ size: CGSize, fill: Color, ring: Color) {
        let seen = pose.sight(point)
        guard seen.z > 0 else { return }
        let at = MapPose.screen(seen, size)
        let box = CGRect(x: at.x - Space.sm, y: at.y - Space.sm, width: Space.sm * 2, height: Space.sm * 2)
        let inset = Space.sm * (1 - Self.core)
        context.fill(Path(ellipseIn: box), with: .color(ring))
        context.fill(Path(ellipseIn: box.insetBy(dx: inset, dy: inset)), with: .color(fill))
    }
}
