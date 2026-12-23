import KJVCore
import SwiftUI

/// A verse in a list: its reference, then its words.
struct VerseRow: View {
    @Environment(AppModel.self) private var app
    let verse: Verse
    var ranges: [NSRange] = []
    var limit: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(app.bible.label(verse.id)).font(.subheadline.weight(.semibold)).foregroundStyle(.tint)
            Text(emphasized(verse.text, ranges)).font(.system(size: 14, design: .serif)).lineSpacing(2).lineLimit(limit)
        }
        .padding(.vertical, 5)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// Verses you can select, open with Return or a double-click, drag out as text, and act on together.
struct VerseList: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.undoManager) private var undo
    @Environment(\.openWindow) private var openWindow
    let hits: [Hit]
    var query: String?
    /// What Delete does with the selected verses.
    var onDelete: (([Int]) -> Void)?
    @State private var selection: Set<Int> = []

    init(_ hits: [Hit], query: String? = nil, onDelete: (([Int]) -> Void)? = nil) {
        self.hits = hits; self.query = query; self.onDelete = onDelete
    }

    var body: some View {
        List(hits, selection: $selection) { hit in
            HStack(alignment: .top, spacing: 10) {
                if let color = app.highlightColors[hit.id] {
                    Capsule().fill(Color(nsColor: Highlight.solid(color))).frame(width: 4).accessibilityHidden(true)
                }
                VerseRow(verse: hit.verse, ranges: query.map { searchRanges(in: hit.verse.text, query: $0) } ?? wordRanges(in: hit.verse.text, matching: hit.words))
            }
            .draggable(app.bible.quotation([verseOf(hit.id) == 0 ? hit.id + 1 : hit.id]))
        }
        .listStyle(.inset)
        .contextMenu(forSelectionType: Int.self) { ids in
            let ids = ids.sorted()
            if let first = ids.first {
                Button("Open in Bible") { window.read(first) }
                Button("Open in New Window") { openWindow(value: Route.read(first)) }
                Divider()
                Button("Copy") { app.copyVerses(ids) }
                Button(ids.allSatisfy(app.bookmarkedVerses.contains) ? "Remove Bookmark" : "Bookmark") { app.toggleBookmarks(ids, undo: undo) }
                HighlightMenu(ids: ids)
                Button("Add Note") { window.go(.notes(app.newNote(on: [first]).id)) }
                if let onDelete {
                    Divider()
                    Button("Delete", role: .destructive) { onDelete(ids) }
                }
            }
        } primaryAction: { ids in
            if let first = ids.min() { window.read(first) }
        }
        .onKeyPress(.return) {
            guard let first = selection.min() else { return .ignored }
            window.read(first)
            return .handled
        }
        .onDeleteCommand(perform: onDelete.map { delete in { delete(selection.sorted()); selection = [] } })
        .onCopyCommand { selection.isEmpty ? [] : [NSItemProvider(object: app.bible.quotation(selection.sorted()) as NSString)] }
    }
}

struct HighlightMenu: View {
    @Environment(AppModel.self) private var app
    @Environment(\.undoManager) private var undo
    let ids: [Int]

    var body: some View {
        Menu("Highlight") {
            ForEach(Highlight.names.indices, id: \.self) { i in
                Button(Highlight.names[i]) { app.highlight(ids, i, undo: undo) }
            }
            Divider()
            Button("Remove Highlight") { app.highlight(ids, nil, undo: undo) }
        }
    }
}

/// A list beside the thing chosen in it, with a border you can drag.
struct ListAndDetail<Side: View, Detail: View>: View {
    var width: CGFloat = 270
    @State private var dragged: CGFloat?
    @State private var before: CGFloat?
    @ViewBuilder let side: Side
    @ViewBuilder let detail: Detail

    var body: some View {
        HStack(spacing: 0) {
            side.frame(width: dragged ?? width).frame(maxHeight: .infinity)
            Divider()
                .ignoresSafeArea()
                .overlay {
                    Color.clear.frame(width: 9).contentShape(.rect)
                        .onHover { $0 ? NSCursor.resizeLeftRight.push() : NSCursor.pop() }
                        .gesture(DragGesture(coordinateSpace: .global)
                            .onChanged { d in
                                let from = before ?? dragged ?? width
                                before = from
                                dragged = min(max(200, from + d.translation.width), 440)
                            }
                            .onEnded { _ in before = nil })
                }
                .zIndex(1)
            detail.frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}

/// A small search field above a list.
struct FilterField: View {
    let prompt: String
    @Binding var text: String

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "magnifyingglass").foregroundStyle(.secondary).accessibilityHidden(true)
            TextField(prompt, text: $text).textFieldStyle(.plain)
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill") }
                    .buttonStyle(.plain).foregroundStyle(.secondary).accessibilityLabel("Clear")
            }
        }
        .padding(.horizontal, 8).padding(.vertical, 6)
        .background(.quaternary.opacity(0.6), in: .rect(cornerRadius: 7))
        .padding(10)
    }
}

/// A heading and what is under it, for the panel on the right.
struct Block<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    init(_ title: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.headline).accessibilityAddTraits(.isHeader)
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Turns "Romans 8:28" and the like into links to the Bible.
func linkified(_ text: String, _ bible: Bible, markdown: Bool = false) -> AttributedString {
    var out = markdown
        ? (try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(text)
        : AttributedString(text)
    let plain = String(out.characters)
    for span in bible.referenceSpans(plain) {
        guard let r = Range(span.range, in: plain) else { continue }
        let from = out.characters.index(out.startIndex, offsetBy: plain.distance(from: plain.startIndex, to: r.lowerBound))
        let to = out.characters.index(from, offsetBy: plain.distance(from: r.lowerBound, to: r.upperBound))
        out[from..<to].link = Route.url("read", span.id)
    }
    return out
}

/// A reference you can click, in the accent color.
struct ReferenceStyle: ButtonStyle {
    @State private var over = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.foregroundStyle(.tint).underline(over).opacity(configuration.isPressed ? 0.6 : 1)
            .contentShape(.rect).onHover { over = $0 }
    }
}

extension ButtonStyle where Self == ReferenceStyle {
    static var reference: ReferenceStyle { ReferenceStyle() }
}

/// Buttons that wrap onto as many lines as they need.
struct Flow: Layout {
    var spacing: CGFloat = 6

    private func arrange(_ width: CGFloat, _ views: Subviews) -> (points: [CGPoint], size: CGSize) {
        var points: [CGPoint] = []
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0, widest: CGFloat = 0
        for v in views {
            let s = v.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0 && x + s.width > width { x = 0; y += row + spacing; row = 0 }
            points.append(CGPoint(x: x, y: y))
            x += s.width + spacing
            row = max(row, s.height)
            widest = max(widest, x - spacing)
        }
        return (points, CGSize(width: widest, height: y + row))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(proposal.width ?? .infinity, subviews).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (v, p) in zip(subviews, arrange(bounds.width, subviews).points) {
            v.place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }
}
