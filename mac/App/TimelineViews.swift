import AppKit
import KJVCore
import SwiftUI

struct TimelineScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let item: Int?
    @SceneStorage("timelineTab") private var tab = Tab.chart
    @State private var zoom = 1.6

    enum Tab: String, CaseIterable, Identifiable {
        case chart = "Chart", events = "Events", kings = "Kings & Prophets", books = "Books"
        var id: String { rawValue }
    }

    var body: some View {
        Group {
            switch tab {
            case .chart:
                TimelineChart(items: app.bible.timeline, selection: selection, zoom: $zoom)
                    .overlay(alignment: .bottomTrailing) { zoomControl }
            case .events: ItemTable(items: app.bible.timeline.filter { $0.kind == .event }, columns: .events, selection: selection)
            case .kings: ItemTable(items: app.bible.timeline.filter { [.united, .judah, .israel, .prophet].contains($0.kind) }, columns: .kings, selection: selection)
            case .books: ItemTable(items: app.bible.timeline.filter { $0.kind == .book }, columns: .books, selection: selection)
            }
        }
        .toolbar {
            ToolbarItem(placement: .principal) {
                Picker("Show", selection: $tab) { ForEach(Tab.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.segmented)
            }
        }
    }

    private var selection: Binding<Int?> {
        Binding(get: { item }, set: { id in
            window.show(.timeline(id))
            if id != nil { window.showInspector = true }
        })
    }

    private var zoomControl: some View {
        HStack(spacing: 6) {
            Button { zoom = max(TimelineCanvas.zooms.lowerBound, zoom / 1.5) } label: { Image(systemName: "minus.magnifyingglass") }
                .accessibilityLabel("Zoom out")
            Slider(value: Binding(get: { log(zoom) }, set: { zoom = exp($0) }),
                   in: log(TimelineCanvas.zooms.lowerBound)...log(TimelineCanvas.zooms.upperBound))
                .frame(width: 130).accessibilityLabel("Zoom")
            Button { zoom = min(TimelineCanvas.zooms.upperBound, zoom * 1.5) } label: { Image(systemName: "plus.magnifyingglass") }
                .accessibilityLabel("Zoom in")
        }
        .buttonStyle(.borderless)
        .padding(.horizontal, 12).padding(.vertical, 8)
        .background(.regularMaterial, in: .capsule)
        .padding(18)
    }
}

/// What the panel shows for a chosen event, king, prophet or book.
struct TimelineInspector: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let id: Int?

    var body: some View {
        if let t = app.bible.timeline.first(where: { $0.id == id }) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(t.kind.label).font(.caption).foregroundStyle(.secondary)
                        Text(t.title).font(.title2.weight(.semibold))
                        Text([t.span, t.length].filter { !$0.isEmpty }.joined(separator: "  ·  ")).foregroundStyle(.secondary)
                    }
                    if t.kind == .book { Text("Written \(t.written)") }
                    if t.tag == "right" { Label("Did that which was right in the sight of the LORD", systemImage: "checkmark.circle").foregroundStyle(Color(nsColor: KingColor.right)) }
                    if t.tag == "evil" { Label("Did evil in the sight of the LORD", systemImage: "xmark.circle").foregroundStyle(Color(nsColor: KingColor.evil)) }
                    if !t.note.isEmpty { Text(linkified(t.note, app.bible)).lineSpacing(3).textSelection(.enabled) }
                    if t.verse > 0, let v = app.bible.versesInOrder([t.verse]).first {
                        Button { window.read(t.verse) } label: { VerseRow(verse: v).contentShape(.rect) }.buttonStyle(.plain)
                    }
                    if let p = app.bible.place(t.place) {
                        LinkRow(p.name, detail: p.region, symbol: "mappin.and.ellipse") { window.go(.atlas(passage: nil, place: p.id)) }
                    }
                }
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        } else {
            ContentUnavailableView("Nothing Selected", systemImage: Area.timeline.symbol, description: Text("Click anything on the timeline to read about it."))
        }
    }
}

// MARK: - Tables

private struct ItemTable: View {
    enum Columns { case events, kings, books }
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let items: [TimelineItem]
    let columns: Columns
    @Binding var selection: Int?
    @State private var order = [KeyPathComparator(\TimelineItem.start)]

