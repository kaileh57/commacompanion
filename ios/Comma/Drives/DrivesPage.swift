import SwiftUI

struct DrivesPage: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric
    @State private var filter = DateFilter()
    @State private var position = ScrollPosition(edge: .top)
    /// How far the scripted scroll moves the list.
    private static let screenful = Space.row * 5
    /// The scroll request the showcase makes.
    static let below = "below"

    var body: some View {
        @Bindable var router = session.router
        let state = session.state
        let drives = filter.apply(state.history).sorted { $0.timestamp > $1.timestamp }
        VStack(spacing: 0) {
            HStack {
                Line(state.totals.label(metric: metric), .label, palette.muted)
                    .frame(maxWidth: .infinity, alignment: .leading)
                DriveIcon(icon: .filter, label: "Filter", selected: filter.active) { router.filtering = true }
            }
            .padding(.leading, Space.gutter).padding(.trailing, Space.gutter - Space.md)
            ScrollView {
                LazyVStack(spacing: 0) {
                    if drives.isEmpty {
                        Line("No drives in this range", .body, palette.muted).padding(.vertical, Space.row)
                    }
                    ForEach(drives) { drive in
                        Button { router.path.append(.review(drive.id)) } label: { DriveRow(drive: drive) }
                            .buttonStyle(.plain).id(drive.id)
                    }
                }
                .padding(.horizontal, Space.gutter).padding(.bottom, Space.xl)
            }
            .scrollPosition($position)
            .onChange(of: router.scroll) { _, target in
                guard target != nil else { return }
                withAnimation(.easeInOut(duration: 0.8)) { position.scrollTo(y: Self.screenful) }
                router.scroll = nil
            }
            .onChange(of: filter) { position.scrollTo(edge: .top) }
        }
        .sheet(isPresented: $router.filtering) {
            FilterSheet(filter: filter) { filter = $0 }
        }
        .id(state.selected)
    }
}

struct DriveIcon: View {
    let icon: Icon
    let label: String
    var selected = false
    let action: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: action) {
            Glyph(icon).frame(width: Space.hit, height: Space.hit)
                .background(selected ? palette.pressed : .clear, in: Circle()).contentShape(Circle())
        }
        .buttonStyle(Press()).accessibilityLabel(label)
        .accessibilityValue(selected ? "Active" : "")
    }
}

private struct DriveRow: View {
    let drive: Drive
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric
    /// How the row's four columns share its width.
    private static let shares: [CGFloat] = [1.71, 0.76, 1, 1]

    var body: some View {
        VStack(alignment: .leading, spacing: Space.md) {
            GeometryReader { geo in
                let unit = (geo.size.width - Space.sm * 3) / Self.shares.reduce(0, +)
                HStack(alignment: .top, spacing: Space.sm) {
                    cell(date(drive.timestamp, "EEE, MMM d"), drive.hours).frame(width: unit * Self.shares[0], alignment: .leading)
                    cell(duration(drive.durationSec), distance(drive.meters, metric: metric))
                        .frame(width: unit * Self.shares[1], alignment: .leading)
                    cell(drive.origin, nil).frame(width: unit * Self.shares[2], alignment: .leading)
                    HStack(spacing: 0) {
                        cell(drive.title, nil).frame(maxWidth: .infinity, alignment: .leading)
                        if drive.preserve { Glyph(.bookmark, palette.muted, size: Space.lg).accessibilityLabel("Preserved") }
                    }
                    .frame(width: unit * Self.shares[3], alignment: .leading)
                }
            }
            .frame(height: Space.xl + Space.sm)
            EventStrip(events: drive.events.filter { $0.kind == .engaged }, from: 0, to: 1)
                .frame(height: Space.xs)
        }
        .padding(.vertical, Space.lg)
        .frame(minHeight: Space.row * 2)
        .contentShape(Rectangle())
    }

    /// The system face sets a little wider than the columns were drawn for; this keeps two-word places on one line.
    private static let snug: CGFloat = -0.4

    private func cell(_ title: String, _ detail: String?) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).font(.system(size: TextStyle.label.size, weight: .semibold).monospacedDigit())
                .tracking(Self.snug).foregroundStyle(palette.text).lineLimit(2).lineSpacing(TextStyle.label.lineHeight - TextStyle.label.line)
            if let detail {
                Text(detail).font(.system(size: TextStyle.small.size, weight: .regular).monospacedDigit())
                    .foregroundStyle(palette.muted).lineLimit(2)
            }
        }
    }
}

/// Where openpilot was engaged, and what interrupted it, across a span of the drive.
struct EventStrip: View {
    let events: [DriveEvent]
    let from: Double
    let to: Double
    @Environment(\.palette) private var palette

    var body: some View {
        Canvas { context, size in
            let scale = size.width / (to - from)
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(palette.raised))
            for event in events {
                let start = (max(Double(event.start), from) - from) * scale
                let end = (min(Double(event.end), to) - from) * scale
                if end <= start { continue }
                let tone: Color = switch event.kind {
                case .engaged: palette.active.opacity(0.6)
                case .overriding: palette.muted
                case .prompt: palette.warn
                case .critical: palette.error
                case .bookmark: palette.text
                }
                context.fill(Path(CGRect(x: start, y: 0, width: max(1, end - start), height: size.height)), with: .color(tone))
            }
        }
    }
}
