import SwiftUI

/// The hero: the selected vehicle as a wireframe, turned by a horizontal drag and flown by the drive transition.
struct VehicleStage: View {
    let vehicle: VehicleState
    let flight: FlightState
    @Environment(\.reduced) private var reduced
    @State private var entry = 0.0
    @State private var angle = 0.0
    @State private var held = 0.0
    @State private var swap = 0.0
    @State private var shown: VehicleState?

    /// Degrees of orbit for each point dragged.
    private static let turnRate = 0.63

    var body: some View {
        let car = shown?.id == vehicle.id ? vehicle : shown ?? vehicle
        StageMotion(car: car.body, flight: flight, entry: reduced ? 1 : entry, angle: angle, swap: swap)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: Space.md).onChanged { drag in
                // The camera orbits against the finger, so the side of the car under it follows the drag.
                angle = held - drag.translation.width * Self.turnRate
            }.onEnded { _ in settle() }, isEnabled: flight.progress == 0)
            .accessibilityLabel("\(car.name) · 3D view")
            .onAppear { withAnimation(.spring(response: 0.7, dampingFraction: 0.87)) { entry = 1 } }
            .task(id: vehicle.id) { await change() }
    }

    private func settle() {
        let rest = (angle / 360).rounded() * 360
        withAnimation(reduced ? nil : .spring(response: 0.9, dampingFraction: 0.79)) { angle = rest } completion: {
            angle = 0
            held = 0
        }
        held = rest
    }

    /// The outgoing car turns off-stage and dissolves; the incoming one glides in from the other side.
    private func change() async {
        guard let last = shown, last.id != vehicle.id, !reduced else {
            shown = vehicle
            return
        }
        withAnimation(.easeIn(duration: 0.145)) { swap = -1 }
        try? await Task.sleep(for: .milliseconds(150))
        angle = 0
        held = 0
        shown = vehicle
        swap = 1
        withAnimation(.spring(response: 0.34, dampingFraction: 0.85)) { swap = 0 }
    }
}

/// The animated pose. SwiftUI interpolates the three values; every frame re-aims the camera.
private struct StageMotion: View, Animatable {
    let car: Body
    let flight: FlightState
    var entry: Double
    var angle: Double
    var swap: Double
    @Environment(\.palette) private var palette

    var animatableData: AnimatablePair<Double, AnimatablePair<Double, Double>> {
        get { AnimatablePair(entry, AnimatablePair(angle, swap)) }
        set { (entry, angle, swap) = (newValue.first, newValue.second.first, newValue.second.second) }
    }

    var body: some View {
        GeometryReader { geo in
            let frame = StageFrame(body: car, canvas: SIMD4(UIColor(palette.bg)), mesh: SIMD4(UIColor(palette.mesh)),
                                   accent: SIMD4(UIColor(palette.active)),
                                   yaw: flight.yaw - (1 - entry) * 9 + angle * (1 - flight.orbit) + swap * 25,
                                   pitch: flight.pitch)
            StageView(frame: frame)
                .opacity(((1 - abs(swap)) * entry).clamped(0.01, 1))
                .scaleEffect(0.91 + 0.09 * entry)
                .offset(x: swap * geo.size.width * 0.14)
        }
    }
}
