import Foundation

/// What the car says about itself right now. Live and never saved: the demo derives it from the clock.
enum Pilot {
    case off, ready, engaged, overriding
    var label: String {
        switch self {
        case .off: "Parked"
        case .ready: "Manual"
        case .engaged: "Engaged"
        case .overriding: "Overriding"
        }
    }
}

enum Side { case left, right; var word: String { self == .left ? "left" : "right" } }
enum LaneStage { case off, waiting, changing }

struct CarLive: Equatable {
    var onroad = false
    var pilot = Pilot.off
    var mph = 0
    var blinker: Side?
    var blindSpot: Side?
    var lane = LaneStage.off
    /// Below zero the car never changes lanes; zero waits for a nudge on the wheel.
    var laneTimer = 0

    static let laneChangeMph = 20
    var engaged: Bool { pilot == .engaged || pilot == .overriding }
    /// One word for a car seen from outside a ride.
    var status: String { !onroad ? "Parked" : engaged ? pilot.label : "Driving" }
    var changesLanes: Bool { engaged && laneTimer >= 0 && mph >= Self.laneChangeMph }
}

enum Tone { case plain, active, warn }

/// What to tell the driver about a lane change. The phone can never start one.
struct LanePrompt: Equatable {
    enum Kind { case keep, signal, nudge, waiting, blocked, changing }
    let kind: Kind
    let side: Side
    var text: String {
        switch kind {
        case .keep: "Keep \(side.word)"
        case .signal: "Signal \(side.word)"
        case .nudge: "Nudge wheel"
        case .waiting: "Changing soon"
        case .blocked: "Car in blind spot"
        case .changing: "Changing lanes"
        }
    }
    var tone: Tone { kind == .keep ? .plain : kind == .blocked ? .warn : .active }
}

/// A request to signal that has gone unanswered this long becomes a plain instruction.
let laneIgnoreMs = 12_000

func lanePrompt(need: Side?, car: CarLive, waited: Int = 0) -> LanePrompt? {
    if let signal = car.blinker, car.changesLanes {
        if car.lane == .changing { return LanePrompt(kind: .changing, side: signal) }
        if car.blindSpot == signal { return LanePrompt(kind: .blocked, side: signal) }
        if car.lane == .waiting { return LanePrompt(kind: car.laneTimer == 0 ? .nudge : .waiting, side: signal) }
        if need == signal { return LanePrompt(kind: car.laneTimer == 0 ? .nudge : .waiting, side: signal) }
        return need.map { LanePrompt(kind: .signal, side: $0) }
    }
    guard let need else { return nil }
    return LanePrompt(kind: car.changesLanes && waited < laneIgnoreMs ? .signal : .keep, side: need)
}

/// Where the destination stands on its way to the car. The ride never waits for it.
enum Handoff {
    case sending, onCar, failed, phone
    var label: String {
        switch self {
        case .sending: "Sending"
        case .onCar: "On car"
        case .failed: "Not sent"
        case .phone: "Phone only"
        }
    }
}

extension VehicleState {
    /// Navigation on the device arrived after the release branch was cut.
    var navigates: Bool { branch != "release" }
}

extension ConnectionState {
    /// How long a destination takes to reach the car, or to give up trying.
    var sendMs: Int {
        switch self {
        case .local: 1_200
        case .lte: 3_600
        case .offline: 4_000
        }
    }
}

func handoff(_ car: VehicleState, sinceSent: Int) -> Handoff {
    if !car.navigates { return .phone }
    if sinceSent < car.connection.sendMs { return .sending }
    return car.online ? .onCar : .failed
}

/// The demo car. A real device replaces this with its own messages.
enum DemoCar {
    private static let engageS = 8, cornerM = 30, askM = 600, signalM = 520, blockedM = 470, changeM = 430, doneM = 360
    private static let cruiseMph = 64
    // The distances above are for a car at this speed. A faster car starts sooner, so a lane change takes as long.
    private static let pacedMph = 29

    /// The distance to the next turn as the lane change sees it: shorter on a fast road.
    private static func approach(_ g: Guidance) -> Int { g.mph > pacedMph ? g.nextMeters * pacedMph / g.mph : g.nextMeters }

    private static func side(_ g: Guidance) -> Side? { g.turn == .left ? .left : g.turn == .right ? .right : nil }

    /// The side the route wants the car on before its next turn.
    static func need(_ g: Guidance) -> Side? { approach(g) > doneM && approach(g) <= askM ? side(g) : nil }

    /// Parked cars are parked; the second demo car is out driving with openpilot engaged and no ride.
    static func parked(_ car: VehicleState) -> CarLive {
        car.id == Garage.demo[1].id && car.online
            ? CarLive(onroad: true, pilot: .engaged, mph: cruiseMph, laneTimer: 3) : CarLive()
    }

    static func riding(_ car: VehicleState, _ g: Guidance) -> CarLive {
        if g.arrived { return CarLive(onroad: true, pilot: .ready) }
        let side = side(g)
        let pilot: Pilot = g.elapsed < engageS ? .ready : side != nil && g.nextMeters < cornerM ? .overriding : .engaged
        let m = approach(g)
        let acting = side != nil && pilot == .engaged && m > doneM && m <= signalM
        // Every second lane change meets a car in the blind spot first, on cars that can see one.
        let blocked = acting && car.params.blindSpot && g.step % 2 == 1 && m > changeM && m <= blockedM
        return CarLive(onroad: true, pilot: pilot, mph: g.mph, blinker: acting ? side : nil,
                       blindSpot: blocked ? side : nil, lane: !acting ? .off : m <= changeM ? .changing : .waiting,
                       laneTimer: car.params.longitudinal == "openpilot" ? 3 : 0)
    }
}
