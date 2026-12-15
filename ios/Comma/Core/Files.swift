import Foundation

/// One device's uploads: what has arrived and what is waiting, one file at a time in order.
/// `started` is when the head of the queue last began moving; nil while the link cannot carry it.
struct Files: Codable, Equatable, Copyable {
    static let fileMs = 8_000
    var uploaded: Set<String> = []
    var queue: [FileRequest] = []
    var started: Int?

    private func moved(_ now: Int) -> Int { started.map { max(now - $0, 0) } ?? 0 }

    /// The queue as it stands: finished files leave it, the head carries what is left over.
    private func walk(_ now: Int) -> (done: [FileRequest], left: [FileRequest]) {
        var budget = moved(now)
        var done: [FileRequest] = [], left: [FileRequest] = []
        for item in queue {
            let need = Self.fileMs - item.sentMs
            if left.isEmpty && budget >= need {
                budget -= need
                done.append(item)
            } else if left.isEmpty {
                var head = item
                head.sentMs += budget
                left.append(head)
                budget = 0
            } else {
                left.append(item)
            }
        }
        return (done, left)
    }

    /// Bank the progress made so far. Call at every change of link, queue or setting.
    func settle(_ now: Int, moving: Bool) -> Files {
        let (done, left) = walk(now)
        return Files(uploaded: uploaded.union(done.map(\.key)), queue: left,
                     started: moving && !left.isEmpty ? now : nil)
    }

    func due(_ now: Int) -> Bool { started != nil && !walk(now).done.isEmpty }
    /// True once a file is with comma, even before the state has been settled.
    func arrived(_ key: String, _ now: Int) -> Bool { uploaded.contains(key) || walk(now).done.contains { $0.key == key } }
    /// When the next file finishes, if anything is moving.
    func deadline() -> Int? {
        guard let started, let head = queue.first else { return nil }
        return started + Self.fileMs - head.sentMs
    }

    func request(_ items: [FileRequest], _ now: Int, moving: Bool) -> Files {
        let settled = settle(now, moving: moving)
        let fresh = items.filter { item in
            !settled.uploaded.contains(item.key) && !settled.queue.contains { $0.key == item.key }
        }
        return settled.with { $0.queue += fresh }.settle(now, moving: moving)
    }

    func cancel(_ key: String, _ now: Int, moving: Bool) -> Files {
        settle(now, moving: moving).with { $0.queue.removeAll { $0.key == key } }.settle(now, moving: moving)
    }

    func cancelAll() -> Files { with { $0.queue = []; $0.started = nil } }

    func rows(_ now: Int, _ hold: QueueHold?) -> [QueueRow] {
        walk(now).left.enumerated().map { i, item in
            let state: FileState = hold == .cellular ? .paused : hold != nil || i > 0 ? .pending
                : .uploading((item.sentMs * 100 / Self.fileMs).clamped(0, 99))
            return QueueRow(request: item, state: state)
        }
    }
}

extension CompanionState {
    /// Uploads belong to the device, so they carry on during a ride.
    private func device(_ change: (VehicleState) -> VehicleState) -> CompanionState {
        with { $0.fleet = fleet.map { $0.id == selected ? change($0) : $0 } }
    }

    /// Ask the device for files: one segment's file, or every log or every file across a span of segments.
    func requestFiles(_ drive: Drive, _ segments: ClosedRange<Int>, _ kinds: [RecordingFile], _ now: Int) -> CompanionState {
        let wanted = segments.flatMap { s in
            kinds.filter { drive.recorded($0) && !drive.preserve }.map { FileRequest(drive: drive.id, segment: s, file: $0) }
        }
        return device { v in v.with { $0.files = v.files.request(wanted, now, moving: v.queueHold == nil) } }
    }

    func cancelFile(_ key: String, _ now: Int) -> CompanionState {
        device { v in v.with { $0.files = v.files.cancel(key, now, moving: v.queueHold == nil) } }
    }

    func cancelFiles() -> CompanionState { device { v in v.with { $0.files = v.files.cancelAll() } } }

    var preserved: Int { history.filter(\.preserve).count }
    var canPreserve: Bool { preserved < current.preserveLimit }

    /// Keep a drive, or let it go. Refused when the device already keeps as many as it may.
    func preserve(_ id: String, _ keep: Bool) -> CompanionState {
        keep && !canPreserve ? self : updateDrive(id) { $0.preserve = keep }
    }
}
