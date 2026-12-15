import SwiftUI

/// Four quick actions, any running device work, and the five pages.
struct HomeMenu: View {
    let vehicle: VehicleState
    let space: CGFloat
    @Environment(Session.self) private var session

    var body: some View {
        VStack(spacing: 0) {
            Shortcuts(vehicle: vehicle)
            if vehicle.job != nil || vehicle.upload.enabled {
                ProgressStrip(vehicle: vehicle).transition(.opacity)
            }
            Color.clear.frame(height: space)
            ForEach(Page.allCases, id: \.self) { page in
                Rule()
                Item(page.icon, page.label) { session.router.path = [.page(page)] }
            }
        }
        .animation(.easeInOut(duration: 0.2), value: vehicle.job != nil || vehicle.upload.enabled)
    }
}

struct Shortcuts: View {
    let vehicle: VehicleState
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        let actions: [(Icon, String, Panel)] = [
            (.camera, "Snapshot", .snapshot), (.crown, "Prime", .prime),
            (vehicle.online ? .radio : .bolt, vehicle.online ? vehicle.connection.label : "Wake", .connection),
            (.cpu, "Model", .model),
        ]
        HStack(alignment: .top, spacing: 0) {
            ForEach(actions, id: \.2) { icon, text, panel in
                Button { Haptics.tap(); session.router.open(panel) } label: {
                    VStack(spacing: Space.sm) {
                        Glyph(icon).frame(width: Space.button, height: Space.button)
                            .background(palette.raised, in: Circle())
                        Line(text, .label)
                    }
                    .frame(maxWidth: .infinity)
                    .contentShape(Rectangle())
                }
                .buttonStyle(Press())
            }
        }
    }
}

/// A running device job, or the Firehose upload, as one thin bar.
struct ProgressStrip: View {
    let vehicle: VehicleState
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        Ticking(every: 0.25) { now in
            let job = vehicle.job
            let progress = job?.progress(now) ?? vehicle.upload.fraction(now)
            VStack(alignment: .leading, spacing: Space.xs) {
                Line(job.map { "\($0.type.label) · \(Int(progress * 100))%" } ?? "Firehose · \(vehicle.upload.status(now))",
                     .small, palette.muted)
                Meter(value: progress, track: palette.raised)
            }
            .padding(.top, Space.lg)
            .contentShape(Rectangle())
            .onTapGesture { if job == nil { session.router.open(.firehose) } }
        }
    }
}

/// A thin progress bar.
struct Meter: View {
    let value: Double
    let track: Color
    @Environment(\.palette) private var palette

    var body: some View {
        ProgressView(value: value.clamped(0, 1)).progressViewStyle(.linear).tint(palette.active)
            .background(track).frame(height: Space.xs).clipShape(Capsule())
            .animation(.linear(duration: 0.25), value: value)
    }
}
