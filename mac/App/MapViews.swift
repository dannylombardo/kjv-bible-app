import KJVCore
import MapKit
import SwiftUI

struct Pin: Equatable, Identifiable {
    let id: Int
    let title: String
    let lat: Double
    let lon: Double
    var number: Int?
}

/// Apple's map with pins, and a route through them for a journey.
struct MapCanvas: NSViewRepresentable {
    let pins: [Pin]
    var route: NSColor?
    @Binding var selection: Int?
    var satellite = false
    var tint = NSColor.controlAccentColor

    final class Mark: MKPointAnnotation {
        let pin: Pin
        init(_ pin: Pin) {
            self.pin = pin
            super.init()
            title = pin.title
            coordinate = CLLocationCoordinate2D(latitude: pin.lat, longitude: pin.lon)
        }
    }

    final class Coordinator: NSObject, MKMapViewDelegate {
        var map: MapCanvas
        var pins: [Pin] = []
        var marks: [Int: Mark] = [:]
        /// True while the app itself moves the selection.
        var quiet = false
        init(_ map: MapCanvas) { self.map = map }

        func mapView(_ view: MKMapView, viewFor annotation: MKAnnotation) -> MKAnnotationView? {
            if annotation is MKClusterAnnotation {
                let v = MKMarkerAnnotationView(annotation: annotation, reuseIdentifier: "group")
                v.markerTintColor = map.route ?? map.tint
                return v
            }
            guard let mark = annotation as? Mark else { return nil }
            let v = view.dequeueReusableAnnotationView(withIdentifier: "pin") as? MKMarkerAnnotationView ?? MKMarkerAnnotationView(annotation: mark, reuseIdentifier: "pin")
            v.annotation = mark
            v.markerTintColor = map.route ?? map.tint
            v.glyphText = mark.pin.number.map(String.init)
            v.glyphImage = mark.pin.number == nil ? NSImage(systemSymbolName: "mappin", accessibilityDescription: nil) : nil
            v.clusteringIdentifier = map.route == nil && pins.count > 60 ? "places" : nil
            v.displayPriority = map.route == nil && pins.count > 60 ? .defaultHigh : .required
            v.titleVisibility = .adaptive
            return v
        }

        func mapView(_ view: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            let r = MKPolylineRenderer(overlay: overlay)
            r.strokeColor = (map.route ?? .controlAccentColor).withAlphaComponent(0.85)
            r.lineWidth = 3.5
            r.lineJoin = .round
            return r
        }

        func mapView(_ view: MKMapView, didSelect annotationView: MKAnnotationView) {
            if quiet { return }
            let annotation = annotationView.annotation
            if let mark = annotation as? Mark {
                map.selection = mark.pin.id
            } else if let cluster = annotation as? MKClusterAnnotation {
                view.showAnnotations(cluster.memberAnnotations, animated: true)
            }
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeNSView(context: Context) -> MKMapView {
        let view = MKMapView()
        view.delegate = context.coordinator
        view.showsCompass = true
        view.showsZoomControls = true
        view.showsScale = true
        view.region = MKCoordinateRegion(center: .init(latitude: 32.2, longitude: 36), span: .init(latitudeDelta: 9, longitudeDelta: 12))
        return view
    }

    func updateNSView(_ view: MKMapView, context: Context) {
        let c = context.coordinator
        c.map = self
        let style: MKMapConfiguration
        if satellite {
            style = MKHybridMapConfiguration(elevationStyle: .realistic)
        } else {
            let plain = MKStandardMapConfiguration(elevationStyle: .realistic, emphasisStyle: .muted)
            plain.pointOfInterestFilter = .excludingAll
            style = plain
        }
        if type(of: view.preferredConfiguration) != type(of: style) || view.preferredConfiguration.elevationStyle != style.elevationStyle {
            view.preferredConfiguration = style
        }
        c.quiet = true
        defer { c.quiet = false }
        if c.pins != pins {
            view.removeAnnotations(Array(c.marks.values))
            view.removeOverlays(view.overlays)
            c.pins = pins
            c.marks = Dictionary(pins.map { ($0.id, Mark($0)) }, uniquingKeysWith: { a, _ in a })
            view.addAnnotations(Array(c.marks.values))
            if route != nil && pins.count > 1 {
                let points = pins.map { CLLocationCoordinate2D(latitude: $0.lat, longitude: $0.lon) }
                view.addOverlay(MKPolyline(coordinates: points, count: points.count))
            }
            // Show them all, unless this is the whole atlas.
            if !pins.isEmpty && pins.count < 200 { DispatchQueue.main.async { Self.fit(view, pins) } }
        }
        let chosen = (view.selectedAnnotations.first as? Mark)?.pin.id
        if let selection, chosen != selection, let mark = c.marks[selection] {
            view.selectAnnotation(mark, animated: true)
            let inside = view.visibleMapRect.insetBy(dx: view.visibleMapRect.width * 0.12, dy: view.visibleMapRect.height * 0.12)
            let near = view.region.span.longitudeDelta < 6
            if !near || !inside.contains(MKMapPoint(mark.coordinate)) {
                let span = route != nil ? min(view.region.span.longitudeDelta, 12) : min(view.region.span.longitudeDelta, 3)
                view.setRegion(MKCoordinateRegion(center: mark.coordinate, span: .init(latitudeDelta: span, longitudeDelta: span)), animated: true)
            }
        } else if selection == nil, chosen != nil {
            view.deselectAnnotation(view.selectedAnnotations.first, animated: true)
        }
    }

    // A map has no size of its own; it takes the space it is given.
    func sizeThatFits(_ proposal: ProposedViewSize, nsView: MKMapView, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions(by: CGSize(width: 400, height: 400))
    }

    private static func fit(_ view: MKMapView, _ pins: [Pin]) {
        let rect = pins.reduce(MKMapRect.null) {
            $0.union(MKMapRect(origin: MKMapPoint(CLLocationCoordinate2D(latitude: $1.lat, longitude: $1.lon)), size: MKMapSize(width: 1, height: 1)))
        }
        let least = 60_000 * MKMapPointsPerMeterAtLatitude(32)
        let wide = rect.insetBy(dx: min(0, (rect.width - least) / 2), dy: min(0, (rect.height - least) / 2))
        view.setVisibleMapRect(wide, edgePadding: NSEdgeInsets(top: 70, left: 60, bottom: 50, right: 60), animated: false)
    }
}

private struct SatelliteToggle: ToolbarContent {
    @Binding var on: Bool
    var body: some ToolbarContent {
        ToolbarItem { Toggle(isOn: $on) { Label("Satellite", systemImage: "globe.americas") }.help("Show satellite pictures") }
    }
}

// MARK: - Atlas

struct AtlasView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let passage: Int?
    let place: Int?
    @State private var filter = ""
    @AppStorage("satellite") private var satellite = false

