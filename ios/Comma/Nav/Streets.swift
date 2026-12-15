import MapKit
import SwiftUI

/// The system's streets, flat and quiet, seen through the camera they are handed on every display frame.
struct Streets: UIViewRepresentable {
    let pose: MapPose
    /// How much of the system map's own colour is kept, so its streets sit with the palette.
    static let tint = 0.15

    func makeUIView(context: Context) -> MKMapView {
        let map = MKMapView()
        let look = MKStandardMapConfiguration(elevationStyle: .flat, emphasisStyle: .muted)
        look.pointOfInterestFilter = .excludingAll
        look.showsTraffic = false
        map.preferredConfiguration = look
        map.showsBuildings = false
        map.showsCompass = false
        map.showsScale = false
        map.isUserInteractionEnabled = false
        map.camera = pose.camera
        return map
    }

    func updateUIView(_ map: MKMapView, context: Context) {
        map.camera = pose.camera
    }
}
