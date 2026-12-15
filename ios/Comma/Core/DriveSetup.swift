import Foundation

enum Source { case recent, favorite, nearby, custom }

struct Suggestion: Equatable {
    let place: Place
    let source: Source
}

func tidy(_ text: String) -> String {
    let words = text.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    return String(words.prefix(DriveSetup.maxQuery))
}

/// A destination with no known match. The variant selects one of the demo routes, stably per name.
func customPlace(_ text: String, detail: String = "Custom destination") -> Place {
    let name = tidy(text)
    return Place(name: name, detail: detail, variant: floorMod(Int(name.lowercased().javaHash), 8))
}

/// Lower is better. Nil means no match. Every typed word has to appear somewhere.
private func rank(_ place: Place, _ query: String, _ words: [String]) -> Int? {
    let name = place.name.lowercased()
    let all = "\(name) \(place.detail.lowercased())"
    if name.hasPrefix(query) { return 0 }
    let parts = name.split(separator: " ")
    if words.allSatisfy({ w in parts.contains { $0.hasPrefix(w) } }) { return 1 }
    if words.allSatisfy(name.contains) { return 2 }
    if words.allSatisfy(all.contains) { return 3 }
    return nil
}

extension CompanionState {
    /// Destinations for the picker and for Location & Nav, best first. A blank query lists recent, favorite,
    /// then nearby places. A typed query ends with the text itself unless a place carries that exact name.
    func suggestions(_ query: String = "", limit: Int = 8) -> [Suggestion] {
        var seen = Set<Place>()
        let pool = (recent.map { Suggestion(place: $0, source: .recent) }
            + favorites.map { Suggestion(place: $0, source: .favorite) }
            + destinations.map { Suggestion(place: $0, source: .nearby) }).filter { seen.insert($0.place).inserted }
        let text = tidy(query).lowercased()
        if text.isEmpty { return Array(pool.prefix(limit)) }
        let words = text.split(separator: " ").map(String.init)
        let matches = pool.compactMap { s in rank(s.place, text, words).map { ($0, s) } }
            .enumerated().sorted { ($0.element.0, $0.offset) < ($1.element.0, $1.offset) }.map(\.element.1)
        if matches.contains(where: { $0.place.name.lowercased() == text }) { return Array(matches.prefix(limit)) }
        let typed = Suggestion(place: customPlace(query), source: .custom)
        return Array((matches.prefix(max(limit - 1, 1)) + [typed]).prefix(limit))
    }
}

extension Array where Element == Suggestion {
    /// Places already known stay on top. Places the map service found replace the typed-text fallback.
    func with(found: [Place], limit: Int) -> [Suggestion] {
        if found.isEmpty { return Array(prefix(limit)) }
        let known = filter { $0.source != .custom }.prefix(limit / 2)
        let fresh = found.filter { f in !known.contains { $0.place.name.caseInsensitiveCompare(f.name) == .orderedSame } }
        return Array((known + fresh.map { Suggestion(place: $0, source: .nearby) }).prefix(limit))
    }
}

/// The Start Drive picker. Transient: the trip itself only begins when the state accepts the target.
struct DriveSetup: Equatable {
    static let maxQuery = 72
    var query = ""
    var choice: Place?

    func type(_ text: String) -> DriveSetup { DriveSetup(query: String(text.prefix(Self.maxQuery)), choice: nil) }
    func choose(_ place: Place) -> DriveSetup { DriveSetup(query: place.name, choice: place) }

    /// A drive can be set up: the car is not already on one and the device is not busy.
    func free(_ state: CompanionState) -> Bool { !state.driving && state.current.job == nil }
    /// A drive can start: a place has been picked. Typed text alone is not a destination.
    func ready(_ state: CompanionState) -> Bool { choice != nil && free(state) }
}
