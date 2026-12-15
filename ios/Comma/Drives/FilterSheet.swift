import SwiftUI

struct FilterSheet: View {
    @State var filter: DateFilter
    let save: (DateFilter) -> Void
    @Environment(\.dismiss) private var dismiss
    @Environment(\.palette) private var palette

    var body: some View {
        let first = DateFilter.first()
        SheetFrame {
            SheetTitle("Filter")
            DateRow(name: "Start date", day: $filter.from, range: first...(filter.to ?? .now))
            DateRow(name: "End date", day: $filter.to, range: (filter.from ?? first)...Date.now)
            Toggle(isOn: $filter.preserved) { Line("Preserved only") }.tint(palette.active).frame(minHeight: Space.row)
            HStack(spacing: Space.md) {
                DriveAction(label: "Cancel") { dismiss() }
                DriveAction(label: "Save", primary: true) {
                    save(filter)
                    dismiss()
                }
            }
            .padding(.top, Space.xl)
        }
    }
}

/// One edge of the range: the system date picker, or "Any".
private struct DateRow: View {
    let name: String
    @Binding var day: Date?
    let range: ClosedRange<Date>
    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: Space.sm) {
            Line(name).frame(maxWidth: .infinity, alignment: .leading)
            if day != nil {
                DatePicker(name, selection: Binding(get: { day ?? range.upperBound }, set: { day = $0 }), in: range,
                           displayedComponents: .date)
                    .labelsHidden().tint(palette.active)
                DriveIcon(icon: .close, label: "Clear \(name)") { day = nil }
            } else {
                Button { day = range.upperBound } label: {
                    HStack(spacing: Space.sm) {
                        Line("Any", .label, palette.muted)
                        Glyph(.chevronRight, palette.muted, size: Space.lg)
                    }
                    .frame(minHeight: Space.hit).contentShape(Rectangle())
                }
                .buttonStyle(Press())
            }
        }
        .frame(minHeight: Space.row)
    }
}

/// The quiet pair of buttons the drive sheets end with.
struct DriveAction: View {
    let label: String
    var primary = false
    let action: () -> Void
    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: action) {
            Line(label, .action, primary ? palette.bg : palette.text)
                .frame(maxWidth: .infinity, minHeight: Space.button)
                .background(primary ? palette.text : palette.pressed, in: Capsule())
        }
        .buttonStyle(Press())
    }
}
