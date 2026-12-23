import KJVCore
import SwiftUI

// MARK: - Search

struct SearchView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let query: String
    @State private var testament: Int?

    var body: some View {
        let bible = app.bible, testament = testament
        if query.trimmed.isEmpty {
            ContentUnavailableView {
                Label("Search the Bible", systemImage: "magnifyingglass")
            } description: {
                Text("Type words, a phrase in quotes, a reference like John 3:16, or a Strong's number like G26.")
            } actions: {
                Button("Search") { window.searching = true }.keyboardShortcut(.defaultAction)
            }
        } else {
            Loaded([query, "\(testament ?? -1)"]) { bible.search(query, testament: testament).map { Hit(verse: $0, words: []) } } content: { hits in
                VStack(spacing: 0) {
                    HStack {
                        Text(hits.count >= 2000 ? "First 2,000 verses" : hits.count == 1 ? "1 verse" : "\(hits.count.formatted()) verses").foregroundStyle(.secondary)
                        Spacer()
                        Picker("Search in", selection: $testament) {
                            Text("Whole Bible").tag(Int?.none)
                            Text("Old Testament").tag(Int?.some(0))
                            Text("New Testament").tag(Int?.some(1))
                        }
                        .pickerStyle(.segmented).labelsHidden().fixedSize()
                    }
                    .padding(.horizontal, 16).padding(.vertical, 8)
                    Divider()
                    if hits.isEmpty { ContentUnavailableView.search(text: query) } else { VerseList(hits, query: query) }
                }
            }
        }
    }
}

// MARK: - Concordance

struct ConcordanceView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let word: String?
    @State private var filter = ""
    @State private var words: [VocabWord] = []

    var body: some View {
        let bible = app.bible
        ListAndDetail(width: 230) {
            VStack(spacing: 0) {
                FilterField(prompt: "Find a word", text: $filter)
                ScrollViewReader { proxy in
                    List(words, selection: Binding(get: { word }, set: { if let w = $0 { window.show(.concordance(w)) } })) { w in
                        HStack {
                            Text(w.word)
                            Spacer()
                            Text(w.count.formatted()).foregroundStyle(.secondary).monospacedDigit()
                        }
                    }
                    .onChange(of: words, initial: true) { if let word { proxy.scrollTo(word, anchor: .center) } }
                }
            }
            .task(id: filter) { words = bible.vocabulary(filter) }
        } detail: {
            if let word {
                Loaded(word) { (bible.concordance(word).map { Hit(verse: $0, words: [word]) }, bible.strongs(for: word)) } content: { hits, strongs in
                    VStack(alignment: .leading, spacing: 0) {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(alignment: .firstTextBaseline) {
                                Text(word).font(.system(size: 26, design: .serif))
                                Text(hits.count == 1 ? "1 verse" : "\(hits.count.formatted()) verses").foregroundStyle(.secondary)
                                Spacer()
                                if let head = bible.websterHeadword(word) { Button("Webster's 1828") { window.go(.dictionary(head)) } }
                            }
                            if !strongs.isEmpty {
                                Flow {
                                    ForEach(strongs.prefix(10), id: \.strong) { s in
                                        Button { window.go(.strongs(Bible.baseStrong(s.strong))) } label: {
                                            Text("\(strongLabel(s.strong)) \(bible.lexicon(s.strong)?.lemma ?? "")") + Text("  \(s.count)").foregroundStyle(.secondary)
                                        }
                                        .controlSize(.small)
                                    }
                                }
                            }
                        }
                        .padding(16)
                        Divider()
                        VerseList(hits)
                    }
                }
            } else {
                ContentUnavailableView("Concordance", systemImage: Area.concordance.symbol, description: Text("Choose a word to see every verse that has it."))
            }
        }
    }
}

// MARK: - Strong's

