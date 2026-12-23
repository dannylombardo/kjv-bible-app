import KJVCore
import SwiftUI

// MARK: - Bookmarks and highlights

struct BookmarksView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.undoManager) private var undo

    var body: some View {
        if app.bookmarks.isEmpty {
            ContentUnavailableView("No Bookmarks", systemImage: "bookmark", description: Text("Select a verse and press Command-D to bookmark it."))
        } else {
            VerseList(app.bible.versesInOrder(app.bookmarks.map(\.verse)).map { Hit(verse: $0, words: []) }) { app.setBookmarks($0, on: false, undo: undo) }
        }
    }
}

struct HighlightsView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.undoManager) private var undo
    @State private var color: Int?

    var body: some View {
        if app.highlights.isEmpty {
            ContentUnavailableView("No Highlights", systemImage: "highlighter", description: Text("Select a verse, then choose a color in the Verse menu or the panel beside the page."))
        } else {
            let shown = app.highlights.filter { color == nil || $0.color == color }
            VStack(spacing: 0) {
                HStack {
                    Text(shown.count == 1 ? "1 verse" : "\(shown.count) verses").foregroundStyle(.secondary)
                    Spacer()
                    Picker("Color", selection: $color) {
                        Text("All Colors").tag(Int?.none)
                        ForEach(Highlight.names.indices, id: \.self) { Text(Highlight.names[$0]).tag(Int?.some($0)) }
                    }
                    .fixedSize()
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
                Divider()
                VerseList(app.bible.versesInOrder(shown.map(\.verse)).map { Hit(verse: $0, words: []) }) { app.highlight($0, nil, undo: undo) }
            }
        }
    }
}

// MARK: - Notes

struct NotesView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.undoManager) private var undo
    let note: Int?
    @State private var filter = ""

    var body: some View {
        let q = filter.trimmed
        let notes = app.notes.filter { q.isEmpty || $0.title.localizedCaseInsensitiveContains(q) || $0.body.localizedCaseInsensitiveContains(q) }
        ListAndDetail(width: 260) {
            VStack(spacing: 0) {
                FilterField(prompt: "Find in notes", text: $filter)
                List(notes, selection: Binding(get: { note }, set: { id in
                    app.removeEmptyNotes(except: id)
                    window.show(.notes(id))
                })) { n in
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title(n)).fontWeight(.medium).lineLimit(1)
                        HStack {
                            if !n.isGeneral { Text(app.bible.label(from: n.verse, to: n.verseEnd)).foregroundStyle(.tint) }
                            Text(n.updated, format: .dateTime.month().day().year())
                        }
                        .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                    .padding(.vertical, 3)
                    .contextMenu { Button("Delete Note", role: .destructive) { delete(n.id) } }
                }
                .onDeleteCommand { if let note { delete(note) } }
            }
        } detail: {
            if let n = app.note(note) {
                VStack(alignment: .leading, spacing: 12) {
                    if !n.isGeneral, let v = app.bible.versesInOrder([n.verse]).first {
                        Button { window.read(n.verse) } label: {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(app.bible.label(from: n.verse, to: n.verseEnd)).font(.subheadline.weight(.semibold)).foregroundStyle(.tint)
                                Text(v.text).font(.system(size: 14, design: .serif)).lineLimit(3).multilineTextAlignment(.leading)
                            }
                            .padding(12)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(.quaternary.opacity(0.5), in: .rect(cornerRadius: 8))
                        }
                        .buttonStyle(.plain)
                    }
                    NoteFields(id: n.id)
                }
                .padding(24)
                .frame(maxWidth: 760)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(nsColor: .textBackgroundColor))
            } else {
                ContentUnavailableView {
                    Label(app.notes.isEmpty ? "No Notes" : "No Note Selected", systemImage: "note.text")
                } description: {
                    Text("Write a general note here, or select a verse and choose Add Note.")
                } actions: {
                    Button("New Note") { add() }
                }
            }
        }
        .toolbar { ToolbarItem { Button(action: add) { Label("New Note", systemImage: "square.and.pencil") }.help("New Note") } }
        .onDisappear { app.removeEmptyNotes() }
    }

    private func title(_ n: Note) -> String {
        let t = n.title.trimmed, b = n.body.trimmed
        return !t.isEmpty ? t : !b.isEmpty ? String(b.prefix(80)) : "New Note"
    }

    private func add() { window.show(.notes(app.newNote().id)) }

    private func delete(_ id: Int) {
        app.deleteNote(id, undo: undo)
        if id == note { window.show(.notes(nil)) }
    }
}

