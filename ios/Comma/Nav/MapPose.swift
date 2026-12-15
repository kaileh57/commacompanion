import MapKit
import SwiftUI

/// A camera over the streets: the ground point at the middle of the screen, and how it is seen.
struct MapPose: Equatable {
    var center: Point
    var heading: Double
    var pitch: Double
    var distance: Double

    /// Half of the map camera's vertical field of view, as a tangent.
    private static let halfView = tan(15.0 * .pi / 180)
    /// Meters to a screen point while following the car, and the closest a preview comes.
    private static let driving = 1.012
    private static let drivingZoom = 15.9
    private static let closest = 2.963
    private static let sameDistance = 0.01
    /// The whole route sits between these margins, in gutters from the top and bottom.
    private static let overviewTop = 7.0
    private static let overviewBottom = 10.0

    var camera: MKMapCamera {
        MKMapCamera(lookingAtCenter: CLLocationCoordinate2D(latitude: center.lat, longitude: center.lon),
                    fromDistance: distance, pitch: pitch, heading: heading)
    }

    private static func distance(scale: Double, height: Double) -> Double { scale * height / (2 * halfView) }

    init(center: Point, heading: Double, pitch: Double, distance: Double) {
        (self.center, self.heading, self.pitch, self.distance) = (center, heading, pitch, distance)
    }

    /// The camera that shows `focus` at the screen point `at`.
    private init(focus: Point, at: CGPoint, size: CGSize, heading: Double, pitch: Double, distance: Double) {
        let p = pitch * .pi / 180, turn = heading * .pi / 180
        let tx = Double(at.x - size.width / 2) / Double(size.height / 2) * Self.halfView
        let ty = Double(at.y - size.height / 2) / Double(size.height / 2) * Self.halfView
        // Where the ray through that screen point meets the ground, from the camera's foot.
        let reach = distance * cos(p) / (cos(p) + ty * sin(p))
        let ahead = reach * (sin(p) - ty * cos(p)) - distance * sin(p)
        let right = reach * tx
        center = Point(x: focus.x - ahead * sin(turn) - right * cos(turn),
                       y: focus.y - ahead * cos(turn) + right * sin(turn))
        (self.heading, self.pitch, self.distance) = (heading, pitch, distance)
    }

    /// Meters of ground to one screen point at the middle of a screen this tall.
    func scale(height: Double) -> Double { distance * 2 * Self.halfView / height }

    /// The level other maps give this view, counting tiles 512 points wide.
    func zoom(height: Double) -> Double { Self.drivingZoom - log2(scale(height: height) / Self.driving) }

    /// A ground point as this camera sees it: right and up of the view axis, and how far along it.
    func sight(_ point: Point) -> SIMD3<Double> {
        let p = pitch * .pi / 180, turn = heading * .pi / 180
        let east = point.x - center.x, north = point.y - center.y
        let ahead = east * sin(turn) + north * cos(turn)
        return SIMD3(east * cos(turn) - north * sin(turn), ahead * cos(p), ahead * sin(p) + distance)
    }

    /// Where a seen point falls on the screen.
    static func screen(_ sight: SIMD3<Double>, _ size: CGSize) -> CGPoint {
        let focal = Double(size.height) / 2 / halfView
        return CGPoint(x: Double(size.width) / 2 + sight.x / sight.z * focal, y: Double(size.height) / 2 - sight.y / sight.z * focal)
    }

    /// The way from one pose to another. The center travels in step with the ground on show: moved evenly,
    /// it would streak across the screen while the camera is close and crawl once it is far.
    func lerp(_ to: MapPose, _ t: Double) -> MapPose {
        func mix(_ a: Double, _ b: Double, _ by: Double) -> Double { a + (b - a) * by }
        let swing = (to.heading - heading + 540).truncatingRemainder(dividingBy: 360) - 180
        let level = exp(mix(log(distance), log(to.distance), t))
        let pan = abs(log(to.distance / distance)) < Self.sameDistance ? t : (level - distance) / (to.distance - distance)
        return MapPose(center: Point(x: mix(center.x, to.center.x, pan), y: mix(center.y, to.center.y, pan)),
                       heading: heading + swing * t, pitch: mix(pitch, to.pitch, t), distance: level)
    }