struct StrongsView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let strong: String?
    @State private var filter = ""
    @State private var entries: [LexEntry] = []

    var body: some View {
        let bible = app.bible
        ListAndDetail(width: 260) {
            VStack(spacing: 0) {
                FilterField(prompt: "English, Hebrew, Greek or number", text: $filter)
                if filter.trimmed.isEmpty {
                    Text("Try “love”, “shalom” or “G26”.").foregroundStyle(.secondary).padding()
                    Spacer()
                } else {
                    List(entries, selection: Binding(get: { strong }, set: { if let s = $0 { window.show(.strongs(s)) } })) { e in
                        HStack(alignment: .firstTextBaseline) {
                            VStack(alignment: .leading) {
                                Text(e.lemma).font(.system(size: 17, design: .serif))
                                Text(e.gloss).font(.callout).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer()
                            Text(strongLabel(e.strong)).font(.callout).foregroundStyle(.secondary)
                        }
                    }
                }
            }
            .task(id: filter) { entries = bible.searchLexicon(filter) }
        } detail: {
            if let strong, let entry = bible.lexicon(strong) {
                Loaded(strong) { (bible.renderings(strong), bible.strongHits(strong)) } content: { renderings, hits in
                    EntryDetail(entry: entry, renderings: renderings, hits: hits)
                }
                .id(strong)
            } else {
                ContentUnavailableView("Strong's Lexicon", systemImage: Area.strongs.symbol,
                                       description: Text("Look up a Hebrew or Greek word to see its meaning and every verse that uses it."))
            }
        }
    }
}

private struct EntryDetail: View {
    @Environment(\.openURL) private var openURL
    let entry: LexEntry
    let renderings: [Rendering]
    let hits: [Hit]
    @State private var english: String?

    var body: some View {
        VSplitView {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(alignment: .firstTextBaseline, spacing: 12) {
                        Text(entry.lemma).font(.system(size: 34, design: .serif))
                        Text(entry.translit).font(.title3).italic().foregroundStyle(.secondary)
                        Spacer()
                        Text(strongLabel(entry.strong)).font(.title3).foregroundStyle(.secondary)
                    }
                    Text(entry.gloss).font(.headline)
                    Text(styled(entry.definition)).textSelection(.enabled).lineSpacing(2)
                    if !renderings.isEmpty {
                        Text("How the KJV translates it").font(.headline).padding(.top, 4)
                        Flow {
                            ForEach(renderings.prefix(24)) { r in
                                Toggle(isOn: Binding(get: { english == r.english }, set: { english = $0 ? r.english : nil })) {
                                    Text(r.english) + Text("  \(r.count)").foregroundStyle(.secondary)
                                }
                                .toggleStyle(.button).controlSize(.small)
                                .help("Show only these verses")
                            }
                        }
                    }
                }
                .padding(18)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: 150, idealHeight: 280)
            let shown = english.map { e in hits.filter { $0.words.contains(e) } } ?? hits
            VStack(alignment: .leading, spacing: 0) {
                Text(shown.count == 1 ? "1 verse" : "\(shown.count.formatted()) verses").foregroundStyle(.secondary)
                    .padding(.horizontal, 18).padding(.vertical, 8)
                Divider()
                VerseList(shown)
            }
            .frame(minHeight: 160)
        }
    }
}

// MARK: - Webster's 1828