    var body: some View {
        Table(items.sorted(using: order), selection: $selection, sortOrder: $order) {
            TableColumn("Date", value: \.start) { Text($0.span).monospacedDigit() }.width(min: 90, ideal: 130)
            TableColumn(columns == .kings ? "Name" : columns == .books ? "Book" : "Event", value: \.title) { t in
                HStack(spacing: 7) {
                    if columns == .kings { Circle().fill(Color(nsColor: KingColor.of(t))).frame(width: 8, height: 8).accessibilityHidden(true) }
                    Text(t.title)
                }
            }
            .width(min: 140, ideal: 260)
            if columns == .books {
                TableColumn("Written", value: \.writtenStart) { Text($0.written).monospacedDigit() }.width(min: 90, ideal: 130)
            } else {
                TableColumn(columns == .kings ? "Office" : "Length", value: columns == .kings ? \.kind.label : \.length) { t in
                    Text(columns == .kings ? t.kind.label : t.length)
                }
                .width(min: 80, ideal: 120)
            }
            TableColumn("Passage", value: \.verse) { t in
                if t.verse > 0 { Button(app.bible.label(t.verse)) { window.read(t.verse) }.buttonStyle(.link) }
            }
            .width(min: 100, ideal: 150)
        }
    }
}

// MARK: - Chart

/// The chart, scrolled and zoomed with the trackpad: two fingers to move, pinch (or Option-scroll) to zoom.
private struct TimelineChart: NSViewRepresentable {
    let items: [TimelineItem]
    @Binding var selection: Int?
    @Binding var zoom: Double

    func makeNSView(context: Context) -> NSScrollView {
        let scroll = NSScrollView()
        scroll.hasHorizontalScroller = true
        scroll.hasVerticalScroller = true
        scroll.autohidesScrollers = true
        scroll.usesPredominantAxisScrolling = false
        scroll.backgroundColor = .textBackgroundColor
        let canvas = TimelineCanvas(items)
        scroll.documentView = canvas
        scroll.contentView.postsBoundsChangedNotifications = true
        canvas.follow(scroll.contentView)
        return scroll
    }

    func updateNSView(_ scroll: NSScrollView, context: Context) {
        guard let canvas = scroll.documentView as? TimelineCanvas else { return }
        canvas.onSelect = { selection = $0 }
        canvas.onZoom = { zoom = $0 }
        canvas.setZoom(zoom)
        let changed = canvas.selected != selection
        canvas.selected = selection
        DispatchQueue.main.async {
            if canvas.isFresh || changed { canvas.reveal(selection) }
        }
    }
}

final class TimelineCanvas: NSView {
    static let zooms = 0.12...14.0

    private struct Lane {
        let title: String
        let items: [TimelineItem]
        var y: CGFloat = 0
        var rows: [Int: Int] = [:]
        var count = 0
    }

    private var lanes: [Lane]
    private var boxes: [(item: TimelineItem, bar: NSRect, whole: NSRect)] = []
    private(set) var pointsPerYear = 1.6
    private(set) var isFresh = true
    var selected: Int? { didSet { needsDisplay = true } }
    var onSelect: (Int?) -> Void = { _ in }
    var onZoom: (Double) -> Void = { _ in }

    private static let font = NSFont.systemFont(ofSize: 11.5)
    private static let rowHeight: CGFloat = 24
    private static let axisHeight: CGFloat = 30
    private static let laneTitle: CGFloat = 26
    private var widths: [Int: CGFloat] = [:]

    init(_ items: [TimelineItem]) {
        func of(_ kinds: TimelineItem.Kind...) -> [TimelineItem] { items.filter { kinds.contains($0.kind) } }
        lanes = [
            Lane(title: "Dispensations", items: of(.dispensation)), Lane(title: "Eras", items: of(.era)),
            Lane(title: "Lifetimes", items: of(.person)), Lane(title: "Kings of all Israel and Judah", items: of(.united, .judah)),
            Lane(title: "Kings of Israel", items: of(.israel)), Lane(title: "Prophets", items: of(.prophet)),
            Lane(title: "Books", items: of(.book)), Lane(title: "Events", items: of(.event)),
        ]
        super.init(frame: .zero)
        for i in items { widths[i.id] = ceil((i.title as NSString).size(withAttributes: [.font: Self.font]).width) }
        arrange()
        setAccessibilityLabel("Timeline chart. The Events, Kings and Prophets, and Books tables list the same things.")
    }

    required init?(coder: NSCoder) { fatalError("Not made from a nib") }

