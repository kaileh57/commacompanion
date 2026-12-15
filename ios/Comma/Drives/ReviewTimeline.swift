import MapKit
import SwiftUI

/// The drive as a ruler: what happened where, and the playhead. Tap to seek; drag across it to loop a stretch.
struct ReviewTimeline: View {
    let drive: Drive
    let replay: Replay
    @Environment(\.palette) private var palette
    @Environment(\.displayScale) private var scale
    @State private var range: ClosedRange<Int>?
    private static let shortest = 250
    private static let wide = Space.row * 5

    var body: some View {
        let window = replay.window
        let span = window.upperBound - window.lowerBound
        let events = drive.events
        GeometryReader { geo in
            Canvas { context, size in
                let length = Double(max(drive.durationMs, 1))
                let hair = 1 / scale
                func x(_ ms: Int) -> CGFloat { CGFloat(ms - window.lowerBound) / CGFloat(max(span, 1)) * size.width }
                context.drawLayer { layer in
                    layer.clip(to: Path(CGRect(x: 0, y: 0, width: size.width, height: Space.sm)))
                    strip(&layer, events, Double(window.lowerBound) / length, Double(window.upperBound) / length, size.width)
                }
                ruler(&context, size, window, span, hair)
                if let range {
                    let box = CGRect(x: x(range.lowerBound), y: 0, width: x(range.upperBound) - x(range.lowerBound), height: size.height)
                    context.fill(Path(box), with: .color(palette.text.opacity(0.16)))
                    for edge in [box.minX, box.maxX] { line(&context, edge, 0, size.height, palette.text, hair) }
                }
                line(&context, x(replay.time).clamped(hair, size.width - hair), 0, Space.gutter, palette.text, hair * 2)
            }
            .contentShape(Rectangle())
            .gesture(drag(window, span, geo.size.width))
        }
        .frame(height: Space.hit)
        .accessibilityElement()
        .accessibilityLabel("Drive timeline")
        .accessibilityValue("\(replay.zoomed ? "Loop" : "Drive timeline"), \(playbackTime(replay.time))")
        .accessibilityAdjustableAction { replay.seek(replay.time + ($0 == .increment ? 1 : -1) * 10_000) }
    }

    private func drag(_ window: ClosedRange<Int>, _ span: Int, _ width: CGFloat) -> some Gesture {
        func at(_ x: CGFloat) -> Int { window.lowerBound + Int((Double(span) * Double((x / max(width, 1)).clamped(0, 1))).rounded()) }
        return DragGesture(minimumDistance: 0).onChanged { drag in
            if abs(drag.translation.width) >= Space.sm || range != nil {
                let (a, b) = (at(drag.startLocation.x), at(drag.location.x))
                range = min(a, b)...max(a, b)
            }
        }.onEnded { drag in
            if let range, range.upperBound - range.lowerBound >= Self.shortest {
                replay.zoom(range)
                Haptics.tap()
            } else {
                replay.seek(at(drag.location.x))
            }
            range = nil
        }
    }

    private func strip(_ context: inout GraphicsContext, _ events: [DriveEvent], _ from: Double, _ to: Double, _ width: CGFloat) {
        let unit = width / (to - from)
        context.fill(Path(CGRect(x: 0, y: 0, width: width, height: Space.sm)), with: .color(palette.raised))
        for event in events {
            let start = (max(Double(event.start), from) - from) * unit
            let end = (min(Double(event.end), to) - from) * unit
            if end <= start { continue }
            let tone: Color = switch event.kind {
            case .engaged: palette.active.opacity(0.6)
            case .overriding: palette.muted
            case .prompt: palette.warn
            case .critical: palette.error
            case .bookmark: palette.text
            }
            context.fill(Path(CGRect(x: start, y: 0, width: max(1, end - start), height: Space.sm)), with: .color(tone))
        }
    }

    private func ruler(_ context: inout GraphicsContext, _ size: CGSize, _ window: ClosedRange<Int>, _ span: Int, _ hair: CGFloat) {
        let divisions = size.width > Self.wide ? 4 : 2
        let ticks = divisions * 6
        for i in 0...ticks {
            let x = (CGFloat(i) * size.width / CGFloat(ticks)).clamped(hair / 2, size.width - hair / 2)
            let major = i % 6 == 0
            line(&context, x, Space.sm + Space.xs, Space.sm + (major ? Space.md : Space.sm), major ? palette.muted : palette.pressed, hair)
            guard major else { continue }
            let t = window.lowerBound + span * (i / 6) / divisions
            let text = span >= 10_000 ? playbackTime(t) : "\(playbackTime(t)).\(t / 100 % 10)"
            let label = context.resolve(Text(text).font(.system(size: TextStyle.small.size).monospacedDigit()).foregroundStyle(palette.muted))
            let width = label.measure(in: size).width
            context.draw(label, at: CGPoint(x: (x - width / 2).clamped(0, max(size.width - width, 0)), y: Space.gutter), anchor: .topLeading)
        }
    }

    private func line(_ context: inout GraphicsContext, _ x: CGFloat, _ top: CGFloat, _ bottom: CGFloat, _ tint: Color, _ width: CGFloat) {
        var path = Path()
        path.move(to: CGPoint(x: x, y: top))
        path.addLine(to: CGPoint(x: x, y: bottom))
        context.stroke(path, with: .color(tint), lineWidth: width)
    }
}

/// The recorded path, with a dot at the playhead. The map follows the dot until it is touched.
struct ReviewMap: View {
    let drive: Drive
    let replay: Replay
    @Environment(\.palette) private var palette
    @State private var position = MapCameraPosition.automatic
    @State private var following = true
    @State private var resume: Task<Void, Never>?
    /// How far the camera sits above the path, and how long a touched map waits before following again.
    private static let distance = 3_200.0
    private static let patience = 5.0

    var body: some View {
        let point = drive.point(at: Double(replay.time) / Double(max(drive.durationMs, 1)))
        Map(position: $position, interactionModes: [.pan, .zoom]) {
            MapPolyline(coordinates: drive.plan.points.map(\.coordinate))
                .stroke(palette.muted, style: StrokeStyle(lineWidth: Space.xs, lineCap: .round, lineJoin: .round))
            Annotation("", coordinate: point.coordinate) { Disc(fill: palette.text, ring: palette.bg) }
        }
        .mapStyle(.standard(elevation: .flat, emphasis: .muted, pointsOfInterest: .excludingAll, showsTraffic: false))
        .mapControlVisibility(.hidden)
        .saturation(Streets.tint)
        .accessibilityLabel("Drive path")
        .onAppear { place(point) }
        .onChange(of: replay.time) { if following { place(point) } }
        .onMapCameraChange(frequency: .onEnd) { _ in
            guard !following else { return }
            resume?.cancel()
            resume = Task {
                try? await Task.sleep(for: .seconds(Self.patience))
                if !Task.isCancelled { following = true }
            }
        }
        .simultaneousGesture(DragGesture(minimumDistance: Space.sm).onChanged { _ in following = false })
    }

    private func place(_ point: Point) {
        position = .camera(MapCamera(centerCoordinate: point.coordinate, distance: Self.distance))
    }
}
