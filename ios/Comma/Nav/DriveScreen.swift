import SwiftUI

/// The map behind the picker and the drive, and the drive's own controls over it.
struct DriveScreen: View {
    let flight: FlightState
    let reveal: Double
    let frame: Frame
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced
    /// The car never moves up as far as the turn banner.
    private static let raiseMost = 0.3
    private static let overviewLength = 0.8

    var body: some View {
        let state = session.state
        let trip = session.visibleTrip
        let plan = trip?.plan ?? session.preview
        let picker = session.picker
        let panel = picker.bounds.offsetBy(dx: 0, dy: reduced ? 0 : Space.xl * (1 - max(reveal, flight.lift)) + picker.pull)
        let hasPanel = !panel.isEmpty && (reveal > 0 || flight.progress > 0)
        let expanded = reduced && trip != nil ? 1 : flight.expansion
        let awake = state.active != nil && (reduced || flight.progress >= FlightState.landing)
        let router = session.router
        let lifted = router.turns && trip != nil ? TripBar.listHeight(plan, trip) : 0
        let raise = min(lifted, frame.size.height * Self.raiseMost)
        ZStack {
            DriveMap(plan: plan, trip: trip, panel: hasPanel ? panel : .zero, size: frame.size, flight: flight,
                     overview: router.overview ? 1 : 0, raise: raise,
                     drop: CGSize(width: frame.anchor.x - session.stageCenter.x, height: frame.anchor.y - session.stageCenter.y))
                .animation(reduced ? nil : .spring(response: 0.31, dampingFraction: 0.9), value: raise)
                .animation(reduced ? nil : .linear(duration: Self.overviewLength), value: router.overview)
                .background(palette.block)
                .mask { window(hasPanel ? panel : CGRect(origin: .zero, size: frame.size), expanded, hasPanel) }
            if let trip {
                DriveChrome(trip: trip, plan: plan, frame: frame, awake: awake)
            }
        }
        .frame(width: frame.size.width, height: frame.size.height)
        .opacity(reduced && trip != nil ? flight.progress : hasPanel ? max(reveal, flight.lift) : flight.lift)
    }

    /// The picker's window, growing to the whole screen as the car takes off.
    private func window(_ panel: CGRect, _ expansion: Double, _ windowed: Bool) -> some View {
        let t = windowed ? expansion : 1
        let full = CGRect(origin: .zero, size: frame.size)
        let box = CGRect(x: panel.minX + (full.minX - panel.minX) * t, y: panel.minY + (full.minY - panel.minY) * t,
                         width: panel.width + (full.width - panel.width) * t,
                         height: panel.height + (full.height - panel.height) * t)
        return RoundedRectangle(cornerRadius: Space.gutter * (1 - t), style: .continuous)
            .frame(width: box.width, height: box.height)
            .position(x: box.midX, y: box.midY)
            .animation(reduced ? nil : .spring(response: 0.32, dampingFraction: 0.9), value: session.picker.bounds)
    }
}

/// Everything a driver reads or touches over the map. It arrives when the car lands.
struct DriveChrome: View {
    let trip: Trip
    let plan: RoutePlan
    let frame: Frame
    let awake: Bool
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced
    @Environment(\.metric) private var metric
    /// When the destination was last sent to the car, and when the route last asked for a lane.
    @State private var sent = 0
    @State private var lane = LaneClock()
    private static let beat = 0.3

    var body: some View {
        let router = session.router
        let state = session.state
        Ticking(every: Self.beat) { now in
            let g = plan.at(trip.elapsed(now))
            let car = DemoCar.riding(state.current, g)
            let need = g.arrived ? nil : DemoCar.need(g)
            let waited = (now - lane.asked(step: g.step, need: need, now: now)) * trip.pace
            ZStack {
                if awake {
                    VStack(spacing: 0) {
                        Maneuver(g: g)
                        LaneBanner(prompt: lanePrompt(need: need, car: car, waited: waited))
                    }
                    .background(palette.bg, in: RoundedRectangle(cornerRadius: Space.gutter, style: .continuous))
                    .padding(Space.lg)
                    .padding(.top, frame.insets.top)
                    .frame(maxHeight: .infinity, alignment: .top)
                    .transition(reduced ? .opacity : .move(edge: .top).combined(with: .opacity))
                }
                if router.leaving && awake {
                    palette.bg.opacity(0.6).onTapGesture { router.leaving = false }.transition(.opacity)
                }
                if awake {
                    VStack(spacing: 0) {
                        if !router.leaving {
                            MapControls(car: car, overview: router.overview) { router.overview.toggle() }
                                .transition(.opacity)
                        }
                        TripBar(trip: trip, g: g, handoff: handoff(state.current, sinceSent: now - max(sent, trip.started)),
                                bottom: frame.insets.bottom) { sent = Comma.now() }
                    }
                    .frame(maxHeight: .infinity, alignment: .bottom)
                    .transition(reduced ? .opacity : .move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.easeInOut(duration: 0.15), value: router.leaving)
        }
        .animation(reduced ? .easeInOut(duration: 0.2) : .spring(response: 0.3, dampingFraction: 0.8), value: awake)
    }
}

/// Remembers when the route first asked for the lane it wants now; an unanswered request goes quiet.
final class LaneClock {
    private var key = ""
    private var since = 0

    func asked(step: Int, need: Side?, now: Int) -> Int {
        let next = "\(step)|\(need?.word ?? "")"
        if next != key { (key, since) = (next, now) }
        return since
    }
}
