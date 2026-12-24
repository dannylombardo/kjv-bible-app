import KJVCore
import SwiftUI

/// The Bible page in the middle of the window.
struct ReaderView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.undoManager) private var undo

    var body: some View {
        let narrator = app.narrator
        let c = window.chapter
        VStack(spacing: 0) {
            PageView(app: app, window: window, undo: undo, chapter: c, style: app.style,
                     highlights: app.highlightColors, bookmarks: app.bookmarkedVerses, notes: app.notes,
                     selection: window.selection, strong: window.strong, scrollRequest: window.scrollRequest,
                     reading: narrator.chapter == c && narrator.verse > 0 ? verseID(c.book, c.chapter, narrator.verse) : nil)
                .background(Color(nsColor: app.style.pageColor))
                .ignoresSafeArea(edges: .bottom)
            if narrator.state != .off {
                Divider()
                ListenBar()
            }
        }
        .onChange(of: narrator.chapter) { before, now in
            // The page turns with the reading.
            if let before, let now, before == window.chapter { window.show(.read(verseID(now.book, now.chapter, 0))) }
        }
    }
}

private struct PageView: NSViewRepresentable {
    let app: AppModel
    let window: WindowModel
    let undo: UndoManager?
    let chapter: ChapterRef
    let style: ReaderStyle
    let highlights: [Int: Int]
    let bookmarks: Set<Int>
    let notes: [Note]
    let selection: [Int]
    let strong: String?
    let scrollRequest: Int
    /// The verse being read aloud.
    let reading: Int?

    /// What the typeset text depends on.
    struct Setting: Equatable {
        let chapter: ChapterRef
        let style: ReaderStyle
        let marks: [Int]
    }

    final class Coordinator {
        var setting: Setting?
        var scrollRequest = -1
        var reading: Int?
    }

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeNSView(context: Context) -> NSScrollView {
        let (scroll, page) = ReaderPage.scrollable()
        window.page = page
        DispatchQueue.main.async { page.window?.makeFirstResponder(page) }
        return scroll
    }

    func updateNSView(_ scroll: NSScrollView, context: Context) {
        guard let page = scroll.documentView as? ReaderPage else { return }
        connect(page)
        let state = context.coordinator
        let setting = Setting(chapter: chapter, style: style, marks: marks)
        let old = state.setting
        page.columnWidth = style.textWidth
        if setting != old {
            scroll.backgroundColor = style.pageColor
            page.show(ChapterText.build(app, chapter, style: style), accent: style.accentColor)
            state.setting = setting
        }
        page.mark(highlights: highlights, selected: selection, strong: strong, reading: reading)
        if state.reading != reading {
            if let reading { page.follow(reading, after: state.reading) }
            state.reading = reading
        }
        if state.scrollRequest != scrollRequest {
            state.scrollRequest = scrollRequest
            let same = old?.chapter == chapter
            let verse = selection.first
            // The view has no size until the window has laid it out.
            if scroll.contentSize.height < 1 {
                DispatchQueue.main.async { page.scroll(toVerse: verse, animated: false) }
            } else {
                page.scroll(toVerse: verse, animated: same)
            }
        }
    }

    private var marks: [Int] {
        let c = verseID(chapter.book, chapter.chapter, 0)
        let mine = notes.filter { chapterRef($0.verse) == chapter }.flatMap { [$0.id, $0.verse, $0.verseEnd] }
        return bookmarks.filter { $0 > c && $0 < c + 1000 }.sorted() + [0] + mine
    }

    private func connect(_ page: ReaderPage) {
        window.page = page
        let window = window, app = app, undo = undo
        page.onVerse = { id, strong, add in
            if add {
                window.selection = window.selection.contains(id) ? window.selection.filter { $0 != id } : (window.selection + [id]).sorted()
                window.strong = nil
            } else {
                window.selection = [id]
                window.strong = strong
                if strong != nil && window.tab != .original { window.tab = .study }
            }
        }
        page.onVerses = { window.selection = $0; window.strong = nil }
        page.onTurn = { window.turnPage($0) }
        page.onCopyVerses = { app.copyVerses(window.selection) }
        page.onLink = { url in
            guard let route = Route(url: url, bible: app.bible) else { return }
            if case .notes(let id?) = route, let note = app.note(id) {
                window.selection = [note.verse]
                window.inspect(.notes)
            } else {
                window.go(route)
            }
        }
        page.onMenu = { verse, word, strong in
            if !window.selection.contains(verse) { window.selection = [verse]; window.strong = strong }
            return verseMenu(app, window, undo, window.selection, word: word, strong: strong)
        }
    }
}

