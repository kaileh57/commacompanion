import Foundation

/// Launch arguments that land on one screen: `-screen drives`, `-reset`, `-vehicle 1`, `-theme Amber`,
/// `-pace 8`, `-flight 0.5`, `-at 40`, `-place "Coit Tower"`, `-showcase`.
struct Launch {
    private let values: [String: String]
    let reset: Bool
    let showcase: Bool

    init(_ arguments: [String] = ProcessInfo.processInfo.arguments) {
        var values: [String: String] = [:]
        for (i, name) in arguments.enumerated() where name.hasPrefix("-") && i + 1 < arguments.count {
            values[String(name.dropFirst())] = arguments[i + 1]
        }
        self.values = values
        showcase = arguments.contains("-showcase")
        reset = arguments.contains("-reset") || showcase
    }

    var screen: String? { values["screen"] }
    var vehicle: Int? { values["vehicle"].flatMap { Int($0) } }
    var theme: Theme? { values["theme"].flatMap { name in Theme.allCases.first { $0.rawValue == name.lowercased() } } }
    var pace: Int? { values["pace"].flatMap { Int($0) } }
    var flight: Double? { values["flight"].flatMap { Double($0) } }
    /// Seconds into the drive, for `-screen drive`.
    var seconds: Int { values["at"].flatMap { Int($0) } ?? 0 }
    var place: Place { destinations.first { $0.name == values["place"] } ?? destinations[0] }

    private static let pages: [String: Page] = ["access": .access, "drives": .drives, "places": .places,
                                                "device": .device, "hardware": .device, "theme": .app,
                                                "drives-scroll": .drives]
    /// A sheet and the page it opens over.
    private static let panels: [String: (Panel, Page?)] = [
        "snapshot": (.snapshot, nil), "prime": (.prime, nil), "connection": (.connection, nil), "model": (.model, nil),
        "pair": (.pair, nil), "firehose": (.firehose, .device), "ssh": (.ssh, .device), "network": (.network, .device),
        "reboot": (.reboot, .device), "update": (.update, .device), "signal": (.signal, .access),
        "licenses": (.licenses, .app), "place": (.place, .places),
    ]
    private static let settle = 0.7

    /// Puts the app where the arguments ask, by setting what a tap would set.
    @MainActor
    func apply(to session: Session) {
        let store = session.store
        let router = session.router
        if let theme { store.edit { $0.with { $0.theme = theme } } }
        if let pace, paces.contains(pace) { store.edit { $0.with { $0.pace = pace } } }
        if let vehicle, store.state.fleet.indices.contains(vehicle) { store.edit { $0.select($0.fleet[vehicle].id) } }
        guard let screen else { return }
        func later(_ wait: Double = Self.settle, _ action: @escaping @MainActor () -> Void) {
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(wait))
                action()
            }
        }
        if let page = Self.pages[screen] {
            router.path = [.page(page)]
            if screen == "hardware" { later { router.scroll = DevicePage.hardware } }
            if screen == "drives-scroll" { later { router.scroll = DrivesPage.below } }
        } else if let (panel, page) = Self.panels[screen] {
            if let page { router.path = [.page(page)] }
            router.place = place
            later { router.open(panel) }
        } else {
            drive(screen, session, later)
        }
    }

    @MainActor
    private func drive(_ screen: String, _ session: Session, _ later: (Double, @escaping @MainActor () -> Void) -> Void) {
        let router = session.router
        let drives = session.state.history
        switch screen {
        case "fleet": later(Self.settle) { router.fleet = true }
        case "picker": session.showPicker()
        case "route": session.showPicker(place)
        case "drive", "turns", "overview", "end":
            Task { @MainActor in
                await session.begin(place, secondsIn: seconds, flight: flight)
                router.turns = screen == "turns"
                router.overview = screen == "overview"
                router.leaving = screen == "end"
            }
        case "review", "reviewmap", "files", "more", "queue":
            guard let first = drives.first else { return }
            router.path = [.page(.drives), .review(first.id)]
            router.reviewMap = screen == "reviewmap"
            later(Self.settle) { router.review = ReviewPanel(rawValue: screen) }
        case "filter":
            router.path = [.page(.drives)]
            later(Self.settle) { router.filtering = true }
        default: break
        }
    }
}
