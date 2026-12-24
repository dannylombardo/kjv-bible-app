import AppKit
import KJVCore
import Observation
import SwiftUI

/// Everything the windows share: the Bible, the reader's own data and the reading style.
@MainActor @Observable
final class AppModel {
    static let shared = AppModel()

    let bible: Bible
    private(set) var bookmarks: [Mark] = []
    private(set) var highlights: [Mark] = []
    private(set) var notes: [Note] = []
    private(set) var plans: [ReadingPlan] = []
    /// Verse id -> highlight color, for drawing pages.
    private(set) var highlightColors: [Int: Int] = [:]
    private(set) var bookmarkedVerses: Set<Int> = []

    var style: ReaderStyle {
        didSet {
            guard style != oldValue else { return }
            if let data = try? JSONEncoder().encode(style) { defaults.set(data, forKey: "style") }
            if style.appearance != oldValue.appearance { applyAppearance() }
        }
    }
    /// Where reading left off.
    var lastRead: ChapterRef {
        didSet { defaults.set(lastRead.book * 1000 + lastRead.chapter, forKey: "lastRead") }
    }
    /// A failure to save, shown once in the front window.
    var problem: String?

    @ObservationIgnored let defaults: UserDefaults
    @ObservationIgnored let folder: URL
    @ObservationIgnored private let library: Library
    /// Where the audio Bible is: inside the app, or among a test run's own files.
    @ObservationIgnored private let recordings: URL
    @ObservationIgnored private(set) lazy var assistant = Assistant(self)

    /// The audio Bible.
    @ObservationIgnored private(set) lazy var narrator = Narrator(bible: bible, defaults: defaults, folder: recordings)

