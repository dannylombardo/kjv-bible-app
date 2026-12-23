import Foundation

/// A note on a verse or range of verses, or a general note when `verse` is 0.
public struct Note: Identifiable, Hashable, Sendable {
    public let id: Int
    public var verse: Int
    public var verseEnd: Int
    public var title: String
    public var body: String
    public var created: Date
    public var updated: Date
    public var isGeneral: Bool { verse == 0 }
    public var isEmpty: Bool { title.trimmed.isEmpty && body.trimmed.isEmpty }

    public init(id: Int, verse: Int = 0, verseEnd: Int = 0, title: String = "", body: String = "", created: Date = Date(), updated: Date = Date()) {
        self.id = id; self.verse = verse; self.verseEnd = verseEnd; self.title = title; self.body = body
        self.created = created; self.updated = updated
    }

    public func covers(_ id: Int) -> Bool { !isGeneral && id >= verse && id <= max(verse, verseEnd) }
}

/// A saved verse, with when it was saved. Bookmarks use verse 0 for a whole chapter.
public struct Mark: Hashable, Sendable {
    public let verse: Int
    public let created: Date
    /// Highlight colour; 0 for bookmarks.
    public var color: Int = 0
}

/// The reader's own data (bookmarks, highlights, notes and plans) in one SQLite file.
/// The tables match the Android and desktop apps' user.db, so a file from one can be opened by another.
public final class Library: @unchecked Sendable {
    private let db: Database

    public init(path: String) throws {
        db = try Database(path: path, readOnly: false)
        let version = try db.query("PRAGMA user_version") { $0.int(0) }.first ?? 0
        guard version < 2 else { return }
        try db.transaction {
            for table in [
                "bookmarks(verse_id INTEGER PRIMARY KEY, created INTEGER NOT NULL)",
                "highlights(verse_id INTEGER PRIMARY KEY, color INTEGER NOT NULL, created INTEGER NOT NULL)",
                "notes(id INTEGER PRIMARY KEY AUTOINCREMENT, verse_id INTEGER NOT NULL DEFAULT 0, verse_end INTEGER NOT NULL DEFAULT 0, "
                    + "title TEXT NOT NULL DEFAULT '', body TEXT NOT NULL DEFAULT '', created INTEGER NOT NULL, updated INTEGER NOT NULL)",
                "plans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, about TEXT NOT NULL DEFAULT '', "
                    + "start INTEGER NOT NULL, days TEXT NOT NULL, created INTEGER NOT NULL)",
                "plan_done(plan_id INTEGER NOT NULL, day INTEGER NOT NULL, PRIMARY KEY(plan_id, day))",
            ] { try db.run("CREATE TABLE IF NOT EXISTS \(table)") }
            try db.run("PRAGMA user_version=2")
        }
    }

    private static func date(_ ms: Int) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }
    private static func ms(_ d: Date) -> Int { Int((d.timeIntervalSince1970 * 1000).rounded()) }

    // MARK: Reading everything back, newest first

    public func bookmarks() throws -> [Mark] {
        try db.query("SELECT verse_id,created FROM bookmarks ORDER BY created DESC,verse_id") { Mark(verse: $0.int(0), created: Self.date($0.int(1))) }
    }

    public func highlights() throws -> [Mark] {
        try db.query("SELECT verse_id,created,color FROM highlights ORDER BY created DESC,verse_id") {
            Mark(verse: $0.int(0), created: Self.date($0.int(1)), color: $0.int(2))
        }
    }

    public func notes() throws -> [Note] {
        try db.query("SELECT id,verse_id,verse_end,title,body,created,updated FROM notes ORDER BY updated DESC") {
            Note(id: $0.int(0), verse: $0.int(1), verseEnd: $0.int(2), title: $0.text(3), body: $0.text(4),
                 created: Self.date($0.int(5)), updated: Self.date($0.int(6)))
        }
    }

    public func plans() throws -> [ReadingPlan] {
        var done: [Int: Set<Int>] = [:]
        for (plan, day) in try db.query("SELECT plan_id,day FROM plan_done", [], { ($0.int(0), $0.int(1)) }) { done[plan, default: []].insert(day) }
        return try db.query("SELECT id,name,about,start,days FROM plans ORDER BY created") {
            ReadingPlan(id: $0.int(0), name: $0.text(1), about: $0.text(2), start: $0.int(3), days: PlanCodec.decode($0.text(4)), done: done[$0.int(0)] ?? [])
        }
    }

    // MARK: Changes

    public func setBookmarks(_ ids: [Int], on: Bool, at date: Date = Date()) throws {
        try db.transaction {
            for id in ids {
                if on { try db.run("INSERT OR REPLACE INTO bookmarks(verse_id,created) VALUES(?,?)", [id, Self.ms(date)]) }
                else { try db.run("DELETE FROM bookmarks WHERE verse_id=?", [id]) }
            }
        }
    }

    /// nil removes the highlight.
    public func setHighlights(_ ids: [Int], color: Int?, at date: Date = Date()) throws {
        try db.transaction {
            for id in ids {
                if let color { try db.run("INSERT OR REPLACE INTO highlights(verse_id,color,created) VALUES(?,?,?)", [id, color, Self.ms(date)]) }
                else { try db.run("DELETE FROM highlights WHERE verse_id=?", [id]) }
            }
        }
    }

    public func save(_ n: Note) throws {
        try db.run("INSERT OR REPLACE INTO notes(id,verse_id,verse_end,title,body,created,updated) VALUES(?,?,?,?,?,?,?)",
                   [n.id, n.verse, n.verseEnd, n.title, n.body, Self.ms(n.created), Self.ms(n.updated)])
    }

    public func deleteNote(_ id: Int) throws { try db.run("DELETE FROM notes WHERE id=?", [id]) }

    /// Adds a plan, or puts back one that was deleted, with its progress.
    public func save(_ p: ReadingPlan) throws {
        try db.transaction {
            try db.run("INSERT OR REPLACE INTO plans(id,name,about,start,days,created) VALUES(?,?,?,?,?,coalesce((SELECT created FROM plans WHERE id=?),?))",
                       [p.id, p.name, p.about, p.start, PlanCodec.encode(p.days), p.id, Self.ms(Date())])
            try db.run("DELETE FROM plan_done WHERE plan_id=?", [p.id])
            for day in p.done { try db.run("INSERT INTO plan_done(plan_id,day) VALUES(?,?)", [p.id, day]) }
        }
    }

    public func deletePlan(_ id: Int) throws {
        try db.transaction {
            try db.run("DELETE FROM plans WHERE id=?", [id])
            try db.run("DELETE FROM plan_done WHERE plan_id=?", [id])
        }
    }
}
