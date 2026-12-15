import SwiftUI

enum Lens: String, CaseIterable { case road = "Road", wide = "Wide", driver = "Driver" }

/// A single playhead for the ruler, the pane and the map.
@Observable
final class Replay {
    let length: Int
    private(set) var time: Int
    /// The stretch on screen. Dragging across the ruler narrows it, and playback then loops inside it.
    private(set) var window: ClosedRange<Int>
    private(set) var playing = false
    private(set) var speed = 1.0
    var muted = false
    var lens = Lens.road
    @ObservationIgnored private var clock: Task<Void, Never>?
    private static let frame = 1.0 / 30
    private static let fastest = 4.0

    init(length: Int, initial: Int) {
        self.length = length
        window = 0...max(length, 1)
        time = initial.clamped(0, length)
    }

    var zoomed: Bool { window.lowerBound != 0 || window.upperBound != max(length, 1) }

    func seek(_ ms: Int) { time = ms.clamped(window.lowerBound, window.upperBound) }

    func zoom(_ selection: ClosedRange<Int>) {
        window = selection
        seek(selection.lowerBound)
    }

    func clearZoom() { window = 0...max(length, 1) }

    func pause() {
        playing = false
        clock?.cancel()
    }

    func toggle() {
        if playing { return pause() }
        if time >= window.upperBound { seek(window.lowerBound) }
        playing = true
        clock = Task { @MainActor [weak self] in
            var last = Date()
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(Self.frame))
                guard let self, self.playing else { return }
                let next = self.time + Int(Date().timeIntervalSince(last) * 1000 * self.speed)
                last = Date()
                if next < self.window.upperBound { self.time = max(self.time, next) } else if self.zoomed {
                    self.seek(self.window.lowerBound)
                } else {
                    self.time = self.window.upperBound
                    self.pause()
                }
            }
        }
    }

    func changeSpeed() { speed = speed == Self.fastest ? 0.5 : speed * 2 }
    var speedLabel: String { speed < 1 ? "0.5x" : "\(Int(speed))x" }
}

extension Totals {
    func label(metric: Bool) -> String {
        let numbers = NumberFormatter()
        numbers.numberStyle = .decimal
        func text(_ value: Int) -> String { numbers.string(from: value as NSNumber) ?? "\(value)" }
        let length = text(Int((Double(meters) / (metric ? 1000 : 1609.344)).rounded()))
        let count = drives == 1 ? "1 drive" : "\(text(drives)) drives"
        let time = seconds < 3600 ? duration(seconds) : "\(text(seconds / 3600)) hr"
        return "\(length) \(metric ? "km" : "mi") · \(count) · \(time)"
    }
}

extension Drive {
    var hours: String { "\(date(timestamp, "h:mm\u{202f}a")) to \(date(ended, "h:mm\u{202f}a"))" }
    var header: String { "\(date(timestamp)) – \(date(ended, "h:mm a"))" }
}

/// Picker values are calendar days. Both edges are converted in local time.
struct DateFilter: Equatable {
    var from: Date?
    var to: Date?
    var preserved = false
    /// The list reaches back this many days.
    static let reach = 364

    var active: Bool { from != nil || to != nil || preserved }

    static func first(_ today: Date = .now) -> Date {
        Calendar.current.date(byAdding: .day, value: -reach, to: Calendar.current.startOfDay(for: today)) ?? today
    }

    func apply(_ history: [Drive], today: Date = .now) -> [Drive] {
        let kept = preserved ? history.filter(\.preserve) : history
        guard from != nil || to != nil else { return kept }
        let calendar = Calendar.current
        let start = max(Self.first(today), calendar.startOfDay(for: from ?? .distantPast))
        let last = min(calendar.startOfDay(for: today), calendar.startOfDay(for: to ?? today))
        let end = calendar.date(byAdding: .day, value: 1, to: last) ?? last
        return kept.within(from: Int(start.timeIntervalSince1970 * 1000), to: Int(end.timeIntervalSince1970 * 1000) - 1)
    }
}

/// The files of the segment under the playhead, and of the whole drive.
struct FileSelection {
    let drive: Drive
    let segment: Int
    let range: ClosedRange<Int>

    init(drive: Drive, time: Int, window: ClosedRange<Int>) {
        self.drive = drive
        func at(_ ms: Int) -> Int { drive.segment(at: Double(ms) / Double(max(drive.durationMs, 1))) }
        segment = at(time)
        range = at(window.lowerBound)...max(at(window.upperBound - 1), at(window.lowerBound))
    }

    var label: String {
        range.lowerBound == range.upperBound ? "Segment \(range.lowerBound)" : "Segments \(range.lowerBound)–\(range.upperBound)"
    }

    struct Batch {
        let label: String
        let files: [RecordingFile]
        let state: FileState
    }

    func batches(_ car: VehicleState, _ now: Int) -> [Batch] {
        func batch(_ title: String, _ files: [RecordingFile]) -> Batch {
            let kinds = files.filter { car.fileState(drive, range.lowerBound, $0, now) != .missing }
            var status = FileState.ready
            search: for segment in range {
                for kind in kinds {
                    let state = car.fileState(drive, segment, kind, now)
                    if state == .onDevice {
                        status = state
                        break search
                    }
                    if case .uploading = state { status = state } else if status == .ready { status = state }
                }
            }
            return Batch(label: title, files: kinds, state: status)
        }
        return [batch("All logs", [.log]), batch("All files", RecordingFile.allCases)]
    }
}
