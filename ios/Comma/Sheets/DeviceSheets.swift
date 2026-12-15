import SwiftUI

struct ConnectionSheet: View {
    @Environment(Session.self) private var session

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        SheetTitle("Connection", "Simulated · \(v.name)")
        ForEach(ConnectionState.allCases, id: \.self) { link in
            Item(icon: link.icon, title: link.label, detail: detail(link), action: {
                device.change { $0 = $0.link(link, now()) }
                device.close()
            }, end: { CheckMark(active: link == v.connection) })
        }
        if !v.online {
            ActionButton(title: "Wake", icon: .bolt) {
                device.change { $0 = $0.link(.lte, now()) }
                device.close()
            }
            .padding(.top, Space.md)
        }
    }

    private func detail(_ link: ConnectionState) -> String {
        switch link {
        case .local: "Wi-Fi · 4 ms"
        case .lte: "Cloud · 84 ms"
        case .offline: "Disconnected"
        }
    }
}

struct PrimeSheet: View {
    @Environment(Session.self) private var session

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        SheetTitle("comma prime", "Simulated subscription")
        Item(.cloud, "Cloud access", v.prime ? "Active" : "Inactive")
        Item(.cellular, "Cellular data", v.prime ? "Included" : "Personal SIM")
        ActionButton(title: v.prime ? "Cancel plan" : "Activate", secondary: v.prime) {
            device.change { $0.prime.toggle() }
            device.close()
        }
        .padding(.top, Space.lg)
    }
}

struct NetworkSheet: View {
    @Environment(Session.self) private var session

    var body: some View {
        let v = session.state.current
        SheetTitle("Cellular", v.connection.summary)
        Item(.cellular, "eSIM", v.prime ? "Prime · LTE" : "Personal · LTE")
        Item(.cloud, "APN", v.prime ? "comma" : "internet")
        Item(.radio, "Signal", v.online ? "−81 dBm" : "Unavailable")
    }
}

struct ModelSheet: View {
    @Environment(Session.self) private var session

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        SheetTitle(v.params.chestnut ? "Tiny Chestnut" : "Driving model",
                   device.ready ? v.branch : !v.online ? "Offline" : "Device busy")
        ForEach(v.models, id: \.self) { model in
            Item(icon: .cpu, title: model, enabled: device.ready, action: {
                if v.model != model { device.job(.model, target: model) } else { device.close() }
            }, end: { CheckMark(active: model == v.model) })
        }
    }
}

/// Reboot and the AGNOS update: one confirmation each.
struct JobSheet: View {
    let update: Bool
    @Environment(Session.self) private var session

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        SheetTitle(update ? "Update AGNOS" : "Reboot device", update ? "\(v.agnos) → 13.3" : "\(v.name) · comma four")
        ActionButton(title: update ? "Update" : "Reboot") { device.job(update ? .update : .reboot) }
            .disabled(!device.ready)
    }
}

struct SignalSheet: View {
    @Environment(Session.self) private var session

    var body: some View {
        let v = session.state.current
        let signals = v.params.signals()
        let signal = signals.indices.contains(session.router.signal) ? signals[session.router.signal] : signals[0]
        SheetTitle(signal.name, v.name)
        Item(.activity, "Signal", v.online ? "Healthy · \(v.connection.latency ?? 0) ms" : "Last known")
        Item(.database, "carParams", signal.source)
        Item(.sliders, "Value", signal.raw)
        if signal.source == "carFingerprint" {
            Item(.waypoints, "CAN fingerprint", v.body == .prius ? "0x260 · 0x2E4 · 0x343" : "0x1D2 · 0x224 · 0x396")
        }
        if signal.source == "chestnut.connected" {
            Item(.cpu, "Model", v.model) { session.router.open(.model) }
        }
    }
}
