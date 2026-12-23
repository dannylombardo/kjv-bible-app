import KJVCore
import SwiftUI

/// The panel beside the page: everything about the verse or word that is selected.
struct VerseInspector: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window

    var body: some View {
        @Bindable var window = window
        VStack(spacing: 0) {
            Picker("Show", selection: $window.tab) {
                ForEach(InspectorTab.allCases) { Image(systemName: $0.symbol).help($0.title).accessibilityLabel($0.title).tag($0) }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .padding(10)
            Divider()
            if let verse = window.selection.first {
                ScrollView {
                    VStack(alignment: .leading, spacing: 20) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(window.tab.title).font(.caption).foregroundStyle(.secondary)
                            Text(app.bible.label(window.selection)).font(.title2.weight(.semibold))
                        }
                        switch window.tab {
                        case .study: StudyPane(verse: verse, verses: window.selection)
                        case .original: OriginalPane(verse: verse)
                        case .references: ReferencesPane(verse: verse)
                        case .versions: VersionsPane(verse: verse)
                        case .notes: NotesPane(verses: window.selection)
                        }
                    }
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .id(window.tab)
            } else if window.tab == .notes {
                ChapterNotes()
            } else {
                ContentUnavailableView("No Verse Selected", systemImage: "hand.point.up.left",
                                       description: Text("Click a verse, or any word in it, to study it here."))
                    .frame(maxHeight: .infinity)
            }
        }
    }
}

// MARK: - Study

private struct StudyPane: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.undoManager) private var undo
    let verse: Int
    let verses: [Int]

    var body: some View {
        HStack(spacing: 8) {
            ForEach(Highlight.names.indices, id: \.self) { i in
                let on = verses.allSatisfy { app.highlightColors[$0] == i }
                Button { app.highlight(verses, on ? nil : i, undo: undo) } label: {
                    Circle().fill(Color(nsColor: Highlight.solid(i))).frame(width: 22, height: 22)
                        .overlay { if on { Image(systemName: "checkmark").font(.system(size: 10, weight: .bold)).foregroundStyle(.black) } }
                        .overlay(Circle().strokeBorder(.black.opacity(0.12)))
                }
                .buttonStyle(.plain)
                .help(on ? "Remove Highlight" : "Highlight \(Highlight.names[i])")
                .accessibilityLabel("Highlight \(Highlight.names[i])")
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        if let strong = window.strong, let entry = app.bible.lexicon(strong) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .firstTextBaseline) {
                    Text(entry.lemma).font(.system(size: 28, design: .serif))
                    Spacer()
                    Text(strongLabel(strong)).foregroundStyle(.secondary).textSelection(.enabled)
                }
                Text("\(entry.translit)  ·  \(entry.gloss)").foregroundStyle(.secondary)
                Text(styled(entry.definition)).textSelection(.enabled).lineLimit(12)
                let renderings = app.bible.renderings(strong)
                if !renderings.isEmpty {
                    Text("In the KJV: " + renderings.prefix(8).map { "\($0.english) (\($0.count))" }.joined(separator: ", "))
                        .font(.callout).foregroundStyle(.secondary)
                }
                Button("Every Use in the Bible") { window.go(.strongs(Bible.baseStrong(strong))) }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 10))
        } else {
            Text("Click a word on the page to see the Hebrew or Greek behind it.").font(.callout).foregroundStyle(.secondary)
        }
        let events = app.bible.events(in: verse)
        if !events.isEmpty {
            Block("When") {
                ForEach(events) { e in
                    LinkRow(e.title, detail: e.span, symbol: Area.timeline.symbol) { window.go(.timeline(e.id)) }
                }
            }
        }
        let places = app.bible.places(in: verse)
        if !places.isEmpty {
            Block("Where") {
                ForEach(places) { p in
                    LinkRow(p.name, detail: p.region, symbol: "mappin.and.ellipse") { window.go(.atlas(passage: verse, place: p.id)) }
                }
            }
        }
        let refs = app.bible.crossRefs(verse, limit: 4)
        if !refs.isEmpty {
            Block("See Also") {
                ForEach(refs) { CrossRefRow(ref: $0, lines: 2) }
                Button("All Cross References") { window.tab = .references }.buttonStyle(.reference)
            }
        }
        Button { window.go(.ask(verse: verse)) } label: { Label("Ask About This Verse", systemImage: "sparkles") }
    }
}

