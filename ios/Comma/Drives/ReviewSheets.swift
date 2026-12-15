import SwiftUI

/// Files, the upload queue, or More, in one system sheet.
struct ReviewSheet: View {
    let drive: Drive
    let replay: Replay
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State private var last = ReviewPanel.files

    var body: some View {
        let panel = session.router.review ?? last
        let fresh = session.state.history.first { $0.id == drive.id } ?? drive
        SheetFrame {
            switch panel {
            case .more: MoreSheet(drive: fresh) { dismiss() }
            case .files: FilesSheet(drive: fresh, replay: replay) { dismiss() }
            case .queue: QueuePanel()
            }
        }
        .onChange(of: session.router.review, initial: true) { _, next in if let next { last = next } }
    }
}

private struct FilesSheet: View {
    let drive: Drive
    let replay: Replay
    let close: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    private static let beat = 0.25

    var body: some View {
        let selection = FileSelection(drive: drive, time: replay.time, window: replay.window)
        Ticking(every: Self.beat) { now in
            let car = session.state.current
            VStack(alignment: .leading, spacing: 0) {
                SheetTitle("Files", "Segment \(selection.segment)")
                ForEach(RecordingFile.allCases, id: \.self) { file in
                    let state = car.fileState(drive, selection.segment, file, now)
                    FileLine(title: file.label, state: state) { transfer(selection.segment...selection.segment, [file], state) }
                }
                Line(selection.label, .label, palette.muted).padding(.top, Space.xl)
                ForEach(selection.batches(car, now), id: \.label) { batch in
                    FileLine(title: batch.label, state: batch.state) { transfer(selection.range, batch.files, batch.state) }
                }
                Button { session.router.review = .queue } label: {
                    HStack(spacing: Space.md) {
                        Line("Upload queue").frame(maxWidth: .infinity, alignment: .leading)
                        let count = car.files.rows(now, car.queueHold).count
                        if count > 0 { Line("\(count)", .label, palette.muted) }
                        Glyph(.chevronRight, palette.muted, size: Space.lg)
                    }
                    .frame(minHeight: Space.row).contentShape(Rectangle())
                }
                .buttonStyle(Press()).padding(.top, Space.xl)
            }
        }
    }

    private func transfer(_ range: ClosedRange<Int>, _ files: [RecordingFile], _ state: FileState) {
        if state == .ready {
            session.store.download(drive, range, files)
            close()
        } else if state == .onDevice {
            let start = now()
            session.store.edit { $0.requestFiles(drive, range, files, start) }
        }
    }
}

private struct FileLine: View {
    let title: String
    let state: FileState
    let action: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: action) {
            HStack(spacing: Space.md) {
                Line(title).frame(maxWidth: .infinity, alignment: .leading)
                Line(state.label, .label, state.acts ? palette.text : palette.muted).contentTransition(.numericText())
            }
            .frame(minHeight: Space.row).contentShape(Rectangle())
        }
        .buttonStyle(Press(dim: 1)).disabled(!state.acts)
    }
}

private struct QueuePanel: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    private static let beat = 0.25

    var body: some View {
        Ticking(every: Self.beat) { now in
            let car = session.state.current
            let rows = car.files.rows(now, car.queueHold)
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: Space.sm) {
                    DriveIcon(icon: .back, label: "Back to files") { session.router.review = .files }
                    Line("Upload queue", .title)
                }
                .padding(.leading, -Space.md)
                if let hold = car.queueHold { Line(hold.label, .body, palette.muted).padding(.top, Space.lg) }
                if rows.isEmpty {
                    Line("No uploads", .label, palette.muted).padding(.top, Space.xl)
                } else {
                    DriveAction(label: "Cancel all", primary: true) { session.store.edit { $0.cancelFiles() } }
                        .padding(.top, Space.xl).padding(.bottom, Space.lg)
                }
                ForEach(rows, id: \.request.key) { row in
                    HStack(spacing: Space.sm) {
                        VStack(alignment: .leading, spacing: 0) {
                            Line(row.request.file.label)
                            Line("Segment \(row.request.segment)", .detail, palette.muted)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        Line(row.state.label, .label, palette.muted)
                        DriveIcon(icon: .close, label: "Cancel \(row.request.file.label), segment \(row.request.segment)") {
                            let at = Comma.now()
                            session.store.edit { $0.cancelFile(row.request.key, at) }
                        }
                    }
                    .frame(minHeight: Space.row)
                }
            }
        }
    }
}

private struct MoreSheet: View {
    let drive: Drive
    let close: () -> Void
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.metric) private var metric

    var body: some View {
        let state = session.state
        SheetTitle("More")
        Button {
            UIPasteboard.general.string = drive.id
            session.store.message = "Drive ID copied"
            close()
        } label: { row("Copy drive ID") }
            .buttonStyle(Press())
        ShareLink(item: "\(drive.title) · \(distance(drive.meters, metric: metric)) · \(drive.engagement)% engaged\ncomma-demo://drive/\(drive.id)",
                  subject: Text("comma · Demo drive")) { row("Share") }
            .buttonStyle(Press())
        Toggle(isOn: Binding(get: { drive.isPublic }, set: { on in
            session.store.edit { $0.updateDrive(drive.id) { $0.isPublic = on } }
        })) { Line("Public access") }
            .tint(palette.active).frame(minHeight: Space.row).padding(.top, Space.xl)
        Toggle(isOn: Binding(get: { drive.preserve }, set: { keep in session.store.edit { $0.preserve(drive.id, keep) } })) {
            Line("Preserved", .body, drive.preserve || state.canPreserve ? palette.text : palette.muted)
        }
        .tint(palette.active).frame(minHeight: Space.row).disabled(!(drive.preserve || state.canPreserve))
        if !state.canPreserve { Line("\(state.current.preserveLimit) preserved drives", .detail, palette.muted) }
    }

    private func row(_ label: String) -> some View {
        Line(label).frame(maxWidth: .infinity, minHeight: Space.row, alignment: .leading).contentShape(Rectangle())
    }
}
