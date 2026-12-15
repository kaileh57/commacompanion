import Foundation

/// A maneuver at one vertex of the line: which way, onto which road, and how the map service words it.
private struct Cue {
    let at: Int
    let turn: Turn
    let road: String
    var spoken: String?
}

/// A turn still ahead: what to do, onto which road, and how far from the car.
struct Step: Equatable {
    let turn: Turn
    let road: String
    let meters: Int
}

final class RoutePlan {
    let place: Place
    let points: [Point]
    private let cues: [Cue]
    private let lengths: [Double]
    private let steps: [Double]
    private let speed: Double
    /// Each stretch's own speed, where the service timed the stretches.
    private let rates: [Double]?
    /// Seconds from the start to each point, on a route with timed stretches.
    private let times: [Double]?
    /// True when the line follows real streets.
    let real: Bool
    let meters: Int
    let durationMs: Int
    /// The road under each stretch of the line.
    let streets: [String]

    private static let cruise = 13.0
    private static let slowest = 4.0
    private static let fastest = 36.0
    private static let mph = 2.23694
    private static let minGap = 0.5
    // The heading is the line from 5 m behind the car to 20 m ahead of it.
    private static let lookBehind = 5.0
    private static let lookAhead = 20.0
    // The camera aims at the road five seconds ahead and leans at most 15 degrees off the car.
    private static let viewSeconds = 5.0
    static let viewLead = 15.0
    private static let viewNear = 60.0
    private static let viewFar = 250.0

    /// `timed` pairs the last point of a stretch with its seconds.
    private init(place: Place, points: [Point], cues: [Cue], first: String, seconds: Int?, timed: [(Int, Int)] = []) {
        self.place = place
        self.points = points
        self.cues = cues
        let lengths = zip(points, points.dropFirst()).map { $0.distance($1) }
        let steps = lengths.reduce(into: [0.0]) { $0.append($0.last! + $1) }
        self.lengths = lengths
        self.steps = steps
        // A real route is driven at its own average speed, so the countdown matches the service's estimate.
        let speed = seconds.map { (steps.last! / Double(max($0, 1))).clamped(Self.slowest, Self.fastest) } ?? Self.cruise
        self.speed = speed
        real = seconds != nil
        meters = Int(steps.last!.rounded())
        // Where the service timed each stretch, the car keeps that stretch's own speed: quick on a freeway, slow in town.
        var rates: [Double]?
        if timed.contains(where: { $0.1 > 0 }) {
            var each = [Double](repeating: speed, count: lengths.count)
            var from = 0
            for (end, time) in timed {
                let to = end.clamped(from, lengths.count)
                if time > 0 && to > from {
                    let rate = ((steps[to] - steps[from]) / Double(time)).clamped(Self.slowest, Self.fastest)
                    for i in from..<to { each[i] = rate }
                }
                from = to
            }
            rates = each
        }
        self.rates = rates
        let times = rates.map { r in lengths.indices.reduce(into: [0.0]) { $0.append($0.last! + lengths[$1] / r[$1]) } }
        self.times = times
        durationMs = Int(((times?.last ?? steps.last! / speed) * 1000).rounded(.up))
        streets = lengths.indices.map { i in cues.last { $0.at >= 1 && $0.at <= i }?.road ?? first }
    }

    /// True before a destination is picked: the plan only says where the car stands.
    var idle: Bool { place.name.isEmpty }
    var bounds: Bounds {
        Bounds(west: points.map(\.x).min()!, south: points.map(\.y).min()!,
               east: points.map(\.x).max()!, north: points.map(\.y).max()!)
    }
    func arrival(_ now: Int) -> Int { now + durationMs }

    private func rate(_ leg: Int) -> Double { rates?[leg] ?? speed }

    /// The last entry of a rising list that is not past `value`.
    private func floor(_ list: [Double], _ value: Double) -> Int {
        var low = 0, high = list.count - 1
        while low < high {
            let mid = (low + high + 1) / 2
            if list[mid] <= value { low = mid } else { high = mid - 1 }
        }
        return low.clamped(0, lengths.count - 1)
    }

    /// Meters along the line after `t` seconds.
    private func covered(_ t: Double) -> Double {
        guard let times else { return min(t * speed, steps.last!) }
        if t * 1000 >= Double(durationMs) { return steps.last! }
        let i = floor(times, t)
        return min(steps[i] + (t - times[i]) * rate(i), steps.last!)
    }

    /// The stretch of the line that holds the point `covered` meters along it.
    private func leg(_ covered: Double) -> Int { floor(steps, covered) }

    private func point(_ covered: Double, _ leg: Int? = nil) -> Point {
        let i = leg ?? self.leg(covered)
        return points[i].interpolate(points[i + 1], (1 - (steps[i + 1] - covered) / lengths[i]).clamped(0, 1))
    }

    /// Which way the car faces. It looks from a little behind to a little ahead, so it never jumps at a corner.
    func heading(_ covered: Double) -> Double {
        let from = point(max(covered - Self.lookBehind, 0))
        let to = point(min(covered + Self.lookAhead, steps.last!))
        let i = leg(covered)
        return from.distance(to) < Self.minGap ? points[i].bearing(to: points[i + 1]) : from.bearing(to: to)
    }

