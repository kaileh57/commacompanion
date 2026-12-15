import SwiftUI

/// The sheet over Home and the pages. One is open at a time; a sheet may hand over to another.
struct PanelSheet: View {
    let panel: Panel
    @Environment(Session.self) private var session

    var body: some View {
        SheetFrame {
            Group {
                switch panel {
                case .connection: ConnectionSheet()
                case .prime: PrimeSheet()
                case .network: NetworkSheet()
                case .model: ModelSheet()
                case .reboot: JobSheet(update: false)
                case .update: JobSheet(update: true)
                case .firehose: FirehoseSheet()
                case .ssh: SshSheet()
                case .pair: PairSheet()
                case .signal: SignalSheet()
                case .snapshot: SnapshotSheet()
                case .licenses: LicensesSheet()
                case .place: PlaceSheet(place: session.router.place)
                }
            }
            .id(panel)
            .transition(.opacity)
        }
        .animation(.easeInOut(duration: 0.2), value: panel)
    }
}

/// What every device sheet needs: the selected vehicle and a way to close.
@MainActor
struct DeviceContext {
    let session: Session
    var vehicle: VehicleState { session.state.current }
    var ready: Bool { vehicle.online && vehicle.job == nil }
    func close() { session.router.panel = nil }
    func change(_ edit: (inout VehicleState) -> Void) { session.store.vehicle(edit) }
    func job(_ type: JobType, target: String = "") {
        session.store.edit { $0.vehicle { $0 = $0.startJob(type, now(), target: target) } }
        close()
    }
}