/// The menu for right-clicking verses on the page.
@MainActor
private func verseMenu(_ app: AppModel, _ window: WindowModel, _ undo: UndoManager?, _ ids: [Int], word: String?, strong: String?) -> NSMenu {
    let menu = NSMenu()
    let label = app.bible.label(ids)
    menu.addItem(ActionItem("Copy \(label)", symbol: "doc.on.doc") { app.copyVerses(ids) })
    let marked = ids.allSatisfy(app.bookmarkedVerses.contains)
    menu.addItem(ActionItem(marked ? "Remove Bookmark" : "Bookmark", symbol: marked ? "bookmark.slash" : "bookmark") { app.toggleBookmarks(ids, undo: undo) })
    let highlight = NSMenuItem(title: "Highlight", action: nil, keyEquivalent: "")
    highlight.image = NSImage(systemSymbolName: "highlighter", accessibilityDescription: nil)
    let colors = NSMenu()
    for (i, name) in Highlight.names.enumerated() {
        let item = ActionItem(name) { app.highlight(ids, i, undo: undo) }
        item.image = NSImage(systemSymbolName: "circle.fill", accessibilityDescription: nil)?
            .withSymbolConfiguration(.init(paletteColors: [Highlight.solid(i)]))
        item.state = ids.allSatisfy { app.highlightColors[$0] == i } ? .on : .off
        colors.addItem(item)
    }
    if ids.contains(where: { app.highlightColors[$0] != nil }) {
        colors.addItem(.separator())
        colors.addItem(ActionItem("Remove Highlight") { app.highlight(ids, nil, undo: undo) })
    }
    highlight.submenu = colors
    menu.addItem(highlight)
    menu.addItem(ActionItem("Add Note", symbol: "square.and.pencil") { window.newNote(on: ids) })
    menu.addItem(ActionItem("Listen from Here", symbol: "headphones") { app.narrator.play(chapterRef(ids[0]), verse: verseOf(ids[0])) })
    menu.addItem(.separator())
    let first = ids[0]
    menu.addItem(ActionItem("Hebrew & Greek", symbol: InspectorTab.original.symbol) { window.inspect(.original) })
    menu.addItem(ActionItem("Cross References", symbol: InspectorTab.references.symbol) { window.inspect(.references) })
    menu.addItem(ActionItem("Compare Versions", symbol: InspectorTab.versions.symbol) { window.inspect(.versions) })
    if !app.bible.places(in: first).isEmpty {
        menu.addItem(ActionItem("Show Places on Map", symbol: "map") { window.go(.atlas(passage: first, place: nil)) })
    }
    menu.addItem(ActionItem("Ask About This Verse", symbol: "sparkles") { window.go(.ask(verse: first)) })
    if let word {
        menu.addItem(.separator())
        if let strong {
            menu.addItem(ActionItem("Look Up \(strongLabel(strong)) in Strong's") { window.go(.strongs(Bible.baseStrong(strong))) })
        }
        menu.addItem(ActionItem("Look Up “\(word)” in Webster's 1828") { window.go(.dictionary(app.bible.websterHeadword(word) ?? word.lowercased())) })
        menu.addItem(ActionItem("Find “\(word)” in the Concordance") { window.go(.concordance(word.lowercased())) })
    }
    return menu
}

// MARK: - Choosing a passage

/// Type a reference, or pick a book and chapter.
struct PassagePicker: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var book: Int?
    @FocusState private var typing: Bool

    private var matches: [Book] {
        let q = text.lowercased().filter { !$0.isWhitespace }
        let letters = q.first?.isNumber == true ? String(q.prefix(1)) + q.dropFirst().prefix { $0.isLetter } : String(q.prefix { $0.isLetter })
        if letters.isEmpty { return app.bible.books }
        return app.bible.books.filter { $0.name.lowercased().replacingOccurrences(of: " ", with: "").hasPrefix(letters) }
    }

    var body: some View {
        VStack(spacing: 0) {
            TextField("John 3:16", text: $text)
                .textFieldStyle(.roundedBorder)
                .controlSize(.large)
                .focused($typing)
                .onSubmit(open)
                .onChange(of: text) { if let only = matches.first, matches.count == 1 { book = only.id } }
                .padding(12)
            Divider()
            HStack(spacing: 0) {
                ScrollViewReader { proxy in
                    List(selection: $book) {
                        ForEach([0, 1], id: \.self) { t in
                            let books = matches.filter { $0.testament == t }
                            if !books.isEmpty {
                                Section(t == 0 ? "Old Testament" : "New Testament") {
                                    ForEach(books) { Text($0.name).tag($0.id) }
                                }
                            }
                        }
                    }
                    .onAppear {
                        book = window.chapter.book
                        proxy.scrollTo(window.chapter.book, anchor: .center)
                    }
                }
                .frame(width: 190)
                Divider()
                ScrollView {
                    if let b = book.flatMap(app.bible.book) {
                        LazyVGrid(columns: Array(repeating: GridItem(.fixed(40), spacing: 6), count: 6), spacing: 6) {
                            ForEach(1...b.chapters, id: \.self) { n in
                                let here = ChapterRef(b.id, n) == window.chapter
                                Button { go(verseID(b.id, n, 0)) } label: {
                                    Text("\(n)").monospacedDigit().frame(width: 40, height: 30)
                                        .background(here ? AnyShapeStyle(.tint) : AnyShapeStyle(.quaternary.opacity(0.6)), in: .rect(cornerRadius: 6))
                                        .foregroundStyle(here ? AnyShapeStyle(.white) : AnyShapeStyle(.primary))
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("\(b.name) \(n)")
                            }
                        }
                        .padding(14)
                    }
                }
                .frame(width: 302)
            }
        }
        .frame(height: 430)
        .onAppear { typing = true }
    }

    private func open() {
        if let id = app.bible.parseReference(text) ?? (matches.count == 1 ? verseID(matches[0].id, 1, 0) : nil) { go(id) } else { NSSound.beep() }
    }

    private func go(_ id: Int) {
        dismiss()
        window.read(id)
    }
}

