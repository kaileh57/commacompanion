import SwiftUI

/// The destination panel under Start Drive. Only a confirmed setup becomes a persisted trip.
@Observable
final class DrivePicker {
    var open = false
    var setup = DriveSetup()
    /// The map's window inside the panel, in the root coordinate space.
    var bounds = CGRect.zero
    /// True while the real route to the chosen place is still being fetched.
    var searching = false
    /// How far the open panel has been dragged down.
    var pull: CGFloat = 0

    /// Closed, the button opens the picker. Open, it starts the drive once a place is picked and routed.
    func startable(_ state: CompanionState) -> Bool {
        open ? setup.ready(state) && !searching : setup.free(state)
    }
}

/// What the screens share: the saved state, where the user is, and the drive that is being set up or flown.
@Observable
final class Session {
    let store: Store
    let router = Router()
    let picker = DrivePicker()
    let keyboard = Keyboard()
    /// The flight's playhead and the picker's reveal. Views read them through `Motion`, which animates them.
    var progress = 0.0
    var reveal = 0.0
    private(set) var visibleTrip: Trip?
    private(set) var flying = false
    private(set) var preview = RoutePlan.idle(Session.origin)
    /// False once the map service could not be reached; the demo streets stand in.
    private(set) var mapped = true
    var stageCenter = CGPoint.zero
    /// The keyboard's height when the drive started. The system closes it during the flight.
    private(set) var heldKeyboard: CGFloat = 0
    @ObservationIgnored var reduced = false
    @ObservationIgnored private var route: Route?
    @ObservationIgnored private var lookup: Task<Void, Never>?
    @ObservationIgnored private var landing: Task<Void, Never>?

    /// Where the parked car stands. The app never asks where the phone is.
    static let origin = Point(x: 0, y: 0)
    private static let reducedLength = 0.19

    init(store: Store) {
        self.store = store
        if let trip = store.state.active {
            visibleTrip = trip
            progress = 1
        }
    }

    var state: CompanionState { store.state }

    func showPicker(_ place: Place? = nil) {
        router.home()
        picker.bounds = .zero
        picker.setup = place.map { DriveSetup().choose($0) } ?? DriveSetup()
        picker.open = true
        retarget()
        withAnimation(reduced ? .linear(duration: 0.155) : .spring(response: 0.35, dampingFraction: 1)) { reveal = 1 }
    }

    func dismissPicker() {
        hideKeyboard()
        picker.open = false
        withAnimation(reduced ? .linear(duration: 0.155) : .spring(response: 0.35, dampingFraction: 1)) { reveal = 0 }
    }

    func type(_ text: String) {
        guard text != picker.setup.query else { return }
        picker.setup = picker.setup.type(text)
        retarget()
    }

    func choose(_ place: Place) {
        hideKeyboard()
        picker.setup = picker.setup.choose(place)
        retarget()
    }

    /// Nothing is a destination until a row is picked, so half-typed text never fetches a route.
    private func retarget() {
        lookup?.cancel()
        route = nil
        guard let target = picker.setup.choice else {
            preview = .idle(Self.origin)
            picker.searching = false
            return
        }
        preview = .of(target, nil)
        picker.searching = true
        lookup = Task { @MainActor in
            let found = await RouteLookup.route(to: target)
            guard !Task.isCancelled else { return }
            route = found
            mapped = found != nil
            if let found { preview = .of(target, found) }
            picker.searching = false
        }
    }

    /// The Start Drive button: it opens the picker, then starts the drive the picker set up.
    func primary() {
        if picker.open { start() } else if state.driving { resume() } else { showPicker() }
    }

    private func start() {
        guard let place = picker.setup.choice, picker.setup.ready(state), !picker.searching else { return }
        heldKeyboard = keyboard.height
        hideKeyboard()
        router.home()
        store.edit { $0.start(place, now(), route: route) }
        resume()
    }

    private func resume() {
        guard let trip = state.active else { return }
        visibleTrip = trip
        fly(to: 1)
    }

    func end() {
        store.edit { $0.finish(now()) }
        router.leaving = false
        router.turns = false
        router.overview = false
        // Leaving a drive starts from touchdown; the arrival ripple has nothing to rewind.
        if progress > FlightState.landing { progress = FlightState.landing }
        DispatchQueue.main.async { self.fly(to: 0) }
    }

    private func fly(to target: Double) {
        landing?.cancel()
        let span = abs(target - progress)
        let length = span * (reduced ? Self.reducedLength : FlightState.duration)
        flying = true
        if target == 1 {
            Haptics.tap()
            let wait = max(FlightState.landing - progress, 0) / max(span, 0.001) * length
            landing = Task { @MainActor in
                try? await Task.sleep(for: .seconds(wait))
                if !Task.isCancelled { Haptics.land() }
            }
        }
        withAnimation(.linear(duration: length)) { progress = target } completion: { [self] in
            guard progress == target else { return }
            flying = false
            picker.open = false
            reveal = 0
            if target == 0 { visibleTrip = nil }
        }
    }

    /// Lands in a drive that is already under way, for a launch that asks for one.
    func begin(_ place: Place, secondsIn: Int, flight: Double?) async {
        let found = await RouteLookup.route(to: place)
        store.edit { state in
            let started = now() - secondsIn * 1000 / max(state.pace, 1)
            return state.with { $0.active = nil }.start(place, started, route: found)
        }
        visibleTrip = state.active
        progress = flight ?? 1
    }

    private func hideKeyboard() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    }
}

/// The software keyboard's height over the bottom of the screen.
@Observable
final class Keyboard {
    private(set) var height: CGFloat = 0
    @ObservationIgnored private var token: NSObjectProtocol?

    init() {
        token = NotificationCenter.default.addObserver(forName: UIResponder.keyboardWillChangeFrameNotification,
                                                       object: nil, queue: .main) { [weak self] note in
            guard let frame = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect,
                  let screen = (note.object as? UIScreen)?.bounds.height else { return }
            withAnimation(.spring(response: 0.35, dampingFraction: 1)) { self?.height = max(screen - frame.minY, 0) }
        }
    }
}
