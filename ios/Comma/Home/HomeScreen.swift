import SwiftUI

struct HomeScreen: View {
    let flight: FlightState
    let reveal: Double
    let frame: Frame
    @Environment(Session.self) private var session
    @Environment(\.reduced) private var reduced
    /// How much of a downward drag the open picker follows.
    private static let give = 0.48

    var body: some View {
        let state = session.state
        let picker = session.picker
        let keyboard = session.visibleTrip != nil ? session.heldKeyboard : session.keyboard.height
        let layout = HomeLayout(width: frame.size.width, height: frame.safeHeight, reveal: reveal,
                                keyboard: max(keyboard - frame.insets.bottom, 0))
        ScrollView {
            VStack(spacing: 0) {
                HomeHeader(vehicle: state.current, expanded: session.router.fleet) {
                    if picker.open { session.dismissPicker() } else { toggleFleet() }
                }
                .modifier(Lifted(flight: flight)).opacity(layout.heading)
                stage(state.current, layout)
                ActionButton(title: "Start Drive", icon: .navigate) { session.primary() }
                    .disabled(!(picker.startable(state) || state.driving))
                    .padding(.horizontal, Space.gutter)
                    .modifier(Lifted(flight: flight))
                Color.clear.frame(height: layout.gap)
                lower(layout)
                if reveal < 1 { Color.clear.frame(height: Space.gutter) }
            }
            .frame(maxWidth: Space.maxWidth)
            .padding(.top, Space.lg)
            .offset(y: -layout.shift)
        }
        .scrollDisabled(picker.open || flight.progress > 0)
        .scrollBounceBehavior(.basedOnSize)
        .scrollClipDisabled()
        .padding(.top, frame.insets.top)
        .overlay(alignment: .top) { FleetOverlay(frame: frame) }
        .simultaneousGesture(dismissDrag, isEnabled: picker.open && flight.progress == 0)
    }

    private func toggleFleet() {
        session.showFleet(!session.router.fleet)
    }

    /// Pulling the open picker down closes it.
    private var dismissDrag: some Gesture {
        DragGesture(minimumDistance: Space.lg).onChanged { drag in
            session.picker.pull = reduced ? 0 : drag.translation.height.clamped(0, Space.button * 3) * Self.give
        }.onEnded { drag in
            if drag.translation.height > Space.button { session.dismissPicker() }
            withAnimation(.spring(response: 0.25, dampingFraction: 0.82)) { session.picker.pull = 0 }
        }
    }

    private func stage(_ vehicle: VehicleState, _ layout: HomeLayout) -> some View {
        let fit = (layout.stage - layout.collapse) / layout.stage
        let drop = CGSize(width: frame.anchor.x - session.stageCenter.x, height: frame.anchor.y - session.stageCenter.y)
        return Color.clear.frame(height: layout.stage - layout.collapse)
            .onGeometryChange(for: CGPoint.self) { proxy in
                let box = proxy.frame(in: .named(Frame.space))
                return CGPoint(x: box.midX, y: box.midY)
            } action: { center in
                if !session.flying && session.visibleTrip == nil { session.stageCenter = center }
            }
            .overlay {
                VehicleStage(vehicle: vehicle, flight: reduced ? FlightState(progress: 0) : flight)
                    .frame(height: layout.stage)
                    .scaleEffect(flight.scale * (fit + (1 - fit) * flight.descent))
                    .offset(x: drop.width * flight.descent,
                            y: drop.height * flight.descent - Space.gutter * sin(flight.orbit * .pi))
                    .opacity(reduced ? 1 - flight.lift : 1 - flight.puck)
                    .allowsHitTesting(!session.picker.open)
            }
            .contentShape(Rectangle())
            .onTapGesture { if session.picker.open { session.dismissPicker() } }
    }

    private func lower(_ layout: HomeLayout) -> some View {
        ZStack(alignment: .top) {
            if reveal < 1 {
                HomeMenu(vehicle: session.state.current, space: layout.space)
                    .modifier(Lifted(flight: flight))
                    .opacity(1 - reveal)
                    .offset(y: reduced ? 0 : Space.gutter * reveal)
                    .allowsHitTesting(!session.picker.open)
            }
            if session.picker.open || reveal > 0 {
                DestinationPicker()
                    .frame(height: layout.panel)
                    .offset(y: reduced ? 0 : Space.xl * (1 - reveal) + session.picker.pull)
                    .opacity(reveal)
                    .modifier(Lifted(flight: flight))
            }
        }
        .padding(.horizontal, layout.insets)
    }
}
