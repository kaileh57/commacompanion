import SwiftUI

extension Space {
    /// The smallest touch target, the primary button height and the two-line row height.
    static let hit: CGFloat = 48
    static let button: CGFloat = 56
    static let row: CGFloat = 64
    static let maxWidth: CGFloat = 600
}

/// The type scale, on the system font. Digits never change width.
enum TextStyle {
    case hero, display, title, action, body, detail, small, label

    var size: CGFloat {
        switch self {
        case .display: 40
        case .hero: 32
        case .title: 24
        case .action, .body: 16
        case .detail, .label: 14
        case .small: 12
        }
    }

    var weight: Font.Weight {
        switch self {
        case .hero, .display, .title, .action: .semibold
        case .body, .small, .label: .medium
        case .detail: .regular
        }
    }

    /// A single line stands as tall as its font's own ascent and descent, as it does on Android,
    /// so rows keep the same rhythm on both. Line height spaces only wrapped text.
    var line: CGFloat { (size * Self.natural).rounded() }
    private static let natural = 1.172

    var lineHeight: CGFloat {
        switch self {
        case .display: 48
        case .hero: 40
        case .title: 32
        case .action, .body: 24
        case .detail, .label: 20
        case .small: 16
        }
    }

    var tracking: CGFloat {
        switch self {
        case .display: -0.75
        case .hero: -0.5
        case .title: -0.25
        default: 0
        }
    }

    var font: Font { .system(size: size, weight: weight).monospacedDigit() }
}

extension EnvironmentValues {
    @Entry var palette = Palette.obsidian
    @Entry var reduced = false
    @Entry var metric = false
}

extension Theme {
    func palette(dark: Bool) -> Palette {
        switch self {
        case .obsidian: .obsidian
        case .daylight: .daylight
        case .blueprint: .blueprint
        case .amber: .amber
        case .auto: dark ? .obsidian : .daylight
        }
    }
}

enum Haptics {
    static var enabled = true
    static func tap() { if enabled { UIImpactFeedbackGenerator(style: .light).impactOccurred() } }
    static func land() { if enabled { UIImpactFeedbackGenerator(style: .soft).impactOccurred() } }
    static func tick() { if enabled { UISelectionFeedbackGenerator().selectionChanged() } }
}
