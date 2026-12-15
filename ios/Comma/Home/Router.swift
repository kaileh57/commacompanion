import SwiftUI

enum Page: String, CaseIterable, Hashable {
    case access, drives, places, device, app
    var label: String {
        switch self {
        case .access: "Car Access"
        case .drives: "Drives"
        case .places: "Location & Nav"
        case .device: "Device & Connect"
        case .app: "Theme & App"
        }
    }
    var icon: Icon {
        switch self {
        case .access: .car
        case .drives: .drives
        case .places: .pin
        case .device: .device
        case .app: .settings
        }
    }
}

enum Destination: Hashable {
    case page(Page)
    case review(String)
}

enum Panel: String {
    case connection, snapshot, prime, model, firehose, pair, ssh, reboot, update, network, signal, place, licenses
}

enum ReviewPanel: String { case files, more, queue }

/// Where the user is: the pushed pages, the open sheet, and the few flags a screen shares with its parent.
@Observable
final class Router {
    var path: [Destination] = []
    var panel: Panel?
    /// The sheet's contents stay while it slides away.
    private(set) var shown = Panel.connection
    var signal = 0
    var place = destinations[0]
    var fleet = false
    var filtering = false
    var review: ReviewPanel?
    var reviewMap = false
    var turns = false
    var overview = false
    var leaving = false
    /// A place a page should scroll to, once.
    var scroll: String?

    func open(_ next: Panel) {
        shown = next
        panel = next
    }

    func preview(_ place: Place) {
        self.place = place
        open(.place)
    }

    func home() {
        panel = nil
        path = []
    }
}
