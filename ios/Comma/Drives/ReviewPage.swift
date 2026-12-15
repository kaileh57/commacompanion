import SwiftUI

/// One recorded drive: its timeline, the camera or the map under one playhead, and its files.
struct ReviewPage: View {
    let id: String
    @Environment(Session.self) private var session

    var body: some View {
        if let drive = session.state.history.first(where: { $0.id == id }) {
            Review(drive: drive, replay: Replay(length: drive.durationMs, initial: drive.positionMs)).id(id)
        }
    }
}

private struct Review: View {
    let drive: Drive
    @State var replay: Replay
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.scenePhase) private var phase
    private static let frame: CGFloat = 16.0 / 10

    var body: some View {
        @Bindable var router = session.router
        PageHeader(title: drive.header, style: .action, back: { replay.zoomed ? replay.clearZoom() : session.back() }) {}
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ReviewTimeline(drive: drive, replay: replay)
                tools(router).padding(.top, Space.xl)
                ZStack {
                    if router.reviewMap { ReviewMap(drive: drive, replay: replay) } else { VideoPane(replay: replay) }
                }
                .frame(maxWidth: .infinity).aspectRatio(Self.frame, contentMode: .fit)
                .background(palette.raised)
                .clipShape(RoundedRectangle(cornerRadius: Space.lg, style: .continuous))
                .padding(.top, Space.md)
                PlaybackControls(replay: replay).padding(.top, Space.xl)
                PlayheadStatus(drive: drive, replay: replay)
            }
            .padding(.horizontal, Space.gutter).padding(.vertical, Space.xl)
        }
        .sheet(isPresented: Binding(get: { router.review != nil }, set: { if !$0 { router.review = nil } })) {
            ReviewSheet(drive: drive, replay: replay).environment(session)
        }
        .onChange(of: replay.playing) { _, playing in if !playing { save() } }
        .onChange(of: phase) { _, phase in if phase != .active { leave() } }
        .onDisappear(perform: leave)
    }

    private func tools(_ router: Router) -> some View {
        HStack(spacing: 0) {
            tab("Video", !router.reviewMap) { router.reviewMap = false }
            tab("Map", router.reviewMap) { router.reviewMap = true }.padding(.leading, Space.lg)
            Spacer()
            Button { show(.files) } label: {
                Line("Files", .label).frame(minWidth: Space.hit, minHeight: Space.hit).contentShape(Rectangle())
            }
            .buttonStyle(Press())
            DriveIcon(icon: .more, label: "More") { show(.more) }
        }
    }

    private func tab(_ text: String, _ active: Bool, _ select: @escaping () -> Void) -> some View {
        Button(action: select) {
            Line(text, .action, active ? palette.text : palette.muted)
                .frame(minWidth: Space.hit, minHeight: Space.hit, alignment: .leading).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(active ? [.isSelected] : [])
    }

    private func show(_ panel: ReviewPanel) {
        replay.pause()
        session.router.review = panel
    }

    private func leave() {
        replay.pause()
        save()
    }

    private func save() {
        let position = replay.time
        guard position != drive.positionMs else { return }
        session.store.edit { $0.updateDrive(drive.id) { $0.positionMs = position } }
    }
}

/// The camera pane. This build carries no footage, so it says so and keeps the lens choice.
private struct VideoPane: View {
    let replay: Replay
    @Environment(\.palette) private var palette

    var body: some View {
        ZStack(alignment: .topTrailing) {
            VStack(spacing: Space.sm) {
                Glyph(.camera, palette.muted)
                Line("Video unavailable", .label, palette.muted)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            Menu {
                Picker("Lenses", selection: Binding(get: { replay.lens }, set: { replay.lens = $0 })) {
                    ForEach(Lens.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                }
            } label: {
                HStack(spacing: Space.sm) {
                    Line(replay.lens.rawValue, .label)
                    Glyph(.chevronDown, palette.muted, size: Space.lg)
                }
                .padding(.horizontal, Space.lg).frame(minHeight: Space.hit)
                .background(palette.bg.opacity(0.92), in: Capsule())
            }
            .padding(Space.sm)
            .accessibilityLabel("Lenses")
        }
    }
}

struct PlaybackControls: View {
    let replay: Replay
    @Environment(\.palette) private var palette
    private static let skip = 10_000

    var body: some View {
        HStack {
            DriveIcon(icon: .back10, label: "Back 10 seconds") { replay.seek(replay.time - Self.skip) }
            Spacer()
            Button(action: replay.toggle) {
                Glyph(replay.playing ? .pause : .play, palette.bg).frame(width: Space.hit, height: Space.hit)
                    .background(palette.text, in: Circle())
            }
            .buttonStyle(Press()).accessibilityLabel(replay.playing ? "Pause" : "Play")
            Spacer()
            DriveIcon(icon: .forward10, label: "Forward 10 seconds") { replay.seek(replay.time + Self.skip) }
            Spacer()
            Line(playbackTime(replay.time / 1000 * 1000), .label)
            Spacer()
            Button(action: replay.changeSpeed) {
                Line(replay.speedLabel, .action).frame(minWidth: Space.hit, minHeight: Space.hit).contentShape(Rectangle())
            }
            .buttonStyle(Press()).accessibilityLabel("Playback speed")
            Spacer()
            DriveIcon(icon: replay.muted ? .muted : .volume, label: replay.muted ? "Unmute" : "Mute") { replay.muted.toggle() }
        }
    }
}

/// What the car was doing under the playhead, and a bookmark for that moment.
struct PlayheadStatus: View {
    let drive: Drive
    let replay: Replay
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        let time = replay.time / 100 * 100
        let fraction = Float(time) / Float(max(drive.durationMs, 1))
        let state = drive.state(at: fraction)?.label ?? "Manual"
        let stamp = min(Int((fraction * Float(Timeline.clipMs)).rounded()), Timeline.clipMs - 1)
        let reach = Timeline.clipMs / (max(drive.durationSec, 1) * 2)
        let mark = drive.bookmarks.first { abs($0 - stamp) <= reach }
        HStack {
            Line("\(speed(Timeline.mph(at: stamp), metric: metric)) · \(state)", .label, palette.muted)
                .frame(maxWidth: .infinity, alignment: .leading)
            DriveIcon(icon: mark != nil ? .bookmarked : .bookmark, label: mark != nil ? "Remove bookmark" : "Bookmark") {
                session.store.edit { state in
                    state.updateDrive(drive.id) { d in
                        if let mark { d.bookmarks.removeAll { $0 == mark } } else { d.bookmarks.append(stamp) }
                    }
                }
            }
        }
    }
}
