import Foundation

/// What a recorded drive holds beyond its summary. The demo derives it from the drive, so every screen
/// shows the same stable data. Positions along a drive are fractions from 0 to 1.
enum EventKind: Int, Comparable {
    case engaged, overriding, prompt, critical, bookmark
    var label: String {
        switch self {
        case .engaged: "Engaged"
        case .overriding: "Overriding"
        case .prompt: "Alert"
        case .critical: "Critical alert"
        case .bookmark: "Bookmark"
        }
    }
    static func < (a: EventKind, b: EventKind) -> Bool { a.rawValue < b.rawValue }
}

struct DriveEvent: Equatable {
    let kind: EventKind
    let start: Float
    let end: Float
}

private let criticalShare: Float = 0.15, overrideShare: Float = 0.4, alertShare: Float = 0.25
private let segmentSeconds = 60
private let calm = 85

extension Drive {
    /// In drawing order. Stretches with no event are driven by hand.
    var events: [DriveEvent] {
        var random = SeededRandom(seed: id.javaHash)
        let manual = Float(100 - engagement.clamped(0, 100)) / 100
        func shares(_ count: Int, of total: Float) -> [Float] {
            let weights = (0..<count).map { _ in 1 + random.nextFloat() }
            let sum = weights.reduce(0, +)
            return weights.map { $0 / sum * total }
        }
        let gaps = shares(2 + random.nextInt(until: 3), of: manual)
        let runs = shares(gaps.count + 1, of: 1 - manual)
        var spans: [DriveEvent] = []
        var at: Float = 0
        for (i, run) in runs.enumerated() {
            spans.append(DriveEvent(kind: .engaged, start: at, end: min(at + run, 1)))
            at += run
            guard i < gaps.count else { continue }
            let gap = gaps[i]
            // The driver takes over by pressing through, after an alert, or on a hard drive after a critical one.
            if i == gaps.count - 1 && engagement < calm {
                spans.append(DriveEvent(kind: .critical, start: at, end: at + gap * criticalShare))
            } else if i % 2 == 0 {
                spans.append(DriveEvent(kind: .overriding, start: at, end: at + gap * overrideShare))
            } else {
                spans.append(DriveEvent(kind: .prompt, start: at, end: at + gap * alertShare))
            }
            at += gap
        }
        let second = 1 / Float(max(durationSec, 1))
        let marks = bookmarks.map { Float($0) / Float(Timeline.clipMs) }
            .map { DriveEvent(kind: .bookmark, start: $0, end: min($0 + second, 1)) }
        return spans + marks
    }

    /// The state under a playhead, or nil while the driver has the car. Alerts win over engagement.
    func state(at fraction: Float) -> EventKind? {
        events.filter { $0.kind != .bookmark && fraction >= $0.start && fraction < $0.end }.map(\.kind).max()
    }

    func point(at fraction: Double) -> Point {
        plan.at(seconds: fraction.clamped(0, 1) * Double(plan.durationMs) / 1000).position
    }

    /// The device records in one-minute segments.
    var segments: Int { max((durationSec + segmentSeconds - 1) / segmentSeconds, 1) }
    func segment(at fraction: Double) -> Int {
        min(Int(fraction.clamped(0, 1) * Double(durationSec) / Double(segmentSeconds)), segments - 1)
    }

    func recorded(_ file: RecordingFile) -> Bool { file != .driver || floorMod(Int(id.javaHash), 3) != 0 }
}

enum RecordingFile: String, Codable, CaseIterable {
    case road = "Road", wide = "Wide", driver = "Driver", log = "Log"
    var label: String {
        switch self {
        case .road: "Road camera"
        case .wide: "Wide road camera"
        case .driver: "Driver camera"
        case .log: "Log data"
        }
    }
}

/// What one file's row can offer. Exactly one of these at a time.
enum FileState: Equatable {
    case ready, onDevice, uploading(Int), pending, paused, missing
    var label: String {
        switch self {
        case .ready: "Download"
        case .onDevice: "Request upload"
        case .uploading(let percent): "\(percent)%"
        case .pending: "Pending"
        case .paused: "Paused"
        case .missing: "Not found"
        }
    }
    var acts: Bool { self == .ready || self == .onDevice }
}

struct FileRequest: Codable, Equatable {
    var drive: String
    var segment: Int
    var file: RecordingFile
    var sentMs = 0
    var key: String { "\(drive)/\(segment)/\(file.rawValue)" }
}

struct QueueRow: Equatable {
    let request: FileRequest
    let state: FileState
}

/// Why nothing in the queue is moving, as a banner.
enum QueueHold {
    case offline, cellular
    var label: String { self == .offline ? "Device offline" : "Paused on cellular" }
}

extension VehicleState {
    /// Uploads move on Wi-Fi, and on cellular only when the driver allows it.
    var queueHold: QueueHold? {
        connection == .offline ? .offline : connection == .lte && upload.wifiOnly ? .cellular : nil
    }

    func fileState(_ drive: Drive, _ segment: Int, _ file: RecordingFile, _ now: Int) -> FileState {
        let key = FileRequest(drive: drive.id, segment: segment, file: file).key
        if !drive.recorded(file) { return .missing }
        // A preserved drive was uploaded whole.
        if drive.preserve || files.arrived(key, now) { return .ready }
        return files.rows(now, queueHold).first { $0.request.key == key }?.state ?? .onDevice
    }

    /// How many drives a device may keep from being overwritten.
    var preserveLimit: Int { prime ? 100 : 10 }
}
