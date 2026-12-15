import Foundation

extension Store {
    /// Writes the demo log of each asked segment into the app's Documents folder. This build carries no footage.
    func download(_ drive: Drive, _ segments: ClosedRange<Int>, _ files: [RecordingFile]) {
        guard files.contains(.log) else {
            message = "No footage in this build"
            return
        }
        let folder = URL.documentsDirectory.appending(path: "comma")
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            for segment in segments {
                let name = "comma-\(drive.timestamp)-\(segment).jsonl"
                try Self.log(drive, segment).write(to: folder.appending(path: name), atomically: true, encoding: .utf8)
            }
            message = "Saved to Files/comma"
        } catch {
            message = "Export failed"
        }
    }

    private static let segmentMs = 60_000
    private static let sampleMs = 500

    private static func log(_ drive: Drive, _ segment: Int) -> String {
        let from = segment * segmentMs
        return stride(from: from, to: min(from + segmentMs, drive.durationMs), by: sampleMs).map { ms in
            let fraction = Float(ms) / Float(max(drive.durationMs, 1))
            let state = drive.state(at: fraction)?.label ?? "Manual"
            let mph = Timeline.mph(at: Int(fraction * Float(Timeline.clipMs)))
            return "{\"demo\":true,\"route\":\"\(drive.id)\",\"offsetMs\":\(ms),\"mph\":\(mph),\"state\":\"\(state)\"}"
        }.joined(separator: "\n")
    }
}