// MARK: - Reading plans

struct PlansView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    let plan: Int?
    @State private var making = false

    var body: some View {
        ListAndDetail(width: 250) {
            List(selection: Binding(get: { plan }, set: { window.show(.plans($0)) })) {
                if !app.plans.isEmpty {
                    Section("My Plans") {
                        ForEach(app.plans) { p in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(p.name)
                                ProgressView(value: p.progress)
                                Text(p.status()).font(.caption).foregroundStyle(p.behind() > 0 && !p.finished ? AnyShapeStyle(.orange) : AnyShapeStyle(.secondary))
                            }
                            .padding(.vertical, 3)
                            .tag(p.id)
                        }
                    }
                }
            }
        } detail: {
            if let p = app.plan(plan) {
                PlanDetail(plan: p).id(p.id)
            } else {
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        Text("Start a Reading Plan").font(.title.weight(.semibold))
                        ForEach(PlanTemplate.allCases) { t in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(t.title).font(.headline)
                                    Text(t.about).foregroundStyle(.secondary)
                                }
                                Spacer()
                                Button("Start") { window.show(.plans(app.startPlan(t).id)) }
                            }
                            Divider()
                        }
                        Button("Make Your Own…") { making = true }
                    }
                    .padding(26)
                    .frame(maxWidth: 640)
                    .frame(maxWidth: .infinity)
                }
            }
        }
        .toolbar {
            ToolbarItem {
                Menu {
                    ForEach(PlanTemplate.allCases) { t in Button(t.title) { window.show(.plans(app.startPlan(t).id)) } }
                    Divider()
                    Button("Make Your Own…") { making = true }
                } label: { Label("New Plan", systemImage: "plus") }
            }
        }
        .sheet(isPresented: $making) { PlanMaker { window.show(.plans($0)) } }
    }
}

private struct PlanDetail: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window
    @Environment(\.undoManager) private var undo
    let plan: ReadingPlan

    var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 5) {
                    Text(plan.name).font(.title.weight(.semibold))
                    if !plan.about.isEmpty { Text(plan.about).foregroundStyle(.secondary) }
                    Text("\(plan.doneCount) of \(plan.total) days  ·  \(plan.status())").foregroundStyle(.secondary)
                    ProgressView(value: plan.progress).frame(maxWidth: 360)
                }
                Spacer()
                if plan.behind() > 0 && !plan.finished {
                    Button("Catch Up") { app.catchUp(plan.id) }.help("Move the schedule so that your next reading is today's")
                }
                Button(role: .destructive) {
                    app.deletePlan(plan.id, undo: undo)
                    window.show(.plans(nil))
                } label: { Label("Delete Plan", systemImage: "trash").labelStyle(.iconOnly) }
                    .help("Delete Plan")
            }
            .padding(20)
            Divider()
            ScrollViewReader { proxy in
                List(plan.days.indices, id: \.self) { day in
                    let today = day == plan.scheduledDay()
                    HStack(spacing: 14) {
                        Toggle("", isOn: Binding(get: { plan.done.contains(day) }, set: { app.setDay(day, of: plan.id, done: $0) }))
                            .labelsHidden().accessibilityLabel("Day \(day + 1) read")
                        VStack(alignment: .leading) {
                            Text("Day \(day + 1)").fontWeight(today ? .semibold : .regular)
                            Text(today ? "Today" : date(epochDay: plan.start + day).formatted(.dateTime.weekday().month().day())).font(.caption)
                                .foregroundStyle(today ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
                        }
                        .frame(width: 110, alignment: .leading)
                        Flow { ForEach(plan.days[day], id: \.self) { c in Button(app.bible.label(c)) { window.read(c) }.controlSize(.small) } }
                    }
                    .padding(.vertical, 4)
                }
                .onAppear { proxy.scrollTo(min(plan.nextDay, plan.total - 1), anchor: .center) }
            }
        }
    }
}

