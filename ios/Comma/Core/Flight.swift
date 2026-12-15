import Foundation

/// One reversible playhead. The car turns until it is seen from behind and lies flat in the map's plane,
/// then the heading marker replaces it.
struct FlightState: Equatable {
    var progress: Double

    static let landing = 0.8
    static let duration = 1.8
    private static let takeoff = 0.04
    /// Degrees the driving map leans back from straight down.
    static let mapTilt = 48.0
    static let restYaw = -38.0
    private static let rearYaw = 90.0
    static let restPitch = 12.0

    private func window(_ start: Double, _ end: Double) -> Double { ((progress - start) / (end - start)).clamped(0, 1) }
    private func curve(_ start: Double, _ end: Double) -> Double {
        let t = window(start, end)
        return t * t * (3 - 2 * t)
    }

    /// Zero velocity and acceleration at both ends, so the car never jerks on takeoff or touchdown.
    private var glide: Double {
        let t = window(Self.takeoff, Self.landing)
        return (t * t * t * (t * (t * 6 - 15) + 10)).clamped(0, 1)
    }

    /// Most of the turn happens right after takeoff; the car then holds its heading while it lands.
    private var turn: Double {
        let t = window(Self.takeoff, Self.landing)
        let s = t * t * (3 - 2 * t)
        return (1 - (1 - s) * (1 - s) * (1 - s)).clamped(0, 1)
    }

    var lift: Double { curve(0, 0.16) }
    var expansion: Double { curve(0.02, 0.74) }
    var orbit: Double { turn }
    var descent: Double { glide }
    var scale: Double { 1 - 0.82 * glide }
    /// The camera ends as far above the car's ground as the map camera is above the streets.
    var pitch: Double { Self.restPitch + (90 - Self.mapTilt - Self.restPitch) * turn }
    var yaw: Double { Self.restYaw + (Self.rearYaw - Self.restYaw) * turn }
    var puck: Double { curve(0.69, Self.landing) }
    var ripple: Double { curve(Self.landing, 1) }
    /// How far the camera has turned from the car's own heading to the road ahead, once the map fills the screen.
    var settle: Double { curve(0.74, 1) }
}