struct LinkRow: View {
    let title: String
    let detail: String
    let symbol: String
    let action: () -> Void

    init(_ title: String, detail: String, symbol: String, action: @escaping () -> Void) {
        self.title = title; self.detail = detail; self.symbol = symbol; self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Image(systemName: symbol).foregroundStyle(.tint).frame(width: 18)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title)
                    if !detail.isEmpty { Text(detail).font(.callout).foregroundStyle(.secondary) }
                }
                Spacer(minLength: 0)
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Hebrew and Greek

private struct OriginalPane: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let verse: Int

    var body: some View {
        let hebrew = bookOf(verse) < 40
        let words = app.bible.words(verse)
        if words.isEmpty {
            Text("No original text for this verse.").foregroundStyle(.secondary)
        }
        Flow(spacing: 8) {
            ForEach(words) { w in
                let on = window.strong != nil && Bible.baseStrong(window.strong!) == Bible.baseStrong(w.strong)
                Button { window.strong = w.strong } label: {
                    VStack(spacing: 3) {
                        Text(w.original).font(.system(size: app.style.originalSize, design: .serif))
                        if app.style.pronunciation { Text(w.translit).font(.caption).italic().foregroundStyle(.secondary) }
                        Text(w.gloss).font(.callout).multilineTextAlignment(.center)
                    }
                    .environment(\.layoutDirection, .leftToRight)
                    .padding(.horizontal, 8).padding(.vertical, 6)
                    .background(on ? AnyShapeStyle(.tint.opacity(0.18)) : AnyShapeStyle(.quaternary.opacity(0.45)), in: .rect(cornerRadius: 8))
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("\(w.translit), \(w.gloss)")
            }
        }
        .environment(\.layoutDirection, hebrew ? .rightToLeft : .leftToRight)
        .frame(maxWidth: .infinity, alignment: hebrew ? .trailing : .leading)
        if let strong = window.strong, let word = words.first(where: { Bible.baseStrong($0.strong) == Bible.baseStrong(strong) }) {
            Divider()
            WordDetail(word: word)
        } else if !words.isEmpty {
            Text("Click a word for its meaning and grammar.").font(.callout).foregroundStyle(.secondary)
        }
    }
}

private struct WordDetail: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let word: Word

    var body: some View {
        let grammar = Morph.describe(word.morph)
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(word.original).font(.system(size: 26, design: .serif))
                Text(word.translit).italic().foregroundStyle(.secondary)
                Spacer()
                Text(strongLabel(word.strong)).foregroundStyle(.secondary)
            }
            Text(word.gloss).font(.headline)
            if !grammar.isEmpty { Text(grammar).font(.callout).foregroundStyle(.secondary) }
            if let e = app.bible.lexicon(word.strong) { Text(styled(e.definition)).textSelection(.enabled) }
            Button("Every Use in the Bible") { window.go(.strongs(Bible.baseStrong(word.strong))) }
        }
    }
}

// MARK: - Cross references

private struct ReferencesPane: View {
    @Environment(AppModel.self) private var app
    let verse: Int

    var body: some View {
        let refs = app.bible.crossRefs(verse)
        if refs.isEmpty { Text("No cross references for this verse.").foregroundStyle(.secondary) }
        LazyVStack(alignment: .leading, spacing: 12) {
            ForEach(refs) { CrossRefRow(ref: $0) }
        }
    }
}

struct CrossRefRow: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.openWindow) private var openWindow
    let ref: CrossRef
    var lines: Int?

    var body: some View {
        Button { window.read(ref.start) } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(app.bible.label(from: ref.start, to: ref.end)).font(.subheadline.weight(.semibold)).foregroundStyle(.tint)
                Text(ref.text).font(.system(size: 13, design: .serif)).lineLimit(lines).multilineTextAlignment(.leading)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button("Open in New Window") { openWindow(value: Route.read(ref.start)) }
            Button("Copy") { app.copyVerses(app.bible.verses(from: ref.start, to: ref.end).map(\.id)) }
        }
    }
}

