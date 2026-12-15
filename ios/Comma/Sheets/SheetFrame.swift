import SwiftUI

/// A system sheet sized to what it holds, on the raised surface.
struct SheetFrame<Content: View>: View {
    @ViewBuilder var content: () -> Content
    @Environment(\.palette) private var palette
    @State private var height: CGFloat = Space.row * 4

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0, content: content)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, Space.gutter)
                .padding(.top, Space.xl)
                .padding(.bottom, Space.lg)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(palette.raised)
        .presentationCornerRadius(Space.xl)
        .environment(\.palette, palette)
    }
}

struct SheetTitle: View {
    let title: String
    var detail: String?
    @Environment(\.palette) private var palette

    init(_ title: String, _ detail: String? = nil) {
        self.title = title
        self.detail = detail
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Line(title, .title)
            if let detail { Line(detail, .detail, palette.muted).contentTransition(.opacity) }
        }
        .padding(.bottom, Space.lg)
    }
}

/// A sentence-case label over a group of rows.
struct SectionLabel: View {
    let name: String
    @Environment(\.palette) private var palette

    init(_ name: String) { self.name = name }

    var body: some View {
        Line(name, .label, palette.muted).padding(.top, Space.gutter).padding(.bottom, Space.sm)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A one-line text field with a leading symbol and the system clear control.
struct Entry: View {
    @Binding var text: String
    let label: String
    var icon = Icon.search
    var sheet = false
    var submit: () -> Void = {}
    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: Space.md) {
            Glyph(icon, palette.muted, size: Space.gutter - Space.xs)
            TextField("", text: $text, prompt: Text(label).font(TextStyle.detail.font).foregroundStyle(palette.muted))
                .font(TextStyle.body.font).foregroundStyle(palette.text).tint(palette.active)
                .autocorrectionDisabled().submitLabel(.search).onSubmit(submit)
            if !text.isEmpty {
                Button { text = "" } label: { Glyph(.close, palette.muted, size: Space.gutter - Space.xs) }
                    .buttonStyle(Press()).accessibilityLabel("Clear")
            }
        }
        .padding(.horizontal, Space.lg)
        .frame(height: Space.button)
        .background(sheet ? palette.pressed : palette.raised, in: RoundedRectangle(cornerRadius: Space.lg, style: .continuous))
    }
}

/// A page's scrolling column.
struct ScrollPage<Content: View>: View {
    @ViewBuilder var content: () -> Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0, content: content)
                .padding(.horizontal, Space.gutter).padding(.top, Space.sm).padding(.bottom, Space.xl)
        }
    }
}