    private init() {
        // Test runs keep their data apart from the reader's own.
        let environment = ProcessInfo.processInfo.environment
        if let home = environment["KJV_HOME"] {
            folder = URL(fileURLWithPath: home, isDirectory: true)
            defaults = UserDefaults(suiteName: "app.kjvbible.mac.test")!
            defaults.removePersistentDomain(forName: "app.kjvbible.mac.test")
            recordings = folder.appending(path: "audio", directoryHint: .isDirectory)
        } else {
            folder = URL.applicationSupportDirectory.appending(path: "KJV Bible", directoryHint: .isDirectory)
            defaults = .standard
            recordings = Bundle.main.bundleURL.appending(path: "Contents/Resources/audio", directoryHint: .isDirectory)
        }
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            guard let file = Bundle.main.path(forResource: "bible", ofType: "db") else { throw DatabaseError.missingBible }
            bible = try Bible(path: file)
            library = try Library(path: folder.appending(path: "user.db").path(percentEncoded: false))
        } catch {
            let alert = NSAlert()
            alert.messageText = "KJV Bible can't open its files."
            alert.informativeText = error.localizedDescription
            alert.runModal()
            exit(1)
        }
        style = defaults.data(forKey: "style").flatMap { try? JSONDecoder().decode(ReaderStyle.self, from: $0) } ?? ReaderStyle()
        let last = defaults.integer(forKey: "lastRead")
        lastRead = last > 0 ? ChapterRef(last / 1000, last % 1000) : ChapterRef(43, 1)
        save {
            bookmarks = try library.bookmarks()
            highlights = try library.highlights()
            notes = try library.notes()
            plans = try library.plans()
        }
        reindex()
    }

    func applyAppearance() {
        switch style.appearance {
        case .system: NSApp.appearance = nil
        case .light: NSApp.appearance = NSAppearance(named: .aqua)
        case .dark: NSApp.appearance = NSAppearance(named: .darkAqua)
        }
    }

    private func save(_ change: () throws -> Void) {
        do { try change() } catch { problem = error.localizedDescription }
    }

    private func reindex() {
        highlightColors = Dictionary(highlights.map { ($0.verse, $0.color) }, uniquingKeysWith: { a, _ in a })
        bookmarkedVerses = Set(bookmarks.map(\.verse))
    }

    // MARK: Bookmarks and highlights. Each change can be undone with Command-Z.

    private func undoable(_ name: String, _ undo: UndoManager?, _ back: @escaping @MainActor (AppModel) -> Void) {
        undo?.registerUndo(withTarget: self) { model in MainActor.assumeIsolated { back(model) } }
        undo?.setActionName(name)
    }

    func setBookmarks(_ ids: [Int], on: Bool, undo: UndoManager? = nil) {
        let changing = ids.filter { bookmarkedVerses.contains($0) != on }
        guard !changing.isEmpty else { return }
        save {
            try library.setBookmarks(changing, on: on)
            bookmarks = try library.bookmarks()
        }
        reindex()
        undoable(on ? "Add Bookmark" : "Remove Bookmark", undo) { $0.setBookmarks(changing, on: !on, undo: undo) }
    }

    func toggleBookmarks(_ ids: [Int], undo: UndoManager? = nil) {
        setBookmarks(ids, on: !ids.allSatisfy(bookmarkedVerses.contains), undo: undo)
    }

    /// nil removes the highlight.
    func highlight(_ ids: [Int], _ color: Int?, undo: UndoManager? = nil) {
        guard !ids.isEmpty else { return }
        let before = highlightColors
        save {
            try library.setHighlights(ids, color: color)
            highlights = try library.highlights()
        }
        reindex()
        undoable(color == nil ? "Remove Highlight" : "Highlight", undo) { model in
            for (old, group) in Dictionary(grouping: ids, by: { before[$0] }) { model.highlight(group, old, undo: undo) }
        }
    }

    // MARK: Notes

    func note(_ id: Int?) -> Note? { notes.first { $0.id == id } }
    func notes(on verse: Int) -> [Note] { notes.filter { $0.covers(verse) } }

    /// Makes a note. It is written to disk once there is something in it.
    func newNote(on verses: [Int] = []) -> Note {
        let id = max(Int(Date().timeIntervalSince1970 * 1000), (notes.map(\.id).max() ?? 0) + 1)
        let note = Note(id: id, verse: verses.min() ?? 0, verseEnd: verses.count > 1 ? verses.max()! : 0)
        notes.insert(note, at: 0)
        return note
    }

    func save(_ note: Note) {
        var note = note
        if let i = notes.firstIndex(where: { $0.id == note.id }) {
            guard notes[i].title != note.title || notes[i].body != note.body else { return }
            note.updated = Date()
            notes[i] = note
        } else {
            notes.insert(note, at: 0)
        }
        save { try library.save(note) }
    }

    /// Drops notes that were started and left blank.
    func removeEmptyNotes(except id: Int? = nil) {
        for n in notes where n.isEmpty && n.id != id { save { try library.deleteNote(n.id) } }
        notes.removeAll { $0.isEmpty && $0.id != id }
    }

    func deleteNote(_ id: Int, undo: UndoManager? = nil) {
        guard let old = note(id) else { return }
        notes.removeAll { $0.id == id }
        save { try library.deleteNote(id) }
        if !old.isEmpty { undoable("Delete Note", undo) { $0.save(old) } }
    }

    // MARK: Reading plans

    func plan(_ id: Int?) -> ReadingPlan? { plans.first { $0.id == id } }

    func save(_ plan: ReadingPlan) {
        if let i = plans.firstIndex(where: { $0.id == plan.id }) { plans[i] = plan } else { plans.append(plan) }
        save { try library.save(plan) }
    }

    func addPlan(name: String, about: String, start: Int, days: [[ChapterRef]]) -> ReadingPlan {
        let plan = ReadingPlan(id: (plans.map(\.id).max() ?? 0) + 1, name: name, about: about, start: start, days: days)
        save(plan)
        return plan
    }

    func startPlan(_ template: PlanTemplate) -> ReadingPlan {
        let sizes = bible.chapterSizes()
        return addPlan(name: template.title, about: template.about, start: epochDay(),
                       days: template.days(bible.chapters) { sizes[$0] ?? 25 })
    }

    func setDay(_ day: Int, of id: Int, done: Bool) {
        guard var p = plan(id) else { return }
        if done { p.done.insert(day) } else { p.done.remove(day) }
        save(p)
    }

    /// Moves the schedule so that the first unread day is today.
    func catchUp(_ id: Int) {
        guard var p = plan(id) else { return }
        p.start = epochDay() - p.nextDay
        save(p)
    }

    func deletePlan(_ id: Int, undo: UndoManager? = nil) {
        guard let old = plan(id) else { return }
        plans.removeAll { $0.id == id }
        save { try library.deletePlan(id) }
        undoable("Delete Plan", undo) { $0.save(old) }
    }

    // MARK: Copying

    func copy(_ text: String) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }

    func copyVerses(_ ids: [Int]) { copy(bible.quotation(ids)) }
}

private extension DatabaseError {
    static var missingBible: Error { CocoaError(.fileNoSuchFile, userInfo: [NSLocalizedDescriptionKey: "The Bible text is missing from the app. Install KJV Bible again."]) }
}
