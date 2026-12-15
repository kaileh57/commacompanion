import SwiftUI

/// One line of text in a type style. Long text truncates; rows never wrap.
struct Line: View {
    @Environment(\.palette) private var palette
    let text: String
    var style = TextStyle.body
    var color: Color?

    init(_ text: String, _ style: TextStyle = .body, _ color: Color? = nil) {
        self.text = text
        self.style = style
        self.color = color
    }

    var body: some View {
        Text(text).font(style.font).tracking(style.tracking).foregroundStyle(color ?? palette.text).lineLimit(1)
            .frame(height: style.line)
    }
}

struct Glyph: View {
    @Environment(\.palette) private var palette
    let icon: Icon
    var tint: Color?
    var size = Space.gutter

    init(_ icon: Icon, _ tint: Color? = nil, size: CGFloat = Space.gutter) {
        self.icon = icon
        self.tint = tint
        self.size = size
    }

    var body: some View {
        let color = tint ?? palette.text
        Canvas { context, size in
            let unit = size.width / Lucide.grid
            for stroke in Lucide.strokes(icon) {
                let path = stroke.path.applying(CGAffineTransform(scaleX: unit, y: unit))
                if stroke.filled { context.fill(path, with: .color(color)) }
                context.stroke(path, with: .color(color),
                               style: StrokeStyle(lineWidth: stroke.width * unit, lineCap: .round, lineJoin: .round))
            }
        }
        .frame(width: size, height: size).accessibilityHidden(true)
    }
}

/// The shared press response: a small dip, and a dimmed look when the control cannot act.
struct Press: ButtonStyle {
    @Environment(\.isEnabled) private var enabled
    @Environment(\.reduced) private var reduced
    var dim = 0.4

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed && !reduced ? 0.945 : 1)
            .compositingGroup().opacity(enabled ? 1 : dim)
            .animation(.spring(response: 0.25, dampingFraction: 0.68), value: configuration.isPressed)
    }
}

struct RoundButton: View {
    @Environment(\.palette) private var palette
    let icon: Icon
    let label: String
    var active = false
    var filled = true
    let action: () -> Void

    var body: some View {
        Button { Haptics.tap(); action() } label: {
            Glyph(icon, active ? palette.ink : palette.text)
                .frame(width: Space.hit, height: Space.hit)
                .background(active ? palette.active.opacity(0.14) : filled ? palette.raised : .clear, in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(Press()).accessibilityLabel(label)
    }
}

struct ActionButton: View {
    @Environment(\.palette) private var palette
    let title: String
    var icon: Icon?
    var secondary = false
    let action: () -> Void

    var body: some View {
        let ink = secondary ? palette.text : palette.onActive
        Button { Haptics.tap(); action() } label: {
            HStack(spacing: Space.sm) {
                if let icon { Glyph(icon, ink, size: Space.gutter - Space.xs) }
                Line(title, .action, ink)
            }
            .frame(maxWidth: .infinity, minHeight: Space.button)
            .background(secondary ? palette.raised : palette.active, in: Capsule())
            .contentShape(Capsule())
        }
        .buttonStyle(Press())
    }
}

/// A hairline between rows.
struct Rule: View {
    @Environment(\.palette) private var palette
    @Environment(\.displayScale) private var scale
    var body: some View { palette.border.frame(height: 1 / scale).frame(maxWidth: .infinity) }
}

/// The one row every list uses: a leading symbol, a title over an optional value, and one trailing element.
struct Item<End: View>: View {
    @Environment(\.palette) private var palette
    let icon: Icon?
    let title: String
    var detail: String?
    var enabled = true
    var tint: Color?
    var compact = false
    var action: (() -> Void)?
    @ViewBuilder var end: () -> End

    var body: some View {
        let row = HStack(spacing: Space.lg) {
            if let icon { Glyph(icon, tint) }
            VStack(alignment: .leading, spacing: 0) {
                Line(title, .body, tint)
                if let detail { Line(detail, .detail, palette.muted) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if End.self != EmptyView.self { end() } else if action != nil { Glyph(.chevronRight, palette.muted, size: Space.lg) }
        }
        .padding(.vertical, Space.sm)
        .frame(minHeight: compact ? Space.hit : detail == nil ? Space.button : Space.row)
        .contentShape(Rectangle())
        if let action {
            Button(action: action) { row }.buttonStyle(Press(dim: 0.45)).disabled(!enabled)
        } else {
            row.opacity(enabled ? 1 : 0.45)
        }
    }
}

extension Item where End == EmptyView {
    init(_ icon: Icon?, _ title: String, _ detail: String? = nil, enabled: Bool = true, tint: Color? = nil,
         compact: Bool = false, action: (() -> Void)? = nil) {
        self.init(icon: icon, title: title, detail: detail, enabled: enabled, tint: tint, compact: compact,
                  action: action) { EmptyView() }
    }
}

/// A row with the system switch.
struct ToggleRow: View {
    @Environment(\.palette) private var palette
    let icon: Icon
    let title: String
    var detail: String?
    var enabled = true
    @Binding var isOn: Bool

    var body: some View {
        Item(icon: icon, title: title, detail: detail, enabled: enabled) {
            Toggle(title, isOn: $isOn).labelsHidden().tint(palette.active).disabled(!enabled)
        }
    }
}

struct CheckMark: View {
    @Environment(\.palette) private var palette
    let active: Bool
    var body: some View {
        Glyph(.check, palette.ink).opacity(active ? 1 : 0).scaleEffect(active ? 1 : 0.5)
            .animation(.spring(response: 0.3, dampingFraction: 0.66), value: active)
    }
}
