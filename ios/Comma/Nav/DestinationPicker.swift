import SwiftUI

/// The panel under Start Drive: a search field, a few suggestions, and a window onto the map.
struct DestinationPicker: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced
    @Environment(\.metric) private var metric
    @State private var search = PlaceSearch()
    private static let rows = 4

    var body: some View {
        let picker = session.picker
        let setup = picker.setup
        let plan = session.preview
        GeometryReader { geo in
            let gap = geo.size.height < Space.row * 6 ? Space.sm : Space.lg
            let available = geo.size.height - Space.button - gap * 2 - Space.hit
            let capacity = Int((available - Space.row * 2) / Space.row).clamped(1, Self.rows)
            let suggestions = setup.choice != nil ? [] : Array(session.state.suggestions(setup.query, limit: Self.rows)
                .with(found: search.found, limit: Self.rows).prefix(capacity))
            let rows = Space.row * CGFloat(suggestions.count)
            VStack(spacing: 0) {
                HStack(spacing: Space.sm) {
                    SearchAddress(setup: setup) { suggestions.first.map { session.choose($0.place) } }
                    RoundButton(icon: .chevronDown, label: "Close picker", filled: false) { session.dismissPicker() }
                }
                Color.clear.frame(height: gap)
                VStack(spacing: 0) {
                    ForEach(suggestions, id: \.place.key) { suggestion in
                        SuggestionRow(suggestion: suggestion) { session.choose(suggestion.place) }
                            .transition(.opacity)
                    }
                }
                .frame(height: rows, alignment: .top).clipped()
                Color.clear.frame(height: min(rows, gap))
                // A measured window. One live map is kept behind both this slot and the flight.
                Color.clear.frame(maxWidth: .infinity, maxHeight: .infinity)
                    .onGeometryChange(for: CGRect.self) { $0.frame(in: .named(Frame.space)) } action: { box in
                        if picker.open && !session.state.driving && box.height > 0 { picker.bounds = box }
                    }
                    .accessibilityLabel(plan.idle ? "Map" : "Preview route to \(plan.place.name)")
                Ticking(every: 15) { now in
                    Line(summary(plan, now), .label, palette.muted).contentTransition(.opacity)
                }
                .frame(height: plan.idle ? Space.lg : Space.hit)
            }
            .animation(reduced ? nil : .spring(response: 0.32, dampingFraction: 0.9), value: suggestions.count)
            .animation(reduced ? nil : .easeInOut(duration: 0.15), value: plan.idle)
        }
        .onChange(of: setup.query, initial: true) { _, text in search.type(setup.choice == nil ? text : "") }
    }

    private func summary(_ plan: RoutePlan, _ now: Int) -> String {
        if plan.idle { return "" }
        if session.picker.searching { return "Routing" }
        let minutes = (plan.durationMs + 59_999) / 60_000
        return "\(distance(plan.meters, metric: metric))  ·  \(duration(minutes * 60))  ·  \(date(plan.arrival(now), "h:mm a"))"
    }
}

private struct SuggestionRow: View {
    let suggestion: Suggestion
    let pick: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: pick) {
            HStack(spacing: Space.lg) {
                Glyph(suggestion.source.icon, palette.muted, size: Space.gutter - Space.xs)
                VStack(alignment: .leading, spacing: 0) {
                    Line(suggestion.place.name)
                    Line(suggestion.place.detail, .detail, palette.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Glyph(.arrowUpLeft, palette.muted, size: Space.gutter - Space.xs)
            }
            .padding(.horizontal, Space.xs)
            .frame(height: Space.row)
            .contentShape(Rectangle())
        }
        .buttonStyle(Press())
    }
}

private struct SearchAddress: View {
    let setup: DriveSetup
    let pick: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        let chosen = setup.choice != nil
        HStack(spacing: Space.md) {
            Glyph(chosen ? .pin : .search, chosen ? palette.ink : palette.muted, size: Space.gutter - Space.xs)
            TextField("", text: Binding(get: { setup.query }, set: { session.type($0) }),
                      prompt: Text("Where to?").foregroundStyle(palette.muted))
                .font(TextStyle.body.font).foregroundStyle(palette.text).tint(palette.active)
                .textInputAutocapitalization(.words).autocorrectionDisabled()
                .submitLabel(.search).onSubmit(pick)
            if !setup.query.isEmpty {
                Button { session.type("") } label: { Glyph(.close, palette.text, size: Space.gutter - Space.xs) }
                    .buttonStyle(Press()).accessibilityLabel("Clear address")
            }
        }
        .padding(.horizontal, Space.lg)
        .frame(height: Space.button)
        .background(palette.raised, in: RoundedRectangle(cornerRadius: Space.lg, style: .continuous))
    }
}