struct DictionaryView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let word: String?
    @State private var filter = ""
    @State private var found: [WebsterHit] = []

    var body: some View {
        let bible = app.bible
        ListAndDetail {
            VStack(spacing: 0) {
                FilterField(prompt: "Word, or words in a definition", text: $filter)
                ScrollViewReader { proxy in
                    List(found, selection: Binding(get: { word }, set: { if let w = $0 { window.show(.dictionary(w)) } })) { h in
                        VStack(alignment: .leading) {
                            Text(h.word.capitalizedFirst)
                            Text(h.snippet).font(.callout).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                    .onChange(of: found) { if let word { proxy.scrollTo(word, anchor: .center) } }
                }
            }
            .task(id: filter) {
                let q = filter.trimmed.isEmpty ? String((word ?? "a").prefix(3)) : filter
                // Let typing settle: searching definitions takes a moment.
                try? await Task.sleep(for: .milliseconds(filter.isEmpty ? 0 : 150))
                if Task.isCancelled { return }
                found = await Task.detached { bible.searchWebster(q) }.value
            }
        } detail: {
            let senses = word.map(bible.webster) ?? []
            if let word, let first = senses.first {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Text(word.capitalizedFirst).font(.system(size: 34, design: .serif))
                            Text(first.partOfSpeech).italic().foregroundStyle(.secondary)
                            Spacer()
                            if bible.vocabularyWord(word) != nil { Button("In the KJV") { window.go(.concordance(word)) } }
                        }
                        if !first.etymology.isEmpty { Text(first.etymology).font(.callout).foregroundStyle(.secondary) }
                        ForEach(Array(senses.enumerated()), id: \.offset) { i, s in
                            HStack(alignment: .firstTextBaseline, spacing: 10) {
                                Text("\(i + 1).").monospacedDigit().foregroundStyle(.secondary).frame(width: 26, alignment: .trailing)
                                Text(linkified(s.definition, bible)).font(.system(size: 15, design: .serif)).lineSpacing(3)
                            }
                        }
                    }
                    .textSelection(.enabled)
                    .padding(22)
                    .frame(maxWidth: 720, alignment: .leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            } else {
                ContentUnavailableView("Webster's 1828 Dictionary", systemImage: Area.dictionary.symbol,
                                       description: Text("Look up what English words meant close to the time of the KJV."))
            }
        }
    }
}

// MARK: - Comparing versions

