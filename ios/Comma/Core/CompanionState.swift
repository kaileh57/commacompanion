import Foundation

/// The speeds a demo drive can run at; the car itself is not there to set the pace.
let paces = [1, 2, 4, 8]
let fastPace = 4

/// Persisted state. Every mutation is a pure transformation, including time-based transitions.
struct CompanionState: Codable, Equatable, Copyable {
    var createdAt = 0
    var fleet = Garage.demo
    var selected = Garage.demo[0].id
    var theme = Theme.obsidian
    var voice = true
    var haptics = true
    var metric = false
    var reducedMotion = false
    /// How many times faster than the clock a demo drive runs.
    var pace = fastPace
    var recent: [Place] = []
    var favorites = [destinations[0], destinations[1]]
    var drives: [Drive] = []
    var active: Trip?

    var current: VehicleState { fleet.first { $0.id == selected } ?? fleet[0] }
    var driving: Bool { active != nil }
    var history: [Drive] { drives.filter { $0.vehicleId == selected } }
    /// The selected car's lifetime figures, as the device reports them.
    var totals: Totals {
        let h = history
        return Totals(meters: h.reduce(0) { $0 + $1.meters }, drives: h.count, seconds: h.reduce(0) { $0 + $1.durationSec })
    }

    func select(_ id: String) -> CompanionState {
        driving || !fleet.contains { $0.id == id } ? self : with { $0.selected = id }
    }

    func pair(_ device: VehicleState) -> CompanionState {
        driving || fleet.contains { $0.id == device.id } ? self : with { $0.fleet.append(device); $0.selected = device.id }
    }

    func vehicle(_ change: (inout VehicleState) -> Void) -> CompanionState {
        driving ? self : with { $0.fleet = fleet.map { $0.id == selected ? $0.with(change) : $0 } }
    }

    func updateDrive(_ id: String, _ change: (inout Drive) -> Void) -> CompanionState {
        driving ? self : with { $0.drives = drives.map { $0.id == id && $0.vehicleId == selected ? $0.with(change) : $0 } }
    }

    func toggleFavorite(_ place: Place) -> CompanionState {
        if driving { return self }
        return with {
            if let i = favorites.firstIndex(of: place) { $0.favorites.remove(at: i) }
            else { $0.favorites = Array((favorites + [place]).suffix(20)) }
        }
    }

    func start(_ place: Place, _ now: Int, route: Route? = nil) -> CompanionState {
        if driving || current.job != nil { return self }
        var seen = Set<Place>()
        return with {
            $0.active = Trip(vehicleId: selected, destination: place, started: now, route: route,
                             pace: pace.clamped(paces.first!, paces.last!))
            $0.recent = Array(([place] + recent).filter { seen.insert($0).inserted }.prefix(8))
        }
    }

    func finish(_ now: Int) -> CompanionState {
        guard let trip = active else { return self }
        let frame = trip.frame(now)
        let drive = Drive(id: "\(trip.vehicleId)-\(trip.started)", vehicleId: trip.vehicleId, title: trip.destination.name,
                          timestamp: trip.started, meters: frame.traveled, durationSec: max(frame.elapsed, 1),
                          engagement: 88, origin: trip.plan.at(0).street, route: trip.route)
        return with { $0.active = nil; $0.drives = [drive] + drives }
    }

    func settle(_ now: Int) -> CompanionState { with { $0.fleet = fleet.map { $0.settle(now) } } }

    /// When the next timed change is due, if any work is in flight.
    var deadline: Int? {
        fleet.flatMap { v in
            [v.job.map { $0.start + $0.duration }, v.files.deadline(),
             v.upload.started.map { $0 + Upload.total - v.upload.uploaded }].compactMap { $0 }
        }.min()
    }

    var valid: Bool {
        !fleet.isEmpty && Set(fleet.map(\.id)).count == fleet.count && fleet.contains { $0.id == selected }
            && (active == nil || active!.vehicleId == selected) && fleet.allSatisfy { $0.job == nil || $0.job!.duration > 0 }
    }
}
