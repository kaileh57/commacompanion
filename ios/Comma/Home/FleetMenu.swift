import SwiftUI

/// The garage floats over the screen under the header, so nothing beneath it moves.
struct FleetOverlay: View {
    let frame: Frame
    @Environment(Session.self) private var session
    @Environment(\.reduced) private var reduced

    var body: some View {
        let shown = session.router.fleet
        ZStack(alignment: .top) {
            if shown {
                Color.clear.contentShape(Rectangle()).onTapGesture(perform: close)
                    .accessibilityLabel("Close vehicles")
                FleetMenu(close: close)
                    .padding(.horizontal, Space.gutter)
                    .padding(.top, frame.insets.top + Space.lg + HomeHeader.height + Space.sm)
                    .transition(reduced ? .opacity : .opacity.combined(with: .scale(scale: 0.6, anchor: .top)))
            }
        }
        .frame(width: frame.size.width, height: frame.size.height, alignment: .top)
        .allowsHitTesting(shown)
    }

    private func close() {
        session.showFleet(false)
    }
}

struct FleetMenu: View {
    let close: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.displayScale) private var scale
    /// More vehicles than this and the card scrolls.
    private static let most = 6

    var body: some View {
        let state = session.state
        let shape = RoundedRectangle(cornerRadius: Space.lg, style: .continuous)
        let rows = VStack(spacing: 0) {
            ForEach(state.fleet) { item in
                Item(icon: item.connection.icon, title: item.name, detail: item.connection.label, compact: true,
                     action: {
                         close()
                         session.store.edit { $0.select(item.id) }
                     }, end: {
                         Glyph(.check, palette.active, size: Space.lg).opacity(item.id == state.selected ? 1 : 0)
                             .accessibilityLabel(item.id == state.selected ? "Selected" : "")
                     })
                Rule()
            }
            Item(icon: .plus, title: "Pair comma", compact: true, action: {
                close()
                session.router.open(.pair)
            }, end: { Color.clear.frame(width: 0, height: 0) })
        }
        .padding(.horizontal, Space.lg)
        .padding(.vertical, Space.sm)
        // A long garage scrolls inside the card instead of covering the screen.
        Group {
            if state.fleet.count > Self.most { ScrollView { rows }.frame(height: Space.row * 6) } else { rows }
        }
        .background(palette.raised, in: shape)
        .clipShape(shape)
        .overlay { shape.strokeBorder(palette.border, lineWidth: 1 / scale) }
    }
}
