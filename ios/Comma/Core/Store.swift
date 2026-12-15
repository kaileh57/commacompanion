import Foundation
import Observation

/// The single owner of persisted state. Every change is settled against the clock and saved.
@Observable
final class Store {
    private(set) var state: CompanionState
    /// A short message for the user, shown once.
    var message: String?
    @ObservationIgnored private var timer: Task<Void, Never>?

    private static var file: URL {
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder.appendingPathComponent("garage.json")
    }

    init(reset: Bool = false) {
        if reset { try? FileManager.default.removeItem(at: Self.file) }
        let saved = (try? Data(contentsOf: Self.file)).flatMap { try? JSONDecoder().decode(CompanionState.self, from: $0) }
        let time = now()
        state = saved.flatMap { $0.valid ? $0 : nil } ?? CompanionState(createdAt: time, drives: seedDrives(time))
        edit { $0 }
    }

    func edit(_ change: (CompanionState) -> CompanionState) {
        let time = now()
        let next = change(state.settle(time)).settle(time)
        if next != state {
            state = next
            do { try JSONEncoder().encode(next).write(to: Self.file, options: .atomic) }
            catch { message = "Couldn’t save changes" }
        }
        schedule()
    }

    func vehicle(_ change: (inout VehicleState) -> Void) { edit { $0.vehicle(change) } }

    /// Wake when the next job, upload or file is due, so finished work lands without a visible screen.
    private func schedule() {
        timer?.cancel()
        guard let deadline = state.deadline else { return }
        timer = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .milliseconds(max(deadline - now(), 0) + 20))
            if !Task.isCancelled { self?.edit { $0 } }
        }
    }
}
