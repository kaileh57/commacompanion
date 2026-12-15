import SwiftUI

/// The vehicle's name, what it is doing and how it is reached. Tapping it opens the garage.
struct HomeHeader: View {
    let vehicle: VehicleState
    let expanded: Bool
    let toggle: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    /// How tall the three lines stand; the vehicle menu opens right under them.
    static let height = max(Space.row, TextStyle.hero.line + TextStyle.detail.line + Space.xs + TextStyle.small.line)

    var body: some View {
        Button(action: toggle) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: Space.sm) {
                    Line(vehicle.name, .hero).contentTransition(.opacity)
                    Glyph(.chevronDown, palette.muted, size: Space.gutter - Space.xs)
                        .rotationEffect(.degrees(expanded ? 180 : 0))
                }
                GarageStatus(car: DemoCar.parked(vehicle))
                HStack(spacing: Space.xs) {
                    Glyph(vehicle.connection.icon, palette.muted, size: Space.md)
                    Ticking(every: 60) { now in
                        Line(session.state.presence(now), .small, palette.muted).contentTransition(.opacity)
                    }
                }
                .padding(.top, Space.xs)
            }
            .frame(maxWidth: .infinity, minHeight: Space.row, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(Press())
        .padding(.horizontal, Space.gutter)
        .accessibilityLabel("\(vehicle.name), vehicles")
        .animation(.easeInOut(duration: 0.2), value: vehicle.id)
    }
}

/// A readout, with no engage or disengage action on the phone.
struct PilotLabel: View {
    let car: CarLive
    var text: String?
    var style = TextStyle.action
    @Environment(\.palette) private var palette

    var body: some View {
        let tint = car.pilot == .engaged ? palette.active : car.pilot == .overriding ? palette.warn : palette.muted
        HStack(spacing: Space.xs) {
            if car.onroad { Glyph(.wheel, tint, size: Space.lg) }
            Line(text ?? (car.engaged ? car.pilot.label : Pilot.ready.label), style, tint)
                .contentTransition(.opacity)
                .fixedSize()
        }
        .animation(.easeInOut(duration: 0.15), value: car.pilot)
    }
}

struct GarageStatus: View {
    let car: CarLive
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        HStack(spacing: Space.sm) {
            PilotLabel(car: car, text: car.status, style: car.onroad ? .label : .detail)
            if car.onroad {
                Line("·", .label, palette.muted)
                Line(speed(car.mph, metric: metric), .label)
            }
        }
        .accessibilityElement(children: .combine)
    }
}