struct CompareView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let chapter: ChapterRef
    @AppStorage("compareChangedOnly") private var changedOnly = false

    private struct Line: Identifiable {
        let verse: Verse
        let others: [AltVerse?]
        var id: Int { verse.id }
        var changed: Bool { others.contains { $0?.changed == true } }
    }

    var body: some View {
        let bible = app.bible
        Loaded(chapter) {
            let verses = bible.chapter(chapter)
            let others = bible.versions.map { bible.compare($0.id, verses.map(\.id)) }
            return verses.map { v in Line(verse: v, others: others.map { $0[v.id] }) }
        } content: { lines in
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 0, pinnedViews: .sectionHeaders) {
                        Section {
                            ForEach(changedOnly ? lines.filter(\.changed) : lines) { row($0) }
                        } header: {
                            HStack(alignment: .top, spacing: 20) {
                                Text("").frame(width: 28)
                                column("King James Version")
                                ForEach(bible.versions) { column($0.name).help($0.about) }
                            }
                            .font(.headline)
                            .padding(.horizontal, 20).padding(.vertical, 10)
                            .background(.bar)
                        }
                    }
                }
                .onAppear { if let v = window.selection.first, chapterRef(v) == chapter { proxy.scrollTo(v, anchor: .top) } }
            }
        }
        .toolbar {
            ToolbarItem {
                Toggle(isOn: $changedOnly) { Label("Changed Verses Only", systemImage: "line.3.horizontal.decrease.circle") }
                    .help("Show only verses where key words are left out")
            }
        }
    }

    private func column(_ s: String) -> some View { Text(s).frame(maxWidth: .infinity, alignment: .leading) }

    /// The KJV's words, with the key words other versions leave out marked.
    private func kjv(_ line: Line) -> AttributedString {
        let keys = Set(line.others.flatMap { $0?.dropped ?? [] })
        guard !keys.isEmpty else { return AttributedString(line.verse.text) }
        // Compare with the version that leaves out the most.
        let other = line.others.compactMap { $0 }.max { $0.dropped.count < $1.dropped.count }?.text ?? ""
        let ranges = differences(in: line.verse.text, from: other, onlyKeys: keys)
        return marked(line.verse.text, ranges) { $0.swiftUI.backgroundColor = Color.green.opacity(0.28) }
    }

    private func row(_ line: Line) -> some View {
        HStack(alignment: .top, spacing: 20) {
            Button("\(line.verse.verse)") { window.read(line.id) }
                .buttonStyle(.reference).monospacedDigit().frame(width: 28, alignment: .trailing)
            Text(kjv(line)).frame(maxWidth: .infinity, alignment: .leading)
            ForEach(Array(line.others.enumerated()), id: \.offset) { _, alt in other(alt) }
        }
        .font(.system(size: 14, design: .serif))
        .lineSpacing(3)
        .textSelection(.enabled)
        .padding(.horizontal, 20).padding(.vertical, 9)
        .background(Color.red.opacity(line.changed ? 0.05 : 0))
        .overlay(alignment: .bottom) { Divider().padding(.leading, 68) }
        .id(line.id)
    }

    private func other(_ alt: AltVerse?) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if let alt, !alt.missing {
                Text(alt.text)
                if !alt.dropped.isEmpty { Text("Leaves out: \(alt.dropped.joined(separator: ", "))").font(.callout).foregroundStyle(.red) }
            } else {
                Text("Verse left out").foregroundStyle(.red)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - Defending the KJV

struct DefenseView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    /// "", "history", "changes:<word>" or a topic's key.
    let page: String?
    let changes: String?

    private var current: String { changes.map { "changes:" + $0 } ?? page ?? "" }

    var body: some View {
        ListAndDetail(width: 240) {
            List(selection: Binding(get: { current }, set: { open($0) })) {
                Section {
                    Label("Why the KJV", systemImage: "shield").tag("")
                    Label("History", systemImage: "clock").tag("history")
                }
                Section("Changed Verses") {
                    ForEach(Defense.topics) { t in
                        VStack(alignment: .leading) {
                            Text(t.title)
                            Text(t.subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(2)
                        }
                        .tag(t.key)
                    }
                }
                Section("Every Change, by Word") {
                    let counts = app.bible.changeCounts(1)
                    // Two of these words are also names of topics above, and a list's rows need ids of their own.
                    ForEach(Defense.changeWords.map { (id: "changes:" + $0.key, key: $0.key, label: $0.label) }, id: \.id) { w in
                        Text(w.label).badge(counts[w.key] ?? 0).tag(w.id)
                    }
                }
            }
        } detail: {
            if let changes {
                ChangesView(word: changes).id(changes)
            } else if let topic = Defense.topics.first(where: { $0.key == page }) {
                TopicView(topic: topic).id(topic.key)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 18) {
                        if page == "history" { history } else { reasons }
                    }
                    .textSelection(.enabled)
                    .padding(26)
                    .frame(maxWidth: 740, alignment: .leading)
                    .frame(maxWidth: .infinity)
                }
                .id(page)
            }
        }
    }

    private func open(_ key: String?) {
        guard let key else { return }
        window.show(key.hasPrefix("changes:") ? .changes(String(key.dropFirst(8))) : .defense(key.isEmpty ? nil : key))
    }

    @ViewBuilder private var reasons: some View {
        Text("Defending the KJV").font(.largeTitle.weight(.semibold))
        Text(Defense.intro).lineSpacing(3)
        ForEach(Defense.arguments) { a in
            Block(a.title) {
                Text(linkified(a.text, app.bible)).lineSpacing(3)
                Flow { ForEach(a.refs, id: \.self) { r in Button(app.bible.label(r)) { window.read(r) }.controlSize(.small) } }
            }
        }
        Block("Two Greek texts") { Text(Defense.twoTexts).lineSpacing(3) }
    }

    @ViewBuilder private var history: some View {
        Text("History of the King James Bible").font(.largeTitle.weight(.semibold))
        ForEach(Defense.history) { h in
            HStack(alignment: .firstTextBaseline, spacing: 16) {
                Text(h.year).font(.headline).monospacedDigit().foregroundStyle(.tint).frame(width: 90, alignment: .trailing)
                VStack(alignment: .leading, spacing: 3) {
                    Text(h.title).font(.headline)
                    Text(h.text).lineSpacing(3)
                }
            }
        }
    }
}

