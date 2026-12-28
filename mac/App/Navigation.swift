import KJVCore
import Observation
import SwiftUI

/// A place in the app that a window can show. Also what Back and Forward step through.
enum Route: Hashable, Codable {
    case today
    /// Verse 0 is the whole chapter.
    case read(Int)
    case search(String)
    case concordance(String?)
    case strongs(String?)
    case dictionary(String?)
    case compare(ChapterRef)
    case defense(String?)
    case changes(String)
    case timeline(Int?)
    /// Places in a chapter or verse, and one of them chosen.
    case atlas(passage: Int?, place: Int?)
    case journeys(Int?)
    case bookmarks
    case highlights
    case notes(Int?)
    case plans(Int?)
    case ask(verse: Int?)

    var area: Area {
        switch self {
        case .today: .today
        case .read: .bible
        case .search: .search
        case .concordance: .concordance
        case .strongs: .strongs
        case .dictionary: .dictionary
        case .compare: .compare
        case .defense, .changes: .defense
        case .timeline: .timeline
        case .atlas: .atlas
        case .journeys: .journeys
        case .bookmarks: .bookmarks
        case .highlights: .highlights
        case .notes: .notes
        case .plans: .plans
        case .ask: .ask
        }
    }

    /// kjvbible://read/43003016, kjvbible://note/12, and for typing by hand, kjvbible://John 3:16
    init?(url: URL, bible: Bible) {
        guard url.scheme == "kjvbible" else { return nil }
        let value = url.lastPathComponent
        switch url.host() {
        case "read": guard let id = Int(value) else { return nil }; self = .read(id)
        case "note": self = .notes(Int(value))
        case "places": self = .atlas(passage: Int(value), place: nil)
        case "place": self = .atlas(passage: nil, place: Int(value))
        case "timeline": self = .timeline(Int(value))
        case "journey": self = .journeys(Int(value))
        case "strongs": self = .strongs(Bible.baseStrong(value))
        case "word": self = .dictionary(value)
        default:
            let text = url.absoluteString.dropFirst("kjvbible://".count).replacingOccurrences(of: "/", with: " ")
            guard let id = bible.parseReference(text.removingPercentEncoding ?? "") else { return nil }
            self = .read(id)
        }
    }

    static func url(_ kind: String, _ value: Any) -> URL {
        URL(string: "kjvbible://\(kind)/\("\(value)".addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? "")")!
    }
}

enum Area: String, Hashable, CaseIterable, Identifiable {
    case today, bible, ask
    case search, concordance, strongs, dictionary, compare, defense
    case timeline, atlas, journeys
    case bookmarks, highlights, notes, plans

    var id: String { rawValue }

    var title: String {
        switch self {
        case .today: "Today"
        case .bible: "Bible"
        case .ask: "Ask"
        case .search: "Search"
        case .concordance: "Concordance"
        case .strongs: "Strong's Lexicon"
        case .dictionary: "Webster's 1828"
        case .compare: "Compare Versions"
        case .defense: "Defending the KJV"
        case .timeline: "Timeline"
        case .atlas: "Atlas"
        case .journeys: "Journeys"
        case .bookmarks: "Bookmarks"
        case .highlights: "Highlights"
        case .notes: "Notes"
        case .plans: "Reading Plans"
        }
    }

    var symbol: String {
        switch self {
        case .today: "sun.max"
        case .bible: "book"
        case .ask: "sparkles"
        case .search: "magnifyingglass"
        case .concordance: "text.magnifyingglass"
        case .strongs: "character.book.closed"
        case .dictionary: "text.book.closed"
        case .compare: "rectangle.split.2x1"
        case .defense: "shield"
        case .timeline: "calendar.day.timeline.left"
        case .atlas: "map"
        case .journeys: "point.topleft.down.to.point.bottomright.curvepath"
        case .bookmarks: "bookmark"
        case .highlights: "highlighter"
        case .notes: "note.text"
        case .plans: "checklist"
        }
    }

    static let reading: [Area] = [.today, .bible, .ask]
    static let study: [Area] = [.search, .concordance, .strongs, .dictionary, .compare, .defense]
    static let explore: [Area] = [.timeline, .atlas, .journeys]
    static let mine: [Area] = [.bookmarks, .highlights, .notes, .plans]

    /// Sections with something to show in the panel on the right.
    var hasInspector: Bool { [.bible, .timeline, .atlas, .journeys].contains(self) }
}

enum InspectorTab: String, CaseIterable, Identifiable {
    case study, original, references, versions, notes
    var id: String { rawValue }
    var title: String { self == .original ? "Hebrew & Greek" : self == .references ? "Cross References" : rawValue.capitalizedFirst }
    var symbol: String {
        switch self {
        case .study: "text.magnifyingglass"
        case .original: "character.book.closed"
        case .references: "arrow.triangle.branch"
        case .versions: "rectangle.split.2x1"
        case .notes: "note.text"
        }
    }
}

/// One window: where it is, where it has been, and what is selected in it.
@MainActor @Observable
final class WindowModel {
    private(set) var route: Route
    private(set) var back: [Route] = []
    private(set) var forward: [Route] = []

    /// The chapter on the page. It stays put while other sections are open.
    private(set) var chapter: ChapterRef
    /// Verses clicked or dragged over on the page.
    var selection: [Int] = []
    /// The Strong's number behind the word that was clicked.
    var strong: String?
    /// Goes up each time the page should scroll to the selected verse.
    private(set) var scrollRequest = 0

