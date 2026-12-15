import SwiftUI

struct DevicePage: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    /// The scroll anchor of the hardware rows.
    static let hardware = "hardware"

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        let router = session.router
        ScrollViewReader { proxy in
            ScrollPage {
                Item(v.connection.icon, v.name, "comma four · \(v.connection.summary)") { router.open(.connection) }
                Rule()
                Item(.crown, "Prime", v.prime ? "Active" : "Inactive") { router.open(.prime) }
                Rule()
                Item(.cellular, "eSIM & APN", v.online ? "Registered" : "Offline") { router.open(.network) }
                Rule()
                Ticking { now in
                    VStack(spacing: 0) {
                        Item(.upload, "Firehose", v.upload.status(now)) { router.open(.firehose) }
                        if v.upload.enabled { Meter(value: v.upload.fraction(now), track: palette.raised) }
                    }
                }
                SectionLabel(v.params.chestnut ? "sunnypilot" : "openpilot")
                DeviceSoftware(device: device)
                SectionLabel("Hardware").id(Self.hardware)
                DeviceHardware(device: device)
                if let job = v.job {
                    Ticking { now in
                        VStack(spacing: 0) {
                            SectionLabel("\(job.type.label) · \(Int(job.progress(now) * 100))%")
                            Meter(value: job.progress(now), track: palette.raised)
                        }
                    }
                }
            }
            .onChange(of: router.scroll) { _, target in
                guard let target else { return }
                withAnimation(.easeInOut(duration: 0.6)) { proxy.scrollTo(target, anchor: .top) }
                router.scroll = nil
            }
        }
    }
}

private struct DeviceSoftware: View {
    let device: DeviceContext

    var body: some View {
        let v = device.vehicle
        let router = device.session.router
        Item(.cpu, "Driving model", v.model, enabled: device.ready) { router.open(.model) }
        Rule()
        if v.params.chestnut {
            ToggleRow(icon: .layers, title: "Big model", enabled: device.ready,
                      isOn: Binding(get: { v.bigModel }, set: { on in device.change { $0.bigModel = on } }))
            Rule()
            ToggleRow(icon: .waypoints, title: "NNLC", detail: "Neural steering", enabled: device.ready,
                      isOn: Binding(get: { v.nnlc }, set: { on in device.change { $0.nnlc = on } }))
            Rule()
        }
        if v.params.longitudinal != "Factory ACC" {
            ToggleRow(icon: .gauge, title: "DEC", detail: "Dynamic experimental", enabled: device.ready,
                      isOn: Binding(get: { v.dec }, set: { on in device.change { $0.dec = on } }))
            Rule()
        }
        Item(.key, "SSH keys", v.sshUser.isEmpty ? "None" : v.sshUser, enabled: device.ready) { router.open(.ssh) }
    }
}

private struct DeviceHardware: View {
    let device: DeviceContext
    @Environment(\.palette) private var palette
    private static let latest = "13.3"

    var body: some View {
        let v = device.vehicle
        let router = device.session.router
        Item(.storage, "Storage", v.storage)
        Rule()
        Item(.bolt, "12 V battery", v.battery)
        Rule()
        Item(.thermals, "Thermals", v.temperature)
        Rule()
        Item(.branch, "Branch", v.branch)
        Rule()
        Item(.scan, "Dongle ID", v.id)
        Rule()
        Item(.device, "Serial", v.serial)
        Rule()
        Item(.download, "AGNOS", "\(v.agnos) · " + (v.agnos == Self.latest ? "Current" : "Update available"),
             enabled: device.ready && v.agnos != Self.latest) { router.open(.update) }
        Rule()
        Item(.power, "Reboot", "comma four", enabled: device.ready, tint: palette.error) { router.open(.reboot) }
    }
}