// MARK: - Other versions

private struct VersionsPane: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let verse: Int

    var body: some View {
        let kjv = app.bible.verse(verse)?.text ?? ""
        VersionText(name: "King James Version", text: Text(kjv))
        ForEach(app.bible.versions) { v in
            if let alt = app.bible.compare(v.id, [verse])[verse] {
                VersionText(name: v.name, text: Text(alt.missing ? AttributedString("This verse is left out.") : AttributedString(alt.text)), dropped: alt.dropped)
                    .foregroundStyle(alt.missing ? AnyShapeStyle(.red) : AnyShapeStyle(.primary))
            }
        }
        if let note = Defense.topics.flatMap(\.passages).first(where: { verse >= $0.id && verse <= max($0.id, $0.end) }) {
            Block(note.title) { Text(note.note) }
        }
        Button("Compare the Whole Chapter") { window.go(.compare(chapterRef(verse))) }
    }
}

private struct VersionText: View {
    let name: String
    let text: Text
    var dropped: [String] = []

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(name).font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
            text.font(.system(size: 14, design: .serif)).lineSpacing(2).textSelection(.enabled)
            if !dropped.isEmpty { Text("Leaves out: \(dropped.joined(separator: ", "))").font(.callout).foregroundStyle(.red) }
        }
    }
}

// MARK: - Notes on the verse

private struct NotesPane: View {
    @Environment(AppModel.self) private var app
    @Environment(\.undoManager) private var undo
    let verses: [Int]

    var body: some View {
        let notes = app.notes.filter { n in verses.contains(where: n.covers) }
        ForEach(notes) { note in
            VStack(alignment: .leading, spacing: 6) {
                NoteFields(id: note.id)
                    .frame(minHeight: 130)
                HStack {
                    Text(app.bible.label(from: note.verse, to: note.verseEnd)).font(.caption).foregroundStyle(.secondary)
                    Spacer()
                    Button { app.deleteNote(note.id, undo: undo) } label: { Image(systemName: "trash") }
                        .buttonStyle(.borderless).accessibilityLabel("Delete note")
                }
            }
            .padding(12)
            .background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 10))
        }
        Button { _ = app.newNote(on: verses) } label: { Label("New Note", systemImage: "square.and.pencil") }
    }
}

/// Every note in the chapter, when no verse is selected.
private struct ChapterNotes: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window

    var body: some View {
        let notes = app.notes.filter { !$0.isGeneral && chapterRef($0.verse) == window.chapter }.sorted { $0.verse < $1.verse }
        if notes.isEmpty {
            ContentUnavailableView("No Notes in \(app.bible.label(window.chapter))", systemImage: "note.text",
                                   description: Text("Select a verse to write a note on it."))
        } else {
            List(notes) { n in
                LinkRow(n.title.isEmpty ? String(n.body.prefix(60)) : n.title, detail: app.bible.label(from: n.verse, to: n.verseEnd), symbol: "note.text") {
                    window.selection = [n.verse]
                }
            }
        }
    }
}

/// A note's title and words, saved as they are typed.
struct NoteFields: View {
    @Environment(AppModel.self) private var app
    let id: Int
    @State private var title = ""
    @State private var text = ""
    @FocusState private var typing: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            TextField("Title", text: $title).textFieldStyle(.plain).font(.title3.weight(.semibold))
            TextEditor(text: $text)
                .font(.system(size: 14))
                .lineSpacing(3)
                .scrollContentBackground(.hidden)
                .padding(.leading, -5)
                .focused($typing)
                .overlay(alignment: .topLeading) {
                    if text.isEmpty { Text("Write here").foregroundStyle(.tertiary).allowsHitTesting(false) }
                }
        }
        .onAppear(perform: load)
        .onChange(of: id) { load() }
        .onChange(of: title) { save() }
        .onChange(of: text) { save() }
    }

    private func load() {
        guard let n = app.note(id) else { return }
        title = n.title
        text = n.body
        if n.isEmpty { typing = true }
    }

    private func save() {
        guard var n = app.note(id) else { return }
        n.title = title
        n.body = text
        app.save(n)
    }
}
