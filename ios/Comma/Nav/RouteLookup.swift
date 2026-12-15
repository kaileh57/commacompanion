import MapKit

/// The real route from the parked car to a place, as Apple's map service gives it.
enum RouteLookup {
    static let parked = CLLocationCoordinate2D(latitude: Session.origin.lat, longitude: Session.origin.lon)
    /// The search area: the city around the parked car.
    static let city = MKCoordinateRegion(center: parked, latitudinalMeters: 30_000, longitudinalMeters: 30_000)
    /// Seconds a highway route may take longer than the fastest one and still be chosen.
    private static let highwayAllowance: TimeInterval = 120

    @MainActor
    static func route(to place: Place) async -> Route? {
        guard let destination = await find(place) else { return nil }
        let request = MKDirections.Request()
        request.source = MKMapItem(placemark: MKPlacemark(coordinate: parked))
        request.destination = destination
        request.transportType = .automobile
        // openpilot drives best on a highway, so a highway route wins when it costs no more than two minutes.
        // Without this rule the same trip flips between roads from run to run.
        request.requestsAlternateRoutes = true
        guard let routes = try? await MKDirections(request: request).calculate().routes,
              let fastest = routes.map(\.expectedTravelTime).min() else { return nil }
        let close = routes.filter { $0.expectedTravelTime <= fastest + highwayAllowance }
            .sorted { $0.expectedTravelTime < $1.expectedTravelTime }
        guard let route = close.first(where: \.hasHighways) ?? close.first else { return nil }
        return convert(route)
    }

    @MainActor
    private static func find(_ place: Place) async -> MKMapItem? {
        for query in ["\(place.name), \(place.detail)", place.name] {
            let request = MKLocalSearch.Request()
            request.naturalLanguageQuery = query
            request.region = city
            if let item = try? await MKLocalSearch(request: request).start().mapItems.first { return item }
        }
        return nil
    }

    /// MapKit words the maneuver that ends each step; the app keeps the one that begins each stretch.
    /// A step has a length but no time, so the drive runs at the trip's average speed.
    private static func convert(_ route: MKRoute) -> Route? {
        var steps: [RouteStep] = []
        var road = "South Van Ness Ave"
        var before = ""
        for step in route.steps {
            let count = step.polyline.pointCount
            if count > 1 {
                var points = [CLLocationCoordinate2D](repeating: CLLocationCoordinate2D(), count: count)
                step.polyline.getCoordinates(&points, range: NSRange(location: 0, length: count))
                road = Self.road(before) ?? road
                steps.append(RouteStep(line: encodeLine(points.map { (lat: $0.latitude, lon: $0.longitude) }),
                                       turn: turn(before), road: road, spoken: before.isEmpty ? nil : before))
            }
            if !step.instructions.isEmpty { before = step.instructions }
        }
        guard !steps.isEmpty else { return nil }
        return Route(steps: steps, seconds: Int(route.expectedTravelTime))
    }

    private static func turn(_ words: String) -> Turn {
        let text = words.lowercased()
        if text.contains("left") || text.contains("u-turn") { return .left }
        return text.contains("right") ? .right : .ahead
    }

    private static func road(_ words: String) -> String? {
        for marker in [" onto ", " on ", " toward "] {
            if let range = words.range(of: marker, options: .backwards) {
                let name = words[range.upperBound...].trimmingCharacters(in: CharacterSet(charactersIn: ". "))
                if !name.isEmpty { return name }
            }
        }
        return nil
    }
}
