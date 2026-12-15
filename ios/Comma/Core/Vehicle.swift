import Foundation

enum Theme: String, Codable, CaseIterable {
    case obsidian, daylight, blueprint, amber, auto
    var label: String {
        switch self {
        case .obsidian: "Obsidian"
        case .daylight: "Daylight"
        case .blueprint: "Blueprint"
        case .amber: "Amber Mono"
        case .auto: "Auto"
        }
    }
}

enum Body: String, CaseIterable { case prius = "Prius", sedan = "Sedan", hatchback = "Hatchback", suv = "Suv", truck = "Truck", van = "Van" }

func bodyFor(_ platform: String) -> Body {
    let key = platform.uppercased()
    func any(_ words: [String]) -> Bool { words.contains { key.contains($0) } }
    if key.contains("PRIUS") && !key.contains("V ") { return .prius }
    if any(["F150", "F-150", "RAM", "RIDGELINE", "TACOMA"]) { return .truck }
    if any(["ODYSSEY", "SIENNA", "PACIFICA", "CARNIVAL"]) { return .van }
    if any(["RAV4", "CR-V", "CRV", "SUV", "FORESTER", "IONIQ 5", "OUTBACK"]) { return .suv }
    if any(["BOLT", "GOLF", "LEAF", "HATCH"]) { return .hatchback }
    return .sedan
}

enum ConnectionState: String, Codable, CaseIterable {
    case local, lte, offline
    var label: String {
        switch self {
        case .local: "Local"
        case .lte: "LTE"
        case .offline: "Offline"
        }
    }
    var latency: Int? {
        switch self {
        case .local: 4
        case .lte: 84
        case .offline: nil
        }
    }
    var summary: String { latency.map { "\(label) · \($0) ms" } ?? label }
}

struct CarParams: Codable, Equatable {
    var platform: String
    var minSteerMph: Int
    var lateral: String
    var longitudinal: String
    var radar: String?
    var blindSpot: Bool
    var epsTorque: Int
    var chestnut = false
    var roadSigns = false
}

struct Signal: Equatable {
    let name: String, value: String, source: String, raw: String
}

extension CarParams {
    func signals() -> [Signal] {
        var list = [Signal(name: "Steering", value: "\(minSteerMph) mph · \(lateral)", source: "minSteerSpeed",
                           raw: "\(Double(minSteerMph * 447) / 1000.0) m/s"),
                    Signal(name: "Longitudinal", value: longitudinal, source: "longitudinalControl", raw: longitudinal)]
        if let radar { list.append(Signal(name: "Radar", value: radar, source: "radarUnavailable", raw: "false")) }
        if blindSpot { list.append(Signal(name: "Blind spot", value: "CAN BSM", source: "enableBsm", raw: "true")) }
        if roadSigns { list.append(Signal(name: "Road signs", value: "Factory RSA", source: "roadSignAssist", raw: "true")) }
        list.append(Signal(name: "EPS torque", value: "\(epsTorque) units", source: "STEER_MAX", raw: String(epsTorque)))
        if chestnut { list.append(Signal(name: "Tiny Chestnut", value: "External GPU", source: "chestnut.connected", raw: "true")) }
        list.append(Signal(name: "Fingerprint", value: platform, source: "carFingerprint", raw: platform))
        return list
    }
}

struct VehicleState: Codable, Equatable, Identifiable, Copyable {
    var id: String
    var name: String
    var serial: String
    var params: CarParams
    var connection: ConnectionState
    var model: String
    var prime = false
    var bigModel = false
    var nnlc = false
    var dec = true
    var sshUser = ""
    var agnos = "13.2"
    var upload = Upload()
    var job: DeviceJob?
    var snapshotAt: Int?
    var seen: Int?
    var files = Files()

    var body: Body { bodyFor(params.platform) }
    var branch: String { params.chestnut ? "dev-chestnut" : "release" }
    var models: [String] {
        params.chestnut ? ["Driving Pearl", "Fairy Tale v1.1", "Blue Diamond"] : ["Driving Pearl", "Blue Diamond"]
    }
    var online: Bool { connection != .offline }
    var temperature: String { online ? "48 °C" : "Last · 32 °C" }
    var battery: String { online ? "12.4 V" : "Last · 12.1 V" }
    var storage: String { params.chestnut ? "72 / 128 GB" : "38 / 128 GB" }
}

enum Garage {
    static let demo = [
        VehicleState(id: "c4a08016b71e6a01", name: "2016 Prius", serial: "C4-016-842",
                     params: CarParams(platform: "TOYOTA PRIUS 2016", minSteerMph: 0, lateral: "Torque",
                                       longitudinal: "Smart DSU", radar: "Denso", blindSpot: false, epsTorque: 1500, chestnut: true),
                     connection: .local, model: "Driving Pearl", prime: true, bigModel: true, nnlc: true),
        VehicleState(id: "c4b05322d10a8830", name: "2022 RAV4", serial: "C4-022-157",
                     params: CarParams(platform: "TOYOTA RAV4 2022", minSteerMph: 0, lateral: "Torque",
                                       longitudinal: "openpilot", radar: "Denso", blindSpot: true, epsTorque: 1500, roadSigns: true),
                     connection: .lte, model: "Blue Diamond"),
        VehicleState(id: "c4c05820adb83321", name: "2020 Civic", serial: "C4-020-302",
                     params: CarParams(platform: "HONDA CIVIC 2020", minSteerMph: 12, lateral: "Torque",
                                       longitudinal: "Factory ACC", radar: "Bosch", blindSpot: false, epsTorque: 4096),
                     connection: .offline, model: "Driving Pearl"),
    ]

    static let discoveries: [VehicleState] = [
        ("2023 Bolt", CarParams(platform: "CHEVROLET BOLT EUV", minSteerMph: 6, lateral: "Torque",
                                longitudinal: "openpilot", radar: nil, blindSpot: true, epsTorque: 300)),
        ("2022 F-150", CarParams(platform: "FORD F150", minSteerMph: 0, lateral: "Angle",
                                 longitudinal: "openpilot", radar: "Delphi", blindSpot: true, epsTorque: 180)),
        ("2021 Sienna", CarParams(platform: "TOYOTA SIENNA", minSteerMph: 0, lateral: "Torque",
                                  longitudinal: "Factory ACC", radar: "Denso", blindSpot: true, epsTorque: 1500)),
    ].enumerated().map { i, item in
        VehicleState(id: "d40080310110a00\(i)", name: item.0, serial: "C4-03\(i)-304", params: item.1,
                     connection: .local, model: "Driving Pearl")
    }
}