    var tab = InspectorTab.study
    var showInspector = true
    var showPassagePicker = false
    /// The stop chosen on a journey's map.
    var stop: Int?
    var searchText = ""
    var searching = false

    @ObservationIgnored let app: AppModel
    /// The page on screen, for Find and Print.
    @ObservationIgnored weak var page: ReaderPage?
    private var bible: Bible { app.bible }

    init(app: AppModel, route: Route = .today) {
        self.app = app
        self.route = .today
        chapter = app.lastRead
        if route != .today { arrive(route) }
    }

    var canGoBack: Bool { !back.isEmpty }
    var canGoForward: Bool { !forward.isEmpty }

    /// Reads the chapter on the page aloud, or pauses it. A chosen verse is where it starts.
    func listen() {
        if app.narrator.chapter == chapter { app.narrator.toggle() } else { app.narrator.play(chapter, verse: selection.first.map(verseOf) ?? 0) }
    }

    /// Goes somewhere new, so that Back returns here.
    func go(_ to: Route) {
        if to != route {
            back.append(route)
            if back.count > 200 { back.removeFirst() }
            forward = []
        }
        arrive(to)
    }

    /// Changes what is chosen in a section's list. Stepping through a list doesn't fill up Back.
    func show(_ to: Route) {
        if to.area == route.area { arrive(to) } else { go(to) }
    }

    func goBack() {
        guard let to = back.popLast() else { return }
        forward.append(route)
        arrive(to)
    }

    func goForward() {
        guard let to = forward.popLast() else { return }
        back.append(route)
        arrive(to)
    }

    private func arrive(_ to: Route) {
        route = to
        if case .read(let id) = to {
            chapter = chapterRef(id)
            app.lastRead = chapter
            selection = verseOf(id) > 0 ? [id] : []
            strong = nil
            scrollRequest += 1
        }
        if case .search(let q) = to { searchText = q } else { searchText = "" }
    }

    /// Opens a section where it was left.
    func open(_ area: Area) {
        if area == route.area { return }
        if let earlier = back.last(where: { $0.area == area }), area != .bible { return go(earlier) }
        switch area {
        case .today: go(.today)
        case .bible: go(.read(selection.first ?? verseID(chapter.book, chapter.chapter, 0)))
        case .ask: go(.ask(verse: nil))
        case .search: go(.search(""))
        case .concordance: go(.concordance(nil))
        case .strongs: go(.strongs(strong))
        case .dictionary: go(.dictionary(nil))
        case .compare: go(.compare(chapter))
        case .defense: go(.defense(nil))
        case .timeline: go(.timeline(nil))
        case .atlas: go(.atlas(passage: nil, place: nil))
        case .journeys: go(.journeys(nil))
        case .bookmarks: go(.bookmarks)
        case .highlights: go(.highlights)
        case .notes: go(.notes(nil))
        case .plans: go(.plans(nil))
        }
    }

    func read(_ id: Int) { go(.read(id)) }
    func read(_ c: ChapterRef) { go(.read(verseID(c.book, c.chapter, 0))) }

    func turnPage(_ offset: Int) {
        if let c = bible.chapter(chapter, offset: offset) { read(c) }
    }

    /// Selects the next or previous verse on the page.
    func stepVerse(_ offset: Int) {
        let verses = bible.chapter(chapter).map(\.id)
        let now = offset > 0 ? selection.max() : selection.min()
        let i = now.flatMap(verses.firstIndex).map { $0 + offset } ?? (offset > 0 ? 0 : verses.count - 1)
        guard verses.indices.contains(i) else { return }
        selection = [verses[i]]
        strong = nil
        scrollRequest += 1
    }

    /// Return in the search field: a reference opens, a Strong's number looks it up, anything else searches.
    func submitSearch() {
        let q = searchText.trimmed
        if q.isEmpty { return }
        if let id = bible.parseReference(q) {
            searchText = ""
            searching = false
            read(id)
        } else if Bible.isStrong(q) {
            searchText = ""
            go(.strongs(Bible.baseStrong(q)))
        } else {
            go(.search(q))
        }
    }

    func inspect(_ tab: InspectorTab) {
        self.tab = tab
        showInspector = true
    }

    func newNote(on verses: [Int]) {
        let note = app.newNote(on: verses)
        if verses.isEmpty || route.area != .bible { go(.notes(note.id)) } else { inspect(.notes) }
    }

    var title: String {
        switch route {
        case .read: bible.label(chapter)
        case .compare(let c): bible.label(c)
        default: route.area.title
        }
    }

    var subtitle: String {
        switch route {
        case .read: selection.isEmpty ? "King James Version" : bible.label(selection)
        case .compare: "Compare Versions"
        default: ""
        }
    }
}

extension FocusedValues {
    @Entry var window: WindowModel?
}

/// Loads something off the main thread whenever `id` changes.
struct Loaded<ID: Hashable, Value, Content: View>: View {
    let id: ID
    let load: @Sendable () -> Value
    @ViewBuilder let content: (Value) -> Content
    @State private var value: Value?

    init(_ id: ID, load: @escaping @Sendable () -> Value, @ViewBuilder content: @escaping (Value) -> Content) {
        self.id = id; self.load = load; self.content = content
    }

    var body: some View {
        Group {
            if let value { content(value) } else { Color.clear.frame(maxWidth: .infinity, minHeight: 1) }
        }
        .task(id: id) {
            let load = self.load
            let result = await Task.detached(priority: .userInitiated) { Box(load()) }.value
            if !Task.isCancelled { value = result.value }
        }
    }
}

struct Box<T>: @unchecked Sendable {
    let value: T
    init(_ value: T) { self.value = value }
}
