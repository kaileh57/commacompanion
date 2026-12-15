import SwiftUI

/// The icon outlines, read once from Lucide.paths (written by tools/icons.py from the Android drawables).
enum Lucide {
    struct Stroke {
        let path: Path
        let width: CGFloat
        let filled: Bool
    }

    /// Every outline is drawn on a square grid this many units wide.
    static let grid: CGFloat = 24

    static func strokes(_ icon: Icon) -> [Stroke] { table[icon.rawValue] ?? [] }

    private static let table: [String: [Stroke]] = {
        guard let url = Bundle.main.url(forResource: "Lucide", withExtension: "paths"),
              let text = try? String(contentsOf: url, encoding: .utf8) else { return [:] }
        var table: [String: [Stroke]] = [:]
        for line in text.split(separator: "\n") {
            let fields = line.split(separator: "\t", maxSplits: 1)
            guard fields.count == 2 else { continue }
            table[String(fields[0])] = fields[1].split(separator: ";").map(stroke)
        }
        return table
    }()

    /// One group: a stroke width, F for filled or S for outline only, then M, L, C and Z commands.
    private static func stroke(_ group: Substring) -> Stroke {
        let tokens = group.split(separator: " ")
        var path = Path()
        var i = 2
        func point(_ at: Int) -> CGPoint { CGPoint(x: Double(tokens[at]) ?? 0, y: Double(tokens[at + 1]) ?? 0) }
        while i < tokens.count {
            switch tokens[i] {
            case "M": path.move(to: point(i + 1)); i += 3
            case "L": path.addLine(to: point(i + 1)); i += 3
            case "C": path.addCurve(to: point(i + 5), control1: point(i + 1), control2: point(i + 3)); i += 7
            default: path.closeSubpath(); i += 1
            }
        }
        return Stroke(path: path, width: Double(tokens[0]) ?? 0, filled: tokens[1] == "F")
    }
}