    private var places: [Place] {
        let all = passage.map(app.bible.places(in:)) ?? app.bible.places
        let q = filter.trimmed
        return q.isEmpty ? all : all.filter { $0.name.localizedCaseInsensitiveContains(q) }
    }

    var body: some View {
        let places = places
        ListAndDetail(width: 230) {
            VStack(spacing: 0) {
                FilterField(prompt: "Find a place", text: $filter)
                if let passage {
                    HStack {
                        Text("In \(app.bible.label(passage))").lineLimit(1)
                        Spacer()
                        Button("Show All") { window.show(.atlas(passage: nil, place: place)) }.buttonStyle(.reference)
                    }
                    .padding(.horizontal, 12).padding(.bottom, 8)
                }
                ScrollViewReader { proxy in
                    List(places, selection: selection) { p in
                        VStack(alignment: .leading) {
                            Text(p.name)
                            if !p.region.isEmpty { Text(p.region).font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                    .overlay { if places.isEmpty { ContentUnavailableView("No Places", systemImage: "map") } }
                    .onChange(of: place, initial: true) { if let place { proxy.scrollTo(place) } }
                }
            }
        } detail: {
            MapCanvas(pins: places.map { Pin(id: $0.id, title: $0.name, lat: $0.lat, lon: $0.lon) }, selection: selection, satellite: satellite, tint: app.style.accentColor)
        }
        .toolbar { SatelliteToggle(on: $satellite) }
    }

    private var selection: Binding<Int?> {
        Binding(get: { place }, set: { id in
            window.show(.atlas(passage: passage, place: id))
            if id != nil { window.showInspector = true }
        })
    }
}

struct PlaceInspector: View {
    @Environment(AppModel.self) private var app
    let id: Int?

    var body: some View {
        if let p = id.flatMap(app.bible.place) {
            let verses = app.bible.verses(app.bible.verses(mentioning: p.id))
            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(p.name).font(.title2.weight(.semibold))
                    if !p.region.isEmpty { Text(p.region).foregroundStyle(.secondary) }
                    if !p.about.isEmpty {
                        ScrollView { Text(linkified(p.about, app.bible)).lineSpacing(2).textSelection(.enabled).frame(maxWidth: .infinity, alignment: .leading) }
                            .frame(maxHeight: 150).fixedSize(horizontal: false, vertical: true)
                    }
                    Text(verses.count == 1 ? "1 verse" : "\(verses.count) verses").font(.callout).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                Divider()
                VerseList(verses.map { Hit(verse: $0, words: Set(p.name.lowercased().split(separator: " ").map(String.init))) })
            }
        } else {
            ContentUnavailableView("No Place Selected", systemImage: "mappin.and.ellipse", description: Text("Click a pin to read about the place and find it in the Bible."))
        }
    }
}

// MARK: - Journeys

struct JourneysView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let journey: Int?
    @AppStorage("satellite") private var satellite = false

    var body: some View {
        ListAndDetail(width: 250) {
            List(app.bible.journeys, selection: Binding(get: { journey }, set: { if let id = $0 { open(id) } })) { j in
                HStack(alignment: .firstTextBaseline, spacing: 9) {
                    Circle().fill(Color(hex: j.color)).frame(width: 10, height: 10).accessibilityHidden(true)
                    VStack(alignment: .leading) {
                        Text(j.name)
                        Text(TimelineYears.span(j.start, j.end)).font(.caption).foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 2)
            }
        } detail: {
            if let j = app.bible.journeys.first(where: { $0.id == journey }) {
                let stops = app.bible.stops(j.id)
                MapCanvas(pins: stops.enumerated().map { i, s in Pin(id: s.seq, title: s.name, lat: s.lat, lon: s.lon, number: i + 1) },
                          route: NSColor(rgb: Int(j.color.dropFirst(), radix: 16) ?? 0), selection: stop, satellite: satellite)
                    .overlay(alignment: .bottom) { StopControls(stops: stops, stop: stop).padding(20) }
                    .id(j.id)
            } else {
                ContentUnavailableView("Journeys of the Bible", systemImage: Area.journeys.symbol, description: Text("Choose a journey to follow it on the map."))
            }
        }
        .toolbar { SatelliteToggle(on: $satellite) }
    }

    private var stop: Binding<Int?> { Binding(get: { window.stop }, set: { window.stop = $0 }) }

    private func open(_ id: Int) {
        window.stop = nil
        window.showInspector = true
        window.show(.journeys(id))
    }
}

/// Previous, play and next, to follow a journey stop by stop.
private struct StopControls: View {
    let stops: [JourneyStop]
    @Binding var stop: Int?
    @State private var playing = false

    private var index: Int? { stops.firstIndex { $0.seq == stop } }

    var body: some View {
        HStack(spacing: 14) {
            Button { playing = false; step(-1) } label: { Image(systemName: "backward.end.fill") }
                .disabled((index ?? 0) == 0).accessibilityLabel("Previous stop")
            Button { if index == stops.count - 1 { stop = nil }; playing.toggle() } label: { Image(systemName: playing ? "pause.fill" : "play.fill").font(.title3).frame(width: 20) }
                .accessibilityLabel(playing ? "Pause" : "Follow the journey")
            Button { playing = false; step(1) } label: { Image(systemName: "forward.end.fill") }
                .disabled(index == stops.count - 1).accessibilityLabel("Next stop")
            Text(index.map { "\($0 + 1) of \(stops.count): \(stops[$0].name)" } ?? "\(stops.count) stops").monospacedDigit()
        }
        .buttonStyle(.borderless)
        .padding(.horizontal, 18).padding(.vertical, 10)
        .background(.regularMaterial, in: .capsule)
        .task(id: playing) {
            while playing && !Task.isCancelled {
                step(1)
                try? await Task.sleep(for: .seconds(3))
                if index == stops.count - 1 { playing = false }
            }
        }
    }

    private func step(_ by: Int) {
        let i = min(max(0, index.map { $0 + by } ?? 0), stops.count - 1)
        if stops.indices.contains(i) { stop = stops[i].seq }
    }
}

struct JourneyInspector: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let id: Int?

    var body: some View {
        if let j = app.bible.journeys.first(where: { $0.id == id }) {
            let stops = app.bible.stops(j.id)
            VStack(alignment: .leading, spacing: 0) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(j.name).font(.title2.weight(.semibold))
                    Text(TimelineYears.span(j.start, j.end)).foregroundStyle(.secondary)
                    Text(j.about)
                }
                .padding(16)
                Divider()
                ScrollViewReader { proxy in
                    List(Array(stops.enumerated()), id: \.element.seq, selection: Binding(get: { window.stop }, set: { window.stop = $0 })) { i, s in
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Text("\(i + 1)").font(.callout.weight(.bold)).monospacedDigit().foregroundStyle(Color(hex: j.color)).frame(width: 22, alignment: .trailing)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(s.name).fontWeight(.medium)
                                if !s.note.isEmpty { Text(s.note).font(.callout) }
                                if s.verse > 0 { Button(app.bible.label(s.verse)) { window.read(s.verse) }.buttonStyle(.reference).font(.callout) }
                            }
                        }
                        .padding(.vertical, 4)
                    }
                    .onChange(of: window.stop) { if let s = window.stop { withAnimation { proxy.scrollTo(s, anchor: .center) } } }
                }
            }
        } else {
            ContentUnavailableView("No Journey Selected", systemImage: Area.journeys.symbol)
        }
    }
}
