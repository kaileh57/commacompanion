import SwiftUI

/// The vehicle models the wireframes were baked from. The type and the symbols are the system's own.
struct LicensesSheet: View {
    @Environment(\.palette) private var palette
    @Environment(\.openURL) private var open
    @State private var expanded: String?

    private struct Credit {
        let title: String, source: String, changes: String
        var reference: String?
    }

    private static let license = "https://creativecommons.org/licenses/by/4.0/"
    private static let host = "https://sketchfab.com/3d-models/"
    private static let credits = [
        Credit(title: "Toyota Prius", source: "toyota-prius-aa599d492d3d4618a1bf5f3786e1bbd9",
               changes: "Reshaped the earlier Prius donor to the 2016 proportions. New bonnet, fascias, lights, liftgate, mirrors, aerial and trim.",
               reference: "https://global.toyota/en/prius20th/evolution/4th/"),
        Credit(title: "Honda Civic Coupe 2020 Metaverse Green",
               source: "honda-civic-coupe-2020-metaverse-green-44603eb069014944a0d2ea56de5a88e9",
               changes: "Scaled and aligned the coupe, simplified brakes and added door, mirror and rim details."),
        Credit(title: "Nissan Leaf 2018", source: "nissan-leaf-2018-424e21ec6667481eb86a7faf59061843",
               changes: "Reassembled shell and wheels, simplified geometry and added glazing, mirrors, handles and door seams."),
        Credit(title: "Mazda CX-5", source: "mazda-cx-5-0ca0354c7b2a41bbb84c835ff046e8e5",
               changes: "Simplified body, wheels and grille. Removed badges and separated glass and trim."),
        Credit(title: "Ford F150 Tremor", source: "ford-f150-tremor-9d08472f29d146e2b37475f9725aad97",
               changes: "Simplified the wheels and shortened the antenna. Added door and bonnet seams, a tailgate, rear lamp outlines and a bumper step."),
        Credit(title: "Generic passenger car pack", source: "generic-passenger-car-pack-20f9af9b8a404d5cb022ac6fe87f21f5",
               changes: "Isolated the minivan, aligned it with the stage and refined the wheel lines."),
    ]

    var body: some View {
        SheetTitle("Licenses", "Vehicles")
        link("Creative Commons", "Attribution 4.0 International", Self.license)
        ForEach(Self.credits, id: \.source) { credit in
            let active = expanded == credit.source
            Rule()
            Button { withAnimation(.easeInOut(duration: 0.15)) { expanded = active ? nil : credit.source } } label: {
                HStack(spacing: Space.md) {
                    VStack(alignment: .leading, spacing: 0) {
                        Line(credit.title)
                        Line("Modified · CC BY 4.0", .detail, palette.muted)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Glyph(active ? .chevronDown : .chevronRight, palette.muted, size: Space.lg)
                }
                .frame(minHeight: Space.row).contentShape(Rectangle())
            }
            .buttonStyle(Press())
            if active {
                Text(credit.changes).font(TextStyle.detail.font).foregroundStyle(palette.muted)
                    .frame(maxWidth: .infinity, alignment: .leading)
                link("Original model", nil, Self.host + credit.source)
                if let reference = credit.reference { link("Dimensions", nil, reference) }
            }
        }
    }

    private func link(_ title: String, _ detail: String?, _ address: String) -> some View {
        Item(icon: .link, title: title, detail: detail, compact: detail == nil, action: {
            if let url = URL(string: address) { open(url) }
        }, end: { Color.clear.frame(width: 0, height: 0) })
    }
}