    override var isFlipped: Bool { true }
    override var acceptsFirstResponder: Bool { true }
    // The axis and lane names stay in view, so what is drawn depends on where the chart is scrolled.
    override func prepareContent(in rect: NSRect) { super.prepareContent(in: visibleRect) }

    func follow(_ clip: NSClipView) {
        NotificationCenter.default.addObserver(self, selector: #selector(moved), name: NSView.boundsDidChangeNotification, object: clip)
        NotificationCenter.default.addObserver(self, selector: #selector(moved), name: NSView.frameDidChangeNotification, object: clip)
    }
    @objc private func moved() { needsDisplay = true }

    private func x(_ position: Double) -> CGFloat { 24 + (position - TimelineScale.first) * pointsPerYear }
    private func position(_ x: CGFloat) -> Double { (x - 24) / pointsPerYear + TimelineScale.first }

    private func arrange() {
        boxes = []
        var y = Self.axisHeight
        for l in lanes.indices {
            lanes[l].y = y
            func extent(_ t: TimelineItem) -> (Double, Double) {
                let a = x(TimelineScale.position(t.start)), b = max(a + 8, x(TimelineScale.position(t.end)))
                let label = widths[t.id] ?? 0
                return (a, label + 16 <= b - a ? b : b + label + 6)
            }
            let packed = TimelineScale.pack(lanes[l].items, gap: 10, extent: extent)
            lanes[l].rows = packed.rows
            lanes[l].count = packed.count
            y += Self.laneTitle
            for t in lanes[l].items {
                let e = extent(t)
                let a = x(TimelineScale.position(t.start)), b = max(a + 8, x(TimelineScale.position(t.end)))
                let top = y + CGFloat(packed.rows[t.id] ?? 0) * Self.rowHeight
                boxes.append((t, NSRect(x: a, y: top + 2, width: b - a, height: Self.rowHeight - 5), NSRect(x: a, y: top, width: e.1 - a, height: Self.rowHeight)))
            }
            y += CGFloat(packed.count) * Self.rowHeight + 10
        }
        setFrameSize(NSSize(width: x(TimelineScale.last) + 260, height: y + 60))
        removeAllToolTips()
        for b in boxes { addToolTip(b.whole, owner: "\(b.item.title)\n\(b.item.span)" as NSString, userData: nil) }
        needsDisplay = true
    }

    /// Zooms, keeping the year at `anchor` (or the middle) where it is.
    func setZoom(_ new: Double, anchor: CGFloat? = nil) {
        let new = min(max(new, Self.zooms.lowerBound), Self.zooms.upperBound)
        guard abs(new - pointsPerYear) > 0.0001 else { return }
        let visible = visibleRect
        let at = anchor ?? visible.midX
        let year = position(at)
        pointsPerYear = new
        arrange()
        if visible.width > 0 { scroll(NSPoint(x: max(0, x(year) - (at - visible.minX)), y: visible.minY)) }
    }

    func reveal(_ id: Int?) {
        guard visibleRect.width > 0 else { return }
        defer { isFresh = false }
        guard let box = boxes.first(where: { $0.item.id == id }) else {
            if isFresh { scroll(.zero) }
            return
        }
        if !isFresh && visibleRect.insetBy(dx: 20, dy: 40).intersects(box.bar) { return }
        scroll(NSPoint(x: max(0, box.bar.minX - visibleRect.width * 0.3), y: max(0, box.bar.midY - visibleRect.height / 2)))
    }

    private func color(_ t: TimelineItem) -> NSColor {
        switch t.kind {
        case .dispensation: [.systemIndigo, .systemTeal, .systemBrown, .systemOrange, .systemRed, .systemBlue, .systemPurple][max(0, lanes[0].items.firstIndex(of: t) ?? 0) % 7]
        case .era: .controlAccentColor
        case .person: .systemTeal
        case .united, .judah, .israel: KingColor.of(t)
        case .prophet: .systemPurple
        case .book: .systemBrown
        case .event: .systemOrange
        }
    }

    override func draw(_ dirty: NSRect) {
        let visible = visibleRect
        // The church age, squeezed.
        let gap = NSRect(x: x(TimelineScale.gapStart), y: 0, width: x(TimelineScale.gapEnd) - x(TimelineScale.gapStart), height: bounds.height)
        if gap.intersects(visible) {
            NSColor.quaternarySystemFill.setFill()
            gap.fill()
        }
        let ticks = TimelineScale.ticks(from: position(visible.minX), to: position(visible.maxX), pointsPerYear: pointsPerYear)
        NSColor.separatorColor.withAlphaComponent(0.08).setFill()
        for t in ticks { NSRect(x: x(t.position), y: visible.minY, width: 1, height: visible.height).fill() }

        for b in boxes where b.whole.insetBy(dx: -4, dy: -2).intersects(visible) {
            let c = color(b.item), on = b.item.id == selected
            let path = NSBezierPath(roundedRect: b.bar, xRadius: 5, yRadius: 5)
            c.withAlphaComponent(on ? 0.75 : 0.24).setFill()
            path.fill()
            if on { c.setStroke(); path.lineWidth = 2; path.stroke() }
            let width = widths[b.item.id] ?? 0
            let inside = width + 16 <= b.bar.width
            // A long bar's name stays in view while the bar does.
            let left = inside ? min(max(b.bar.minX + 8, visible.minX + 8), b.bar.maxX - width - 8) : b.bar.maxX + 5
            (b.item.title as NSString).draw(at: NSPoint(x: left, y: b.bar.minY + 2), withAttributes: [
                .font: Self.font, .foregroundColor: on && inside ? NSColor.white : .labelColor,
            ])
        }
        for lane in lanes where lane.y < visible.maxY {
            (lane.title as NSString).draw(at: NSPoint(x: visible.minX + 14, y: lane.y + 8), withAttributes: [
                .font: NSFont.systemFont(ofSize: 11, weight: .bold), .foregroundColor: NSColor.secondaryLabelColor,
            ])
        }

        // The axis, always at the top.
        let axis = NSRect(x: visible.minX, y: visible.minY, width: visible.width, height: Self.axisHeight)
        NSColor.windowBackgroundColor.setFill()
        axis.fill()
        NSColor.separatorColor.setFill()
        NSRect(x: axis.minX, y: axis.maxY - 1, width: axis.width, height: 1).fill()
        for t in ticks {
            NSRect(x: x(t.position), y: axis.maxY - 7, width: 1, height: 6).fill()
            (t.label as NSString).draw(at: NSPoint(x: x(t.position) + 4, y: axis.minY + 8), withAttributes: [
                .font: NSFont.monospacedDigitSystemFont(ofSize: 11, weight: .medium), .foregroundColor: NSColor.secondaryLabelColor,
            ])
        }
    }

    // MARK: Mouse, trackpad and keyboard

    override func mouseDown(with event: NSEvent) {
        window?.makeFirstResponder(self)
        let start = event.locationInWindow, origin = visibleRect.origin
        var dragged = false
        // Drag to move, click to choose.
        while let e = window?.nextEvent(matching: [.leftMouseDragged, .leftMouseUp]) {
            let dx = e.locationInWindow.x - start.x, dy = e.locationInWindow.y - start.y
            if e.type == .leftMouseUp { break }
            if !dragged && hypot(dx, dy) < 4 { continue }
            dragged = true
            NSCursor.closedHand.set()
            scroll(NSPoint(x: origin.x - dx, y: origin.y + dy))
        }
        NSCursor.arrow.set()
        if dragged { return }
        let p = convert(event.locationInWindow, from: nil)
        onSelect(boxes.first { $0.whole.contains(p) }?.item.id)
    }

    override func magnify(with event: NSEvent) {
        setZoom(pointsPerYear * (1 + event.magnification), anchor: convert(event.locationInWindow, from: nil).x)
        onZoom(pointsPerYear)
    }

    override func scrollWheel(with event: NSEvent) {
        guard event.modifierFlags.contains(.option) else { return super.scrollWheel(with: event) }
        setZoom(pointsPerYear * exp(event.scrollingDeltaY * 0.01), anchor: convert(event.locationInWindow, from: nil).x)
        onZoom(pointsPerYear)
    }

    override func keyDown(with event: NSEvent) {
        let all = lanes.flatMap { $0.items.sorted { $0.start < $1.start } }
        let i = all.firstIndex { $0.id == selected }
        switch event.specialKey {
        case .rightArrow: onSelect(all[min(all.count - 1, i.map { $0 + 1 } ?? 0)].id)
        case .leftArrow: onSelect(all[max(0, (i ?? 1) - 1)].id)
        default: super.keyDown(with: event)
        }
    }
}