private struct TopicView: View {
    @Environment(AppModel.self) private var app
    let topic: Defense.Topic

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 26) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(topic.title).font(.largeTitle.weight(.semibold))
                    Text(topic.intro).lineSpacing(3)
                }
                ForEach(topic.passages) { p in
                    VStack(alignment: .leading, spacing: 10) {
                        SideBySide(id: p.id, end: p.end)
                        Text(p.title).font(.headline)
                        Text(p.note).lineSpacing(3)
                    }
                }
            }
            .textSelection(.enabled)
            .padding(26)
            .frame(maxWidth: 860, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
    }
}

private struct ChangesView: View {
    @Environment(AppModel.self) private var app
    let word: String
    @State private var version = 1

    var body: some View {
        let ids = app.bible.changes(version, word: word)
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 22) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading) {
                        Text(word.isEmpty ? "Removed verses" : "“\(Defense.changeWords.first { $0.key == word }?.label ?? word)” left out").font(.largeTitle.weight(.semibold))
                        Text(ids.count == 1 ? "1 verse" : "\(ids.count) verses").foregroundStyle(.secondary)
                    }
                    Spacer()
                    Picker("Version", selection: $version) { ForEach(app.bible.versions) { Text($0.code).tag($0.id) } }
                        .pickerStyle(.segmented).fixedSize()
                }
                ForEach(ids, id: \.self) { SideBySide(id: $0, only: version, keys: word.isEmpty ? nil : [word]) }
            }
            .textSelection(.enabled)
            .padding(26)
            .frame(maxWidth: 860, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
    }
}

/// The KJV beside the other versions, with what they leave out marked.
private struct SideBySide: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let id: Int
    var end = 0
    var only: Int?
    var keys: Set<String>?

    var body: some View {
        let versions = app.bible.versions.filter { only == nil || $0.id == only }
        let ids = end > id ? app.bible.verses(from: id, to: end).map(\.id) : [id]
        let kjv = app.bible.verses(ids).map(\.text).joined(separator: " ")
        let alts = versions.map { v in app.bible.compare(v.id, ids) }
        let first = ids.compactMap { alts.first?[$0] }
        let dropped = keys ?? Set(first.flatMap(\.dropped))
        VStack(alignment: .leading, spacing: 8) {
            Button(app.bible.label(from: id, to: end)) { window.read(id) }.buttonStyle(.reference).font(.headline)
            HStack(alignment: .top, spacing: 12) {
                card("KJV", Text(marked(kjv, dropped.isEmpty ? [] : differences(in: kjv, from: first.map(\.text).joined(separator: " "), onlyKeys: dropped)) {
                    $0.swiftUI.backgroundColor = Color.green.opacity(0.3)
                }), .green)
                ForEach(Array(versions.enumerated()), id: \.offset) { i, v in
                    let texts = ids.compactMap { alts[i][$0] }
                    let gone = texts.allSatisfy(\.missing)
                    card(v.code, gone ? Text("Left out").foregroundStyle(.red) : Text(texts.map(\.text).joined(separator: " ")), gone ? .red : .secondary)
                }
            }
        }
    }

    private func card(_ name: String, _ text: Text, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(name).font(.caption.weight(.bold)).foregroundStyle(color)
            text.font(.system(size: 14, design: .serif)).lineSpacing(3)
        }
        .padding(12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(.quaternary.opacity(0.45), in: .rect(cornerRadius: 8))
    }
}
