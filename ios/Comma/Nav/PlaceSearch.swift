import MapKit

/// Places the map service knows for a typed query, biased to the city the car is parked in.
@Observable
final class PlaceSearch: NSObject, MKLocalSearchCompleterDelegate {
    private(set) var found: [Place] = []
    @ObservationIgnored private let completer = MKLocalSearchCompleter()
    private static let most = 6

    override init() {
        super.init()
        completer.delegate = self
        completer.region = RouteLookup.city
        completer.resultTypes = [.address, .pointOfInterest]
    }

    func type(_ text: String) {
        let query = tidy(text)
        if query.isEmpty {
            completer.cancel()
            found = []
        } else {
            completer.queryFragment = query
        }
    }

    func completerDidUpdateResults(_ completer: MKLocalSearchCompleter) {
        found = completer.results.prefix(Self.most).map { result in
            Place(name: result.title, detail: result.subtitle.isEmpty ? "Destination" : result.subtitle,
                  variant: floorMod(Int(result.title.javaHash), 8), id: "apple|\(result.title)|\(result.subtitle)")
        }
    }

    func completer(_ completer: MKLocalSearchCompleter, didFailWithError error: Error) { found = [] }
}
