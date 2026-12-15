import SwiftUI

/// Every icon the app draws, by role. Each names one outline in Lucide.paths, the same drawings Android uses.
enum Icon: String, CaseIterable {
    case car = "car_front", drives = "route", pin = "map_pin", device = "tablet_smartphone", settings = "settings_2"
    case wifi, cellular = "signal", wifiOff = "wifi_off", chevronDown = "chevron_down", chevronRight = "chevron_right"
    case check, plus, close = "x", camera, crown, radio, bolt = "zap", cpu, navigate = "navigation", search
    case clock = "clock_3", star, starOff = "star_off", arrowUpLeft = "arrow_up_left", turnLeft = "corner_up_left"
    case turnRight = "corner_up_right", ahead = "arrow_up", flag, wheel = "steering_wheel", send
    case checkCircle = "circle_check", phone = "smartphone", retry = "refresh_cw", volume = "volume_2"
    case muted = "volume_x", locate = "locate_fixed", map, cloud, upload = "cloud_upload", key = "key_round"
    case storage = "hard_drive", thermals = "thermometer", branch = "git_branch", scan, download, power, layers
    case waypoints, gauge, activity, radar, eye, alert = "triangle_alert", scanLine = "scan_line", database
    case sliders = "sliders_horizontal", code = "github", trash = "trash_2", nearby = "bluetooth", qr = "qr_code"
    case auto = "sun_moon", vibrate, info, document = "file_text", link = "external_link", filter = "list_filter"
    case bookmark, bookmarked = "bookmark_check", more = "ellipsis", back10 = "back_ten", forward10 = "forward_ten"
    case fast = "fast_forward", play, pause, back = "arrow_left"

    #if DEBUG
    /// A role without a drawing shows as nothing, so say so once at launch.
    static func audit() {
        for icon in allCases where Lucide.strokes(icon).isEmpty { NSLog("Missing icon: %@", icon.rawValue) }
    }
    #endif
}

extension ConnectionState {
    var icon: Icon {
        switch self {
        case .local: .wifi
        case .lte: .cellular
        case .offline: .wifiOff
        }
    }
}

extension Source {
    var icon: Icon {
        switch self {
        case .recent: .clock
        case .favorite: .star
        case .nearby: .pin
        case .custom: .search
        }
    }
}
