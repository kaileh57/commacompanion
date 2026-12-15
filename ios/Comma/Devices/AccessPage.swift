import SwiftUI

extension Signal {
    var icon: Icon {
        switch source {
        case "minSteerSpeed": .gauge
        case "longitudinalControl": .car
        case "radarUnavailable": .radar
        case "enableBsm": .eye
        case "roadSignAssist": .alert
        case "STEER_MAX": .activity
        case "chestnut.connected": .cpu
        default: .scanLine
        }
    }
}

/// What openpilot can do on this car, read from its car parameters.
struct AccessPage: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        let v = session.state.current
        ScrollPage {
            Line(v.name, .label, palette.muted).padding(.bottom, Space.sm)
            ForEach(Array(v.params.signals().enumerated()), id: \.element.source) { i, signal in
                Item(signal.icon, signal.name, signal.value) {
                    session.router.signal = i
                    session.router.open(.signal)
                }
                Rule()
            }
        }
    }
}
