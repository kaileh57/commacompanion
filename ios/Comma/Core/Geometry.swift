import Foundation

/// Local east/north coordinates. `y` is in meters; `x` is in meters at the latitude of the demo city.
struct Point: Equatable {
    var x: Double
    var y: Double

    static let lat0 = 37.7704
    static let lon0 = -122.4172
    private static let north = 111_195.0
    private static let east = 87_911.0
    private static let level = cos(lat0 * .pi / 180)

    var lat: Double { Self.lat0 + y / Self.north }
    var lon: Double { Self.lon0 + x / Self.east }

    static func at(lat: Double, lon: Double) -> Point { Point(x: (lon - lon0) * east, y: (lat - lat0) * north) }
    /// How wide one unit of `x` really is at `y`.
    static func stretch(_ y: Double) -> Double { cos((lat0 + y / north) * .pi / 180) / level }

    func interpolate(_ other: Point, _ t: Double) -> Point { Point(x: x + (other.x - x) * t, y: y + (other.y - y) * t) }
    private func eastTo(_ other: Point) -> Double { (other.x - x) * Self.stretch((y + other.y) / 2) }
    func bearing(to other: Point) -> Double { atan2(eastTo(other), other.y - y) * 180 / .pi }
    func distance(_ other: Point) -> Double { hypot(eastTo(other), other.y - y) }
}

enum Turn: String, Codable {
    case left, right, ahead, arrive
    var cue: String {
        switch self {
        case .left: "Turn left"
        case .right: "Turn right"
        case .ahead: "Continue"
        case .arrive: "Arrive"
        }
    }
}

/// One stretch of a real route: its line in the encoded polyline format, and the maneuver that begins it.
struct RouteStep: Codable, Equatable {
    var line: String
    var turn: Turn
    var road: String
    var spoken: String?
    /// How long the service expects this stretch to take, or 0 when it did not say.
    var seconds = 0
}

/// A route along real streets, as the map service returned it. It is saved with the trip it belongs to.
struct Route: Codable, Equatable {
    var steps: [RouteStep]
    var seconds: Int
}

private let precision = 1e5

/// Reads the encoded polyline format: signed five-bit chunks of latitude and longitude deltas.
func decodeLine(_ text: String) -> [Point] {
    let bytes = Array(text.utf8)
    var points: [Point] = []
    var i = 0, lat = 0, lon = 0
    func next() -> Int {
        var shift = 0, value = 0, chunk = 0
        repeat {
            chunk = Int(bytes[i]) - 63
            i += 1
            value |= (chunk & 0x1f) << shift
            shift += 5
        } while chunk >= 0x20 && i < bytes.count
        return value & 1 != 0 ? ~(value >> 1) : value >> 1
    }
    while i < bytes.count {
        lat += next()
        if i >= bytes.count { break }
        lon += next()
        points.append(.at(lat: Double(lat) / precision, lon: Double(lon) / precision))
    }
    return points
}

/// Writes the encoded polyline format from latitude and longitude pairs.
func encodeLine(_ coordinates: [(lat: Double, lon: Double)]) -> String {
    var out = [UInt8]()
    var last = (0, 0)
    func put(_ delta: Int) {
        var value = delta < 0 ? ~(delta << 1) : delta << 1
        while value >= 0x20 {
            out.append(UInt8((0x20 | (value & 0x1f)) + 63))
            value >>= 5
        }
        out.append(UInt8(value + 63))
    }
    for c in coordinates {
        let lat = Int((c.lat * precision).rounded()), lon = Int((c.lon * precision).rounded())
        put(lat - last.0)
        put(lon - last.1)
        last = (lat, lon)
    }
    return String(decoding: out, as: UTF8.self)
}

struct Guidance: Equatable {
    var position: Point
    var bearing: Double
    var turn: Turn
    var road: String
    var nextMeters: Int
    var remaining: Int
    var elapsed: Int
    var leg: Int
    var mph: Int
    var secondsLeft: Int
    var traveled: Int
    /// Counts maneuvers, where `leg` counts stretches of the line. `street` is the road under the car.
    var step: Int
    var street: String
    var spoken: String?
    /// Which way a following camera looks. It leans into a coming turn before the car gets there.
    var view: Double

    var arrived: Bool { remaining == 0 }
}

/// Route extent in local meters, for fitting a preview camera.
struct Bounds {
    var west: Double, south: Double, east: Double, north: Double
    var center: Point { Point(x: (west + east) / 2, y: (south + north) / 2) }
}