    /// Which way the camera looks: toward the road a few seconds ahead, never far from the car's own heading.
    func view(_ covered: Double, heading: Double) -> Double {
        let reach = (rate(leg(covered)) * Self.viewSeconds).clamped(Self.viewNear, Self.viewFar)
        let from = point(covered)
        let to = point(min(covered + reach, steps.last!))
        if from.distance(to) < Self.minGap { return heading }
        let swing = (from.bearing(to: to) - heading + 540).truncatingRemainder(dividingBy: 360) - 180
        return heading + swing.clamped(-Self.viewLead, Self.viewLead)
    }

    func at(_ time: Int) -> Guidance { at(seconds: Double(time.clamped(0, durationMs)) / 1000) }

    /// The frame at a fractional time, for a camera that follows every display frame.
    func at(seconds: Double) -> Guidance {
        let t = seconds.clamped(0, Double(durationMs) / 1000)
        let covered = covered(t)
        let i = leg(covered)
        let remaining = steps.last! - covered
        let k = cues.firstIndex { $0.at > i } ?? cues.count - 1
        let cue = cues[k]
        let heading = heading(covered)
        return Guidance(
            position: point(covered, i), bearing: heading, turn: cue.turn, road: cue.road,
            nextMeters: Int((steps[cue.at] - covered).rounded(.up)), remaining: Int(remaining.rounded(.up)),
            elapsed: Int(t), leg: i, mph: remaining == 0 ? 0 : Int((rate(i) * Self.mph).rounded()),
            secondsLeft: Int((Double(durationMs) / 1000 - t).rounded(.up)), traveled: Int(covered.rounded()),
            step: k, street: streets[i], spoken: cue.spoken, view: view(covered, heading: heading))
    }

    /// Every turn still ahead of the car, nearest first, ending with the arrival.
    func ahead(_ g: Guidance) -> [Step] {
        cues.dropFirst(g.step).map { Step(turn: $0.turn, road: $0.road, meters: max(Int((steps[$0.at] - Double(g.traveled)).rounded()), 0)) }
    }

    /// The part of the route already behind the car, ending at its current position.
    func driven(_ g: Guidance) -> [Point] { Array(points.prefix(g.leg + 1)) + [g.position] }

    /// The simulated route for a place, unless the map service supplied the real one.
    static func of(_ place: Place, _ route: Route?) -> RoutePlan {
        guard let route else { return forPlace(place) }
        var points: [Point] = []
        var cues: [Cue] = []
        var timed: [(Int, Int)] = []
        for step in route.steps {
            if points.count > 1 { cues.append(Cue(at: points.count - 1, turn: step.turn, road: step.road, spoken: step.spoken)) }
            for p in decodeLine(step.line) where points.isEmpty || points.last!.distance(p) > minGap { points.append(p) }
            timed.append((points.count - 1, step.seconds))
        }
        guard points.count >= 2 else { return forPlace(place) }
        var turns: [Cue] = []
        for cue in cues where cue.at < points.count - 1 {
            if let same = turns.firstIndex(where: { $0.at == cue.at }) { turns[same] = cue } else { turns.append(cue) }
        }
        return RoutePlan(place: place, points: points,
                         cues: turns + [Cue(at: points.count - 1, turn: .arrive, road: place.name)],
                         first: route.steps[0].road, seconds: route.seconds, timed: timed)
    }

    /// No destination yet: a stub of road under the parked car, so a map has somewhere to look.
    static func idle(_ car: Point) -> RoutePlan {
        RoutePlan(place: Place(name: "", detail: ""), points: [car, Point(x: car.x, y: car.y + 1)],
                  cues: [Cue(at: 1, turn: .arrive, road: "")], first: "", seconds: nil)
    }

    static func forPlace(_ place: Place) -> RoutePlan {
        let variant = floorMod(place.variant, 8)
        let east = [1, 2, 4, 5].contains(variant) ? -1.0 : 1.0
        let y = 320.0 + Double(variant % 3) * 160
        let x = east * (480.0 + Double(variant % 4) * 160)
        let last = y + 960 + Double(variant) * 160
        let points = [Point(x: 0, y: 0), Point(x: 0, y: y), Point(x: x, y: y), Point(x: x, y: last),
                      Point(x: 2 * x, y: last), Point(x: 2 * x, y: last + 640)]
        let streets = ["South Van Ness Ave", east > 0 ? "Market Street" : "Mission Street",
                       "Franklin Street", "California Street", place.detail]
        let cues = (1..<points.count - 1).map { j -> Cue in
            let swing = points[j].bearing(to: points[j + 1]) - points[j - 1].bearing(to: points[j])
            let delta = (swing + 540).truncatingRemainder(dividingBy: 360) - 180
            return Cue(at: j, turn: abs(delta) < 25 ? .ahead : delta > 0 ? .right : .left, road: streets[j])
        }
        return RoutePlan(place: place, points: points,
                         cues: cues + [Cue(at: points.count - 1, turn: .arrive, road: place.name)],
                         first: streets[0], seconds: nil)
    }
}
