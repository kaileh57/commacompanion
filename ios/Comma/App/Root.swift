import SwiftUI

/// Home is the root of the stack. The map and the drive live on it; the five pages push over it.
struct Root: View {
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette
    @Environment(\.reduced) private var reduced

    var body: some View {
        @Bindable var router = session.router
        NavigationStack(path: $router.path) {
            GeometryReader { geo in
                Motion(progress: session.progress, reveal: session.reveal) { flight, reveal in
                    let frame = Frame(safe: geo.size, insets: geo.safeAreaInsets)
                    ZStack(alignment: .top) {
                        palette.bg
                        if session.visibleTrip != nil || session.picker.open || reveal > 0 {
                            DriveScreen(flight: flight, reveal: reveal, frame: frame)
                        }
                        HomeScreen(flight: flight, reveal: reveal, frame: frame)
                            .opacity(flight.progress >= 1 ? 0 : 1)
                            .allowsHitTesting(!session.flying && session.visibleTrip == nil)
                    }
                    .frame(width: frame.size.width, height: frame.size.height)
                    .coordinateSpace(.named(Frame.space))
                }
                .ignoresSafeArea()
            }
            .ignoresSafeArea(.keyboard)
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: Destination.self) { PageHost(destination: $0) }
        }
        .sheet(isPresented: Binding(get: { router.panel != nil }, set: { if !$0 { router.panel = nil } })) {
            PanelSheet(panel: router.shown).environment(session)
        }
        .onChange(of: reduced, initial: true) { _, on in session.reduced = on }
    }
}

/// The whole screen and the part of it clear of the system's bars.
struct Frame: Equatable {
    static let space = "root"
    let size: CGSize
    let insets: EdgeInsets

    init(safe: CGSize, insets: EdgeInsets) {
        size = CGSize(width: safe.width + insets.leading + insets.trailing, height: safe.height + insets.top + insets.bottom)
        self.insets = insets
    }

    var safeHeight: CGFloat { size.height - insets.top - insets.bottom }
    /// Where the car lands on the driving map.
    var anchor: CGPoint { CGPoint(x: size.width * HomeLayout.anchor.x, y: size.height * HomeLayout.anchor.y) }
}

/// One pushed page under the system navigation bar.
struct PageHost: View {
    let destination: Destination
    @Environment(Session.self) private var session
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(spacing: 0) {
            if case .page(let page) = destination {
                PageHeader(title: page.label, back: session.back) {
                    if page == .device {
                        RoundButton(icon: .plus, label: "Pair comma", filled: false) { session.router.open(.pair) }
                    }
                }
            }
            switch destination {
            case .page(.access): AccessPage()
            case .page(.drives): DrivesPage()
            case .page(.places): PlacesPage()
            case .page(.device): DevicePage()
            case .page(.app): ThemePage()
            case .review(let id): ReviewPage(id: id)
            }
        }
        .frame(maxHeight: .infinity, alignment: .top)
        .background(palette.bg)
        .toolbar(.hidden, for: .navigationBar)
    }
}

/// The bar over a pushed page: back, the page's name, and at most one action.
struct PageHeader<End: View>: View {
    let title: String
    var style = TextStyle.title
    let back: () -> Void
    @ViewBuilder var end: () -> End

    var body: some View {
        HStack(spacing: Space.sm) {
            RoundButton(icon: .back, label: "Back", filled: false, action: back)
            Line(title, style).frame(maxWidth: .infinity, alignment: .leading)
            end()
        }
        .padding(.horizontal, Space.md).padding(.vertical, Space.sm)
    }
}

/// The system's edge swipe still goes back, though the pages draw their own bar.
extension UINavigationController: @retroactive UIGestureRecognizerDelegate {
    override open func viewDidLoad() {
        super.viewDidLoad()
        interactivePopGestureRecognizer?.delegate = self
    }

    public func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool { viewControllers.count > 1 }
}
