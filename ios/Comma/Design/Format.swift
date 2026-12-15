import Foundation

func distance(_ meters: Int, metric: Bool, precise: Bool = false) -> String {
    if !precise && meters < (metric ? 1000 : 250) {
        return metric ? "\(Int((Double(meters) / 5).rounded()) * 5) m" : "\(Int((Double(meters) * 0.328084).rounded()) * 10) ft"
    }
    return String(format: "%.1f %@", Double(meters) / (metric ? 1000 : 1609.344), metric ? "km" : "mi")
}

func speed(_ mph: Int, metric: Bool) -> String {
    metric ? "\(Int((Double(mph) * 1.60934).rounded())) km/h" : "\(mph) mph"
}

private var formatters: [String: DateFormatter] = [:]

func date(_ time: Int, _ pattern: String = "MMM d · h:mm a") -> String {
    let formatter = formatters[pattern] ?? {
        let made = DateFormatter()
        made.locale = Locale(identifier: "en_US_POSIX")
        made.dateFormat = pattern
        formatters[pattern] = made
        return made
    }()
    return formatter.string(from: Date(timeIntervalSince1970: Double(time) / 1000))
}

func duration(_ seconds: Int) -> String {
    if seconds >= 3600 { return "\(seconds / 3600) hr \(seconds / 60 % 60) min" }
    if seconds >= 60 { return "\(seconds / 60) min" }
    return "\(seconds) sec"
}

func playbackTime(_ ms: Int) -> String {
    let seconds = ms / 1000
    return String(format: "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}
