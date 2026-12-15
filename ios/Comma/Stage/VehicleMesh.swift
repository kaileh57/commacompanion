import Foundation

/// Reads the baked vehicle files: one JSON chunk and one binary chunk, two meshes, no node transforms.
/// Both meshes leave as seven floats a vertex: a position, a direction and one more number.
struct VehicleMesh {
    static let stride = 28
    /// Position, normal and paint finish, exactly as the file packs them.
    let shell: Data
    let shellIndices: Data
    /// Position, line direction and signed stroke weight: four corners for each line.
    let wire: Data
    let wireIndices: Data

    private static var cache: [Body: VehicleMesh] = [:]

    static func load(_ body: Body) -> VehicleMesh? {
        if let known = cache[body] { return known }
        guard let url = Bundle.main.url(forResource: body.rawValue, withExtension: "glb"),
              let file = try? Data(contentsOf: url), let mesh = VehicleMesh(file) else { return nil }
        cache[body] = mesh
        return mesh
    }

    private struct Layout: Decodable {
        struct Accessor: Decodable { let bufferView: Int }
        struct View: Decodable { let byteOffset: Int; let byteLength: Int }
        struct Primitive: Decodable { let attributes: [String: Int]; let indices: Int }
        struct Mesh: Decodable { let name: String; let primitives: [Primitive] }
        let accessors: [Accessor]
        let bufferViews: [View]
        let meshes: [Mesh]
    }

    private init?(_ file: Data) {
        func word(_ at: Int) -> Int { Int(file.subdata(in: at..<at + 4).withUnsafeBytes { $0.loadUnaligned(as: UInt32.self) }) }
        guard file.count > 28, word(0) == 0x4654_6C67, word(4) == 2 else { return nil }
        let header = word(12)
        guard let layout = try? JSONDecoder().decode(Layout.self, from: file.subdata(in: 20..<20 + header)) else { return nil }
        let base = 28 + header
        func bytes(_ accessor: Int) -> Data {
            let view = layout.bufferViews[layout.accessors[accessor].bufferView]
            return file.subdata(in: base + view.byteOffset..<base + view.byteOffset + view.byteLength)
        }
        func part(_ name: String) -> Layout.Primitive? { layout.meshes.first { $0.name == name }?.primitives.first }
        guard let chassis = part("chassis"), let lines = part("chassis_wire"),
              let position = chassis.attributes["POSITION"], let stroke = lines.attributes["_STROKE"],
              let linePosition = lines.attributes["POSITION"] else { return nil }
        shell = bytes(position)
        shellIndices = bytes(chassis.indices)
        (wire, wireIndices) = Self.ribbons(bytes(linePosition), lines: bytes(lines.indices), weights: bytes(stroke))
    }

    /// Each line becomes a camera-facing ribbon, so its width stays in screen pixels during rotation.
    private static func ribbons(_ xyz: Data, lines: Data, weights: Data) -> (Data, Data) {
        let points = xyz.withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
        let pairs = lines.withUnsafeBytes { Array($0.bindMemory(to: UInt32.self)) }
        let weight = weights.withUnsafeBytes { Array($0.bindMemory(to: Float.self)) }
        let count = pairs.count / 2
        var vertices = [Float]()
        vertices.reserveCapacity(count * 4 * 7)
        var indices = [UInt32]()
        indices.reserveCapacity(count * 6)
        for i in 0..<count {
            let a = Int(pairs[i * 2]), b = Int(pairs[i * 2 + 1])
            let from = (points[a * 3], points[a * 3 + 1], points[a * 3 + 2])
            let to = (points[b * 3], points[b * 3 + 1], points[b * 3 + 2])
            let along = (to.0 - from.0, to.1 - from.1, to.2 - from.2)
            for (end, side) in [(from, Float(1)), (from, -1), (to, 1), (to, -1)] {
                vertices += [end.0, end.1, end.2, along.0, along.1, along.2, side * weight[a]]
            }
            let start = UInt32(i * 4)
            indices += [start, start + 1, start + 2, start + 2, start + 1, start + 3]
        }
        return (vertices.withUnsafeBufferPointer { Data(buffer: $0) }, indices.withUnsafeBufferPointer { Data(buffer: $0) })
    }
}
