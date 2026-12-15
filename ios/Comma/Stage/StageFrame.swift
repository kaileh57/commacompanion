import simd
import UIKit

/// One camera pose and set of inks for the vehicle. The camera orbits; the car never moves.
struct StageFrame: Equatable {
    var body: Body
    var canvas: SIMD4<Float>
    var mesh: SIMD4<Float>
    var accent: SIMD4<Float>
    var yaw = FlightState.restYaw
    var pitch = FlightState.restPitch
    var wave = -4.0
    var scan = -1.0

    var cameraScale: Double {
        switch body {
        case .truck: 1.21
        case .van: 1.06
        case .hatchback: 0.975
        default: 1
        }
    }

    private var centerHeight: Double {
        switch body {
        case .van: 0.80
        case .suv: 0.72
        case .truck: 0.78
        default: 0.63
        }
    }

    /// Where the camera stands and the matrix that takes the car to the screen.
    func camera(aspect: Double) -> (eye: SIMD3<Float>, matrix: simd_float4x4) {
        let yaw = self.yaw * .pi / 180, pitch = self.pitch * .pi / 180
        let scale = cameraScale
        let distance = 8.3 * scale
        // A broadside view needs more room. Counter the near end's perspective shift on both halves of an orbit.
        let side = max(0, 1 - pow(sin(yaw), 2) * 2.95)
        let vertical = 1.34 + max(0, sin(pitch) - 0.22) * 1.76
        let half = max(2.48 + 0.19 * side * side, vertical * aspect) * scale
        let cx = 0.31 * sin(yaw) * cos(pitch) * scale
        let cy = centerHeight
        let eye = SIMD3<Float>(Float(cx + sin(yaw) * distance * cos(pitch)), Float(cy + distance * sin(pitch)),
                               Float(cos(yaw) * distance * cos(pitch)))
        let target = SIMD3<Float>(Float(cx), Float(cy), 0)
        let back = simd_normalize(eye - target)
        let right = simd_normalize(simd_cross(SIMD3<Float>(0, 1, 0), back))
        let up = simd_cross(back, right)
        let view = simd_float4x4(SIMD4(right.x, up.x, back.x, 0), SIMD4(right.y, up.y, back.y, 0),
                                 SIMD4(right.z, up.z, back.z, 0),
                                 SIMD4(-simd_dot(right, eye), -simd_dot(up, eye), -simd_dot(back, eye), 1))
        let near: Float = 0.05, far: Float = 30
        let sx = Float(distance / half), sy = sx * Float(aspect)
        let projection = simd_float4x4(SIMD4(sx, 0, 0, 0), SIMD4(0, sy, 0, 0),
                                       SIMD4(0, 0, far / (near - far), -1), SIMD4(0, 0, near * far / (near - far), 0))
        return (eye, projection * view)
    }
}

extension SIMD4 where Scalar == Float {
    init(_ color: UIColor) {
        var (r, g, b, a) = (CGFloat(0), CGFloat(0), CGFloat(0), CGFloat(0))
        color.getRed(&r, green: &g, blue: &b, alpha: &a)
        self.init(Float(r), Float(g), Float(b), 1)
    }
}