private struct PlanMaker: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    let onDone: (Int) -> Void
    @State private var name = "My Plan"
    @State private var first = 40
    @State private var last = 66
    @State private var byDays = true
    @State private var days = 90
    @State private var perDay = 3
    @State private var start = Date()

    private var plan: [[ChapterRef]] {
        let chapters = app.bible.chapters.filter { $0.book >= first && $0.book <= last }
        if !byDays { return PlanBuilder.chunks(chapters, perDay: perDay) }
        let sizes = app.bible.chapterSizes()
        return PlanBuilder.spread(chapters, size: { sizes[$0] ?? 25 }, days: days)
    }

    var body: some View {
        let plan = plan
        VStack(spacing: 0) {
            Form {
                TextField("Name", text: $name)
                Picker("From", selection: $first) { ForEach(app.bible.books) { Text($0.name).tag($0.id) } }
                Picker("Through", selection: $last) { ForEach(app.bible.books.filter { $0.id >= first }) { Text($0.name).tag($0.id) } }
                Picker("Pace", selection: $byDays) {
                    Text("Finish in a number of days").tag(true)
                    Text("Read a number of chapters each day").tag(false)
                }
                if byDays {
                    TextField("Days", value: $days, format: .number)
                } else {
                    Stepper("Chapters a day: \(perDay)", value: $perDay, in: 1...50)
                }
                DatePicker("Start", selection: $start, displayedComponents: .date)
                LabeledContent("Length", value: plan.count == 1 ? "1 day" : "\(plan.count) days")
                LabeledContent("First day", value: plan.first.map { app.bible.label($0) } ?? "")
            }
            .formStyle(.grouped)
            HStack {
                Spacer()
                Button("Cancel", role: .cancel) { dismiss() }.keyboardShortcut(.cancelAction)
                Button("Start Plan") {
                    let books = first == last ? app.bible.books[first - 1].name : "\(app.bible.books[first - 1].name) to \(app.bible.books[last - 1].name)"
                    let made = app.addPlan(name: name.trimmed.isEmpty ? books : name.trimmed, about: books, start: epochDay(start), days: plan)
                    dismiss()
                    onDone(made.id)
                }
                .keyboardShortcut(.defaultAction)
                .disabled(plan.isEmpty)
            }
            .padding(16)
        }
        .frame(width: 460, height: 460)
        .onChange(of: first) { last = max(last, first) }
        .onChange(of: days) { days = min(max(days, 1), 1189) }
    }
}

// MARK: - Today

struct TodayView: View {
    @Environment(AppModel.self) private var app
    @Environment(WindowModel.self) private var window

    var body: some View {
        let plans = app.plans.filter { !$0.finished }
        ScrollView {
            VStack(alignment: .leading, spacing: 30) {
                if let v = app.bible.verseOfTheDay() {
                    VStack(alignment: .leading, spacing: 14) {
                        Text(Date(), format: .dateTime.weekday(.wide).month(.wide).day()).foregroundStyle(.secondary)
                        Text(v.text).font(.system(size: 28, design: .serif)).lineSpacing(6).textSelection(.enabled)
                        HStack(spacing: 14) {
                            Button(app.bible.label(v.id)) { window.read(v.id) }.controlSize(.large).buttonStyle(.borderedProminent)
                            ShareLink(item: app.bible.quotation([v.id])).controlSize(.large)
                        }
                    }
                }
                Divider()
                Block("Continue Reading") {
                    Button { window.read(app.lastRead) } label: { Label(app.bible.label(app.lastRead), systemImage: "book") }.controlSize(.large)
                }
                Block("Today's Reading") {
                    if plans.isEmpty {
                        Text("Follow a plan to read through the Bible, one day at a time.").foregroundStyle(.secondary)
                        Button("Choose a Plan") { window.go(.plans(nil)) }
                    }
                    ForEach(plans) { p in
                        HStack(spacing: 12) {
                            let next = p.nextDay
                            Toggle("", isOn: Binding(get: { false }, set: { _ in app.setDay(next, of: p.id, done: true) })).labelsHidden()
                                .accessibilityLabel("Mark day \(next + 1) as read").help("Mark as read")
                            VStack(alignment: .leading, spacing: 2) {
                                Text(app.bible.label(p.days[next])).font(.headline)
                                Button("\(p.name), day \(next + 1)  ·  \(p.status())") { window.go(.plans(p.id)) }.buttonStyle(.plain).foregroundStyle(.secondary)
                            }
                            Spacer()
                            if let first = p.days[next].first { Button("Read") { window.read(first) } }
                        }
                    }
                }
                let recent = app.notes.filter { !$0.isEmpty }.prefix(3)
                if !recent.isEmpty {
                    Block("Recent Notes") {
                        ForEach(recent) { n in
                            LinkRow(n.title.trimmed.isEmpty ? String(n.body.prefix(70)) : n.title,
                                    detail: n.isGeneral ? "" : app.bible.label(from: n.verse, to: n.verseEnd), symbol: "note.text") { window.go(.notes(n.id)) }
                        }
                    }
                }
            }
            .padding(40)
            .frame(maxWidth: 720, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
    }
}
