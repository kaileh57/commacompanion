import SwiftUI

struct PlacesPage: View {
    @Environment(Session.self) private var session
    @State private var query = ""
    @State private var search = PlaceSearch()
    private static let rows = 8

    var body: some View {
        let state = session.state
        let router = session.router
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Entry(text: $query, label: "Search destination")
                if query.trimmingCharacters(in: .whitespaces).isEmpty {
                    SectionLabel("Last location")
                    Item(.locate, state.current.name, coordinates(Session.origin))
                    group("Favorites", state.favorites)
                    group("Recent", state.recent.filter { !state.favorites.contains($0) })
                    group("Nearby", destinations.filter { !state.recent.contains($0) && !state.favorites.contains($0) })
                } else {
                    Color.clear.frame(height: Space.sm)
                    ForEach(state.suggestions(query, limit: Self.rows).with(found: search.found, limit: Self.rows),
                            id: \.place.key) { suggestion in
                        Item(suggestion.source.icon, suggestion.place.name, suggestion.place.detail) {
                            router.preview(suggestion.place)
                        }
                        Rule()
                    }
                }
                SectionLabel("Navigation")
                ToggleRow(icon: .volume, title: "Voice guidance", detail: "System audio",
                          isOn: Binding(get: { state.voice }, set: { on in session.store.edit { $0.with { $0.voice = on } } }))
                Item(.map, "Map", session.mapped ? "Apple Maps" : "Offline city")
            }
            .padding(.horizontal, Space.gutter).padding(.top, Space.sm).padding(.bottom, Space.xl)
        }
        .scrollDismissesKeyboard(.immediately)
        .onChange(of: query) { _, text in
            query = String(text.prefix(80))
            search.type(query)
        }
    }

    @ViewBuilder
    private func group(_ name: String, _ places: [Place]) -> some View {
        if !places.isEmpty {
            SectionLabel(name)
            ForEach(places, id: \.key) { place in
                Item(.pin, place.name, place.detail) { session.router.preview(place) }
                Rule()
            }
        }
    }

    private func coordinates(_ point: Point) -> String {
        func part(_ value: Double, _ plus: String, _ minus: String) -> String {
            String(format: "%.4f° %@", abs(value), value < 0 ? minus : plus)
        }
        return "\(part(point.lat, "N", "S")) · \(part(point.lon, "E", "W"))"
    }
}

/// One place: save it, or drive to it. The route itself is fetched and shown by the picker.
struct PlaceSheet: View {
    let place: Place
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        let state = session.state
        let saved = state.favorites.contains(place)
        let free = state.current.job == nil
        HStack {
            VStack(alignment: .leading, spacing: 0) {
                Line(place.name, .title)
                Line(place.detail, .detail, palette.muted)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            RoundButton(icon: saved ? .starOff : .star, label: saved ? "Remove favorite" : "Save favorite", active: saved) {
                session.store.edit { $0.toggleFavorite(place) }
            }
        }
        .padding(.bottom, Space.lg)
        ActionButton(title: free ? "Drive To" : "Device busy", icon: .navigate) {
            if state.driving { session.store.message = "Drive active" } else { session.showPicker(place) }
        }
        .disabled(!free)
    }
}
