import Foundation

enum JobType: String, Codable {
    case model, reboot, update
    var label: String {
        switch self {
        case .model: "Model"
        case .reboot: "Reboot"
        case .update: "Update"
        }
    }
}

struct DeviceJob: Codable, Equatable {
    var type: JobType
    var start: Int
    var duration: Int
    var target = ""
    func progress(_ now: Int) -> Double { (Double(now - start) / Double(duration)).clamped(0, 1) }
}

struct Upload: Codable, Equatable, Copyable {
    static let total = 120_000
    var enabled = false
    var wifiOnly = true
    var uploaded = 0
    var started: Int?

    func elapsed(_ now: Int) -> Int { min(uploaded + (started.map { max(now - $0, 0) } ?? 0), Self.total) }
    func fraction(_ now: Int) -> Double { Double(elapsed(now)) / Double(Self.total) }
    func status(_ now: Int) -> String {
        if elapsed(now) == Self.total { return "Complete" }
        if !enabled { return "Paused" }
        if started == nil { return wifiOnly ? "Wi-Fi wait" : "Offline" }
        return "\(Int(fraction(now) * 100))%"
    }

    /// Settle the previous interval at every transport or configuration boundary.
    func sync(_ now: Int, _ link: ConnectionState) -> Upload {
        let ready = enabled && (link == .local || !wifiOnly && link == .lte)
        if elapsed(now) == Self.total { return with { $0.enabled = false; $0.uploaded = Self.total; $0.started = nil } }
        if ready && started == nil { return with { $0.started = now } }
        if !ready && started != nil { return with { $0.uploaded = elapsed(now); $0.started = nil } }
        return self
    }
}

extension VehicleState {
    func settle(_ now: Int) -> VehicleState {
        let complete = job.flatMap { $0.progress(now) >= 1 ? $0 : nil }
        return with {
            if complete?.type == .model { $0.model = complete!.target }
            if complete?.type == .update { $0.agnos = complete!.target }
            if complete != nil { $0.job = nil }
            $0.upload = upload.sync(now, connection)
            $0.files = files.settle(now, moving: queueHold == nil)
        }
    }

    func startJob(_ type: JobType, _ now: Int, target: String = "") -> VehicleState {
        guard online, job == nil else { return self }
        let operation: DeviceJob
        switch type {
        case .model:
            guard models.contains(target), target != model else { return self }
            operation = DeviceJob(type: type, start: now, duration: 3_200, target: target)
        case .update:
            guard agnos != "13.3" else { return self }
            operation = DeviceJob(type: type, start: now, duration: 24_000, target: "13.3")
        case .reboot:
            operation = DeviceJob(type: type, start: now, duration: 6_000)
        }
        return with { $0.job = operation }
    }

    /// Moves the link and remembers when the device was last reachable.
    func link(_ next: ConnectionState, _ now: Int) -> VehicleState {
        with {
            $0.connection = next
            $0.seen = next != .offline ? nil : online ? now : seen
        }
    }
}

private let minute = 60_000
private let hour = 60 * minute
private let day = 24 * hour

/// Relative age in the short form the garage header shows.
func ago(_ then: Int, _ now: Int) -> String {
    let age = max(now - then, 0)
    if age < minute { return "just now" }
    if age < hour { return "\(age / minute) min ago" }
    if age < day { return "\(age / hour) hr ago" }
    if age < 2 * day { return "a day ago" }
    return "\(age / day) days ago"
}

extension CompanionState {
    /// One line of reachability: the live link, or how long ago the device was last seen.
    func presence(_ now: Int) -> String {
        let v = current
        // Demo devices that start offline were last reachable a day before first launch.
        return v.online ? v.connection.summary : "Last seen \(ago(v.seen ?? (createdAt - day), now))"
    }
}
