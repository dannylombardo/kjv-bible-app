import KJVCore
import SwiftUI

struct MainWindow: View {
    @Environment(AppModel.self) private var app
    @State private var window: WindowModel?
    @SceneStorage("route") private var saved: Data?
    let start: Route?

    var body: some View {
        Group {
            if let window { WindowContent(window: window).environment(window) } else { Color.clear }
        }
        .onAppear {
            guard window == nil else { return }
            let route = start ?? saved.flatMap { try? JSONDecoder().decode(Route.self, from: $0) } ?? .today
            window = WindowModel(app: app, route: route)
            if let window { ScreenTour.begin(window) }
        }
        .onChange(of: window?.route) { saved = window.flatMap { try? JSONEncoder().encode($0.route) } }
        .onOpenURL { url in if let r = Route(url: url, bible: app.bible) { window?.go(r) } }
        .handlesExternalEvents(preferring: ["*"], allowing: ["*"])
    }
}

private struct WindowContent: View {
    @Environment(AppModel.self) private var app
    @Environment(\.undoManager) private var undo
    @Bindable var window: WindowModel
    @State private var styling = false

    var body: some View {
        @Bindable var app = app
        NavigationSplitView {
            Sidebar().navigationSplitViewColumnWidth(min: 190, ideal: 220, max: 320)
        } detail: {
            RouteView(route: window.route)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .navigationTitle(window.title)
                .navigationSubtitle(window.subtitle)
                .toolbar { toolbar }
        }
        .inspector(isPresented: Binding(get: { window.showInspector && window.route.area.hasInspector }, set: { if window.route.area.hasInspector { window.showInspector = $0 } })) {
            Group {
                switch window.route {
                case .timeline(let id): TimelineInspector(id: id)
                case .atlas(_, let id): PlaceInspector(id: id)
                case .journeys(let id): JourneyInspector(id: id)
                default: VerseInspector()
                }
            }
            .inspectorColumnWidth(min: 260, ideal: 320, max: 480)
        }
        .searchable(text: $window.searchText, isPresented: $window.searching, placement: .toolbar, prompt: "Search or go to John 3:16")
        .onSubmit(of: .search) { window.submitSearch() }
        .environment(\.openURL, OpenURLAction { url in
            guard let r = Route(url: url, bible: app.bible) else { return .systemAction }
            window.go(r)
            return .handled
        })
        .focusedSceneValue(\.window, window)
        .alert("Couldn't Save", isPresented: Binding(get: { app.problem != nil }, set: { if !$0 { app.problem = nil } })) {} message: { Text(app.problem ?? "") }
        .frame(minWidth: 860, minHeight: 520)
    }

    @ToolbarContentBuilder private var toolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .navigation) {
            Button { window.goBack() } label: { Label("Back", systemImage: "chevron.backward") }.disabled(!window.canGoBack).help("Back")
            Button { window.goForward() } label: { Label("Forward", systemImage: "chevron.forward") }.disabled(!window.canGoForward).help("Forward")
        }
        if window.route.area == .bible {
            ToolbarItemGroup {
                Button { window.turnPage(-1) } label: { Label("Previous Chapter", systemImage: "arrow.left") }
                    .disabled(app.bible.chapter(window.chapter, offset: -1) == nil).help("Previous Chapter")
                Button { window.turnPage(1) } label: { Label("Next Chapter", systemImage: "arrow.right") }
                    .disabled(app.bible.chapter(window.chapter, offset: 1) == nil).help("Next Chapter")
                let playing = app.narrator.chapter == window.chapter && app.narrator.state == .playing
                Button { window.listen() } label: { Label(playing ? "Pause the Reading" : "Listen", systemImage: playing ? "pause.fill" : "headphones") }
                    .help(playing ? "Pause the Reading (⇧⌘L)" : "Listen to This Chapter (⇧⌘L)")
                let here = [verseID(window.chapter.book, window.chapter.chapter, 0)]
                let on = app.bookmarkedVerses.contains(here[0])
                Button { app.toggleBookmarks(here, undo: undo) } label: { Label("Bookmark Chapter", systemImage: on ? "bookmark.fill" : "bookmark") }
                    .help(on ? "Remove Chapter Bookmark" : "Bookmark This Chapter")
                Button { styling.toggle() } label: { Label("Text Style", systemImage: "textformat.size") }.help("Text Style")
                    .popover(isPresented: $styling, arrowEdge: .bottom) { StylePopover() }
            }
        }
        ToolbarItem {
            Button { window.showPassagePicker.toggle() } label: { Label("Go to Passage", systemImage: "text.book.closed") }.help("Go to Passage (⌘L)")
                .popover(isPresented: $window.showPassagePicker, arrowEdge: .bottom) { PassagePicker() }
        }
        if window.route.area.hasInspector {
            ToolbarItem { Button { window.showInspector.toggle() } label: { Label("Inspector", systemImage: "sidebar.trailing") }.help("Show or Hide the Inspector") }
        }
    }
}

private struct RouteView: View {
    @Environment(AppModel.self) private var app
    let route: Route

    var body: some View {
        switch route {
        case .today: TodayView()
        case .read: ReaderView()
        case .search(let q): SearchView(query: q)
        case .concordance(let w): ConcordanceView(word: w)
        case .strongs(let s): StrongsView(strong: s)
        case .dictionary(let w): DictionaryView(word: w)
        case .compare(let c): CompareView(chapter: c)
        case .defense(let p): DefenseView(page: p, changes: nil)
        case .changes(let w): DefenseView(page: nil, changes: w)
        case .timeline(let i): TimelineScreen(item: i)
        case .atlas(let passage, let place): AtlasView(passage: passage, place: place)
        case .journeys(let j): JourneysView(journey: j)
        case .bookmarks: BookmarksView()
        case .highlights: HighlightsView()
        case .notes(let n): NotesView(note: n)
        case .plans(let p): PlansView(plan: p)
        case .ask(let v): AskView(verse: v)
        }
    }
}

private struct Sidebar: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @AppStorage("showOldTestament") private var old = false
    @AppStorage("showNewTestament") private var new = false

    private enum Item: Hashable { case area(Area), book(Int) }

    var body: some View {
        List(selection: Binding(get: { selection }, set: { open($0) })) {
            rows(Area.reading)
            Section("Study") { rows(Area.study) }
            Section("Explore") { rows(Area.explore) }
            Section("My Bible") { rows(Area.mine) }
            books("Old Testament", 0, $old)
            books("New Testament", 1, $new)
        }
        .listStyle(.sidebar)
    }

    private var selection: Item? {
        // The open book, when the list of books shows it.
        if window.route.area == .bible, window.chapter.book < 40 ? old : new { return .book(window.chapter.book) }
        return .area(window.route.area)
    }

    private func open(_ item: Item?) {
        switch item {
        case .area(let a): window.open(a)
        case .book(let b): if b != window.chapter.book || window.route.area != .bible { window.read(ChapterRef(b, 1)) }
        case nil: break
        }
    }

    private func rows(_ areas: [Area]) -> some View {
        ForEach(areas) { Label($0.title, systemImage: $0.symbol).tag(Item.area($0)) }
    }

    private func books(_ title: String, _ testament: Int, _ open: Binding<Bool>) -> some View {
        Section(title, isExpanded: open) {
            ForEach(app.bible.books.filter { $0.testament == testament }) { Text($0.name).tag(Item.book($0.id)) }
        }
    }
}