// MARK: - Text style

/// The Aa button's popover. Settings has the rest.
struct StylePopover: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var app = app
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 0) {
                Button { resizeText(app, -1) } label: { Text("A").font(.system(size: 13)).frame(maxWidth: .infinity, minHeight: 26) }
                    .accessibilityLabel("Smaller text")
                Divider().frame(height: 20)
                Text("\(Int(app.style.fontSize))").monospacedDigit().foregroundStyle(.secondary).frame(width: 44)
                Divider().frame(height: 20)
                Button { resizeText(app, 1) } label: { Text("A").font(.system(size: 20)).frame(maxWidth: .infinity, minHeight: 26) }
                    .accessibilityLabel("Larger text")
            }
            .buttonStyle(.plain)
            .padding(4)
            .background(.quaternary.opacity(0.6), in: .rect(cornerRadius: 8))
            FontPicker(font: $app.style.font)
            PalettePicker(palette: $app.style.palette)
            Picker("Layout", selection: $app.style.layout) {
                Label("Verse by Verse", systemImage: "list.number").tag(ReaderStyle.Layout.verses)
                Label("Paragraphs", systemImage: "text.alignleft").tag(ReaderStyle.Layout.paragraphs)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            Grid(alignment: .leading, verticalSpacing: 6) {
                GridRow {
                    Text("Line spacing")
                    Slider(value: $app.style.lineHeight, in: 1.2...2.4)
                }
                GridRow {
                    Text("Column width")
                    Slider(value: $app.style.textWidth, in: 420...1100)
                }
            }
            VStack(alignment: .leading, spacing: 6) {
                Toggle("Words of Christ in red", isOn: $app.style.redLetters)
                Toggle("Strong's numbers", isOn: $app.style.strongs)
                Toggle("Verse numbers", isOn: $app.style.verseNumbers)
            }
            SettingsLink { Text("More Reading Settings…") }.buttonStyle(.reference)
        }
        .padding(16)
        .frame(width: 300)
    }
}

@MainActor func resizeText(_ app: AppModel, _ by: Double) {
    app.style.fontSize = min(max(app.style.fontSize + by, ReaderStyle.fontSizes.lowerBound), ReaderStyle.fontSizes.upperBound)
}

struct FontPicker: View {
    @Binding var font: String
    private static let installed = NSFontManager.shared.availableFontFamilies.filter { name in
        !name.hasPrefix(".") && !ReaderFont.bundled.contains { $0.family == name }
    }

    var body: some View {
        Picker("Font", selection: $font) {
            ForEach(ReaderFont.bundled) { Text($0.family).font(.custom($0.family, size: 13)).tag($0.family) }
            Section("Fonts on This Mac") {
                ForEach(Self.installed, id: \.self) { Text($0).tag($0) }
            }
        }
    }
}

struct PalettePicker: View {
    @Binding var palette: String
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 5), spacing: 8) {
            ForEach(Palette.all) { p in
                let dark = scheme == .dark
                let on = palette == p.key
                Button { palette = p.key } label: {
                    Text("Aa")
                        .font(.custom("Literata", size: 14))
                        .foregroundStyle(Color(nsColor: NSColor(rgb: dark ? p.accent.dark : p.accent.light)))
                        .frame(maxWidth: .infinity, minHeight: 34)
                        .background(Color(nsColor: NSColor(rgb: dark ? p.page.dark : p.page.light)), in: .rect(cornerRadius: 7))
                        .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(on ? AnyShapeStyle(.tint) : AnyShapeStyle(.separator), lineWidth: on ? 2.5 : 1))
                }
                .buttonStyle(.plain)
                .help(p.name)
                .accessibilityLabel(p.name)
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
    }
}