    /// Fits the route to the picker's window, then moves to the car as the window expands; or shows it whole.
    static func fit(_ bounds: Bounds, _ frame: Guidance, panel: CGRect, size: CGSize, expansion: Double,
                    overview: Bool, raise: CGFloat = 0) -> MapPose {
        let gutter = Space.gutter
        let anchor = CGPoint(x: size.width * HomeLayout.anchor.x, y: size.height * HomeLayout.anchor.y - raise)
        let available = overview
            ? CGRect(x: 0, y: gutter * overviewTop, width: size.width,
                     height: size.height - gutter * (overviewTop + overviewBottom) - raise)
            : panel.isEmpty ? CGRect(origin: .zero, size: size) : panel
        let wide = max(Double(available.width - 2 * gutter), Double(gutter))
        let tall = max(Double(available.height - 2 * gutter), Double(gutter))
        let whole = max((bounds.east - bounds.west) / wide, (bounds.north - bounds.south) / tall, closest)
        let t = overview ? 0 : panel.isEmpty ? 1 : expansion
        let focus = bounds.center.interpolate(frame.position, 1 - pow(1 - t, 3))
        let view = (frame.view + 540).truncatingRemainder(dividingBy: 360) - 180
        let at = CGPoint(x: available.midX + (anchor.x - available.midX) * t, y: available.midY + (anchor.y - available.midY) * t)
        let scale = whole * pow(driving / whole, t)
        return MapPose(focus: focus, at: at, size: size, heading: view * t, pitch: FlightState.mapTilt * t,
                       distance: distance(scale: scale, height: size.height))
    }
}

/// A critically damped spring on a compass direction: it eases into and out of each corner.
struct Swing {
    private var at = Double.nan
    private var rate = 0.0
    // The camera settles on a new heading in about a second and never swings faster than a quarter turn a second.
    private static let turnRate = 4.0
    private static let fastest = 90.0
    private static let settled = 0.01

    /// A long step is taken in short ones, so a slow frame of a fast demo drive cannot overshoot.
    private static let finest = 1.0 / 120

    mutating func toward(_ target: Double, _ step: Double) -> Double {
        if at.isNaN { at = target }
        var left = step
        while left > 0 {
            let h = min(left, Self.finest)
            let swing = (target - at + 540).truncatingRemainder(dividingBy: 360) - 180
            rate = (rate + (Self.turnRate * Self.turnRate * swing - 2 * Self.turnRate * rate) * h).clamped(-Self.fastest, Self.fastest)
            at += rate * h
            if abs(swing) < Self.settled && abs(rate) < Self.settled {
                at += swing
                rate = 0
            }
            left -= h
        }
        return at
    }
}

/// Eases where the camera looks and where the car points, one display frame at a time.
final class CameraRig {
    private var camera = Swing()
    private var car = Swing()
    private var last: Date?
    private static let longestStep = 0.05

    /// A demo drive running ahead of the clock turns its corners that much sooner; so does the camera.
    func ease(_ g: Guidance, at date: Date, pace: Int) -> Guidance {
        let step = last.map { min(date.timeIntervalSince($0), Self.longestStep) * Double(pace) } ?? 0
        last = date
        var next = g
        next.bearing = car.toward(g.bearing, max(step, 0))
        next.view = camera.toward(g.view, max(step, 0))
        return next
    }

    /// A turn of `degrees` on the ground, as the tilted camera draws it.
    static func onScreen(_ degrees: Double) -> Double {
        let a = ((degrees + 540).truncatingRemainder(dividingBy: 360) - 180) * .pi / 180
        return atan2(sin(a), cos(a) * cos(FlightState.mapTilt * .pi / 180)) * 180 / .pi
    }
}
