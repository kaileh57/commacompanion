import SwiftUI

struct FirehoseSheet: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    private static let segments = 12

    var body: some View {
        let device = DeviceContext(session: session)
        Ticking { now in
            let upload = device.vehicle.upload
            let fraction = upload.fraction(now)
            let done = fraction >= 1
            VStack(alignment: .leading, spacing: 0) {
                SheetTitle("Firehose", "\(upload.status(now)) · 2.4 GB")
                Meter(value: fraction, track: palette.pressed).padding(.bottom, Space.lg)
                ToggleRow(icon: .wifi, title: "Wi-Fi only", detail: "Block metered data",
                          isOn: Binding(get: { upload.wifiOnly }, set: { on in device.change { $0.upload.wifiOnly = on } }))
                Item(.upload, "Queue", "\(Self.segments - Int(Double(Self.segments) * fraction)) segments")
                ActionButton(title: done ? "Queue again" : upload.enabled ? "Pause" : "Start upload") {
                    device.change { v in
                        if done { v.upload = Upload(enabled: true, wifiOnly: v.upload.wifiOnly) } else { v.upload.enabled.toggle() }
                    }
                }
                .padding(.top, Space.md)
            }
        }
    }
}

struct SshSheet: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @State private var user = ""
    private static let longest = 39

    var body: some View {
        let device = DeviceContext(session: session)
        SheetTitle("SSH keys", "Simulated · GitHub")
        Entry(text: $user, label: "GitHub username", icon: .code, sheet: true)
            .textInputAutocapitalization(.never)
            .onChange(of: user) { _, next in user = String(next.trimmingCharacters(in: .whitespaces).prefix(Self.longest)) }
            .onAppear { user = device.vehicle.sshUser }
        ActionButton(title: "Save") {
            device.change { $0.sshUser = user }
            device.close()
        }
        .disabled(user.wholeMatch(of: /[a-zA-Z0-9]+(-[a-zA-Z0-9]+)*/) == nil)
        .padding(.top, Space.lg)
        if !device.vehicle.sshUser.isEmpty {
            Item(.trash, "Remove keys", tint: palette.error) {
                device.change { $0.sshUser = "" }
                device.close()
            }
        }
    }
}

struct PairSheet: View {
    @Environment(Session.self) private var session
    @State private var qr = false

    var body: some View {
        let state = session.state
        let available = Garage.discoveries.filter { candidate in !state.fleet.contains { $0.id == candidate.id } }
        SheetTitle("Pair comma", "Simulated · " + (qr ? "QR codes" : "Nearby devices"))
        if available.isEmpty {
            Item(.checkCircle, "All paired", "\(state.fleet.count) devices")
        } else {
            Item(qr ? .nearby : .qr, qr ? "Use Bluetooth" : "Use QR") { qr.toggle() }
            Rule()
            ForEach(available) { device in
                Item(qr ? .scanLine : .nearby, device.name, qr ? device.id : device.serial) {
                    session.store.edit { $0.pair(device) }
                    session.router.panel = nil
                }
            }
        }
    }
}

/// The road camera's still. This build has no camera feed, so the frame is an empty pane.
struct SnapshotSheet: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @State private var stamp: Int?
    private static let shape = CGSize(width: 16, height: 9)

    var body: some View {
        let device = DeviceContext(session: session)
        let v = device.vehicle
        SheetTitle("Snapshot", stamp.map { date($0, "MMM d · h:mm:ss a") } ?? "Unavailable")
            .onAppear { capture(device) }
        if stamp != nil {
            RoundedRectangle(cornerRadius: Space.lg, style: .continuous).fill(palette.bg)
                .aspectRatio(Self.shape, contentMode: .fit)
                .overlay { Glyph(.camera, palette.muted, size: Space.xl) }
                .accessibilityLabel("Road snapshot")
            HStack(spacing: Space.md) {
                if device.ready { RoundButton(icon: .retry, label: "Retake") { capture(device, fresh: true) } }
                ActionButton(title: "Save", icon: .download) {}.disabled(true)
            }
            .padding(.top, Space.lg)
        } else {
            Item(.wifiOff, "Camera offline", v.name)
        }
    }

    private func capture(_ device: DeviceContext, fresh: Bool = false) {
        guard device.ready else {
            stamp = device.vehicle.snapshotAt
            return
        }
        if stamp == nil || fresh {
            let time = now()
            stamp = time
            device.change { $0.snapshotAt = time }
        }
    }
}
