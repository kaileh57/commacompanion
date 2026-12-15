import Foundation

/// `id` is the map service's own name for a real place. Built-in and typed destinations have none.
struct Place: Codable, Hashable {
    var name: String
    var detail: String
    var variant = 0
    var id: String?
    /// One row per place: two branches on the same street share a name and a detail, never an id.
    var key: String { id ?? "\(name)|\(detail)|\(variant)" }
}

let destinations = [
    Place(name: "Ferry Building", detail: "Embarcadero", variant: 0),
    Place(name: "Golden Gate Park", detail: "Sunset District", variant: 1),
    Place(name: "Ocean Beach", detail: "Great Highway", variant: 2),
    Place(name: "Mission Dolores", detail: "16th Street", variant: 3),
    Place(name: "Twin Peaks", detail: "Twin Peaks Blvd", variant: 4),
    Place(name: "Presidio", detail: "Lincoln Blvd", variant: 5),
    Place(name: "Coit Tower", detail: "Telegraph Hill", variant: 6),
    Place(name: "Oracle Park", detail: "King Street", variant: 7),
]

/// Plans are built once: a playhead asks for a point on one every frame.
private enum PlanCache {
    static var plans: [String: RoutePlan] = [:]
    static let lock = NSLock()
    static func plan(_ key: String, _ build: () -> RoutePlan) -> RoutePlan {
        lock.lock()
        defer { lock.unlock() }
        if let known = plans[key] { return known }
        let plan = build()
        plans[key] = plan
        return plan
    }
}

struct Trip: Codable, Equatable {
    var vehicleId: String
    var destination: Place
    var started: Int
    var route: Route?
    /// How many times faster than the clock this drive runs. Fixed when it starts.
    var pace = 1

    var plan: RoutePlan { PlanCache.plan("trip|\(vehicleId)|\(started)") { .of(destination, route) } }
    /// Time along the route. A demo drive may run ahead of the clock, so its whole length can be seen quickly.
    func elapsed(_ now: Int) -> Int { ((now - started) * pace).clamped(0, plan.durationMs) }
    /// The same playhead in seconds, for a camera that moves on every display frame.
    func seconds(at date: Date) -> Double {
        ((date.timeIntervalSince1970 - Double(started) / 1000) * Double(pace)).clamped(0, Double(plan.durationMs) / 1000)
    }
    func frame(_ now: Int) -> Guidance { plan.at(elapsed(now)) }
}

struct Drive: Codable, Equatable, Identifiable, Copyable {
    var id: String
    var vehicleId: String
    var title: String
    var timestamp: Int
    var meters: Int
    var durationSec: Int
    var engagement: Int
    var preserve = false
    var bookmarks: [Int] = []
    var positionMs = 0
    /// Where the drive began. `title` is where it ended.
    var origin = ""
    /// Anyone with the link can watch it.
    var isPublic = false
    /// The real streets it followed, when it followed any.
    var route: Route?

    var ended: Int { timestamp + durationSec * 1000 }
    var durationMs: Int { durationSec * 1000 }
    var plan: RoutePlan {
        PlanCache.plan("drive|\(id)") { .of(destinations.first { $0.name == title } ?? customPlace(title), route) }
    }
}

struct Totals { var meters: Int, drives: Int, seconds: Int }

extension Array where Element == Drive {
    /// Drives that began in a span of time, either end open.
    func within(from: Int? = nil, to: Int? = nil) -> [Drive] {
        filter { (from == nil || $0.timestamp >= from!) && (to == nil || $0.timestamp <= to!) }
    }
}

func seedDrives(_ now: Int) -> [Drive] {
    let distances = [11200, 23860, 7110, 18324, 36985, 4960, 13724, 16412]
    let engagement = [94, 82, 96, 87, 91, 68, 98, 88]
    return Garage.demo.enumerated().flatMap { index, v in
        destinations.indices.map { i in
            let n = (index * 3 + i) % destinations.count
            return Drive(id: "\(v.id)-\(i)", vehicleId: v.id, title: destinations[n].name,
                         timestamp: now - (i * 49_200 + 3400 + index * 112) * 1000, meters: distances[n],
                         durationSec: distances[n] / 12, engagement: engagement[n], preserve: i == 2,
                         bookmarks: i == 0 ? [7400] : [], origin: destinations[(n + 3) % destinations.count].name)
        }
    }
}

/// Normalized across the camera excerpt. All lenses share a time base.
enum Timeline {
    static let clipMs = 16_000
    static func mph(at time: Int) -> Int {
        let f = Double(Float(time) / Float(clipMs))
        return Int((37 + sin(f * 9) * 6).rounded())
    }
}
