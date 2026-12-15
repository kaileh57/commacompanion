import MetalKit
import SwiftUI

/// The Metal surface. It is transparent, so the whole stage can be moved and faded by SwiftUI in flight.
struct StageView: UIViewRepresentable {
    let frame: StageFrame

    final class Coordinator { var renderer: StageRenderer? }
    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> MTKView {
        let view = MTKView()
        view.backgroundColor = .clear
        view.isOpaque = false
        view.isUserInteractionEnabled = false
        // The car is drawn only when its pose changes.
        view.isPaused = true
        view.enableSetNeedsDisplay = true
        context.coordinator.renderer = StageRenderer(view: view)
        view.delegate = context.coordinator.renderer
        return view
    }

    func updateUIView(_ view: MTKView, context: Context) {
        guard context.coordinator.renderer?.frame != frame else { return }
        context.coordinator.renderer?.frame = frame
        view.setNeedsDisplay()
    }
}
