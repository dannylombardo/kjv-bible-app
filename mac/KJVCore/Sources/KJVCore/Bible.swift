import Foundation

/// Read-only access to the bundled Bible database (KJV, interlinear words, lexicons, places, timeline).
/// Every method is safe to call from any thread. Slow ones should be called off the main thread.
public final class Bible: @unchecked Sendable {
    let db: Database
    public let books: [Book]
    /// Every chapter of the Bible in order.
    public let chapters: [ChapterRef]
    public let versions: [Version]
    public let places: [Place]
    /// Every timeline item, oldest first.
    public let timeline: [TimelineItem]
    public let journeys: [Journey]
    private let chapterIndex: [ChapterRef: Int]
    private let placeIndex: [Int: Place]
    private let references: Pattern
    private let pronunciations: [(strong: String, plain: String)]

    public init(path: String) throws {
        db = try Database(path: path, readOnly: true)
        let books = try db.query("SELECT id,name,short_name,testament,chapters FROM books ORDER BY id") {
            Book(id: $0.int(0), name: $0.text(1), shortName: $0.text(2), testament: $0.int(3), chapters: $0.int(4))
        }
        self.books = books
        chapters = books.flatMap { b in (1...b.chapters).map { ChapterRef(b.id, $0) } }
        chapterIndex = Dictionary(uniqueKeysWithValues: chapters.enumerated().map { ($1, $0) })
        versions = try db.query("SELECT id,code,name,about FROM versions ORDER BY id") {
            Version(id: $0.int(0), code: $0.text(1), name: $0.text(2), about: $0.text(3))
        }
        places = try db.query("SELECT id,name,lat,lon,region,description FROM places ORDER BY name", [], Self.place)
        placeIndex = Dictionary(uniqueKeysWithValues: places.map { ($0.id, $0) })
        timeline = try db.query(
            "SELECT id,kind,title,start,end,verse,place,note,tag,w_start,w_end FROM tl_item ORDER BY start,id"
        ) {
            TimelineItem(id: $0.int(0), kind: TimelineItem.Kind(rawValue: $0.text(1)) ?? .event, title: $0.text(2), start: $0.double(3),
                         end: $0.double(4), verse: $0.int(5), place: $0.int(6), note: $0.text(7), tag: $0.text(8),
                         writtenStart: $0.double(9), writtenEnd: $0.double(10))
        }
        journeys = try db.query("SELECT id,name,about,color,start,end,verse FROM journey ORDER BY start,id") {
            Journey(id: $0.int(0), name: $0.text(1), about: $0.text(2), color: $0.text(3), start: $0.double(4), end: $0.double(5), verse: $0.int(6))
        }
        pronunciations = try db.query("SELECT strong,translit FROM lexicon WHERE length(strong)=5") { ($0.text(0), Self.plainLetters($0.text(1))) }
        // Longest names first, so "1 John" is not read as "John".
        let names = Set(books.flatMap { [$0.name, $0.shortName] } + ["Psalm"]).sorted { ($0.count, $0) > ($1.count, $1) }
            .map { Pattern.escape($0).replacingOccurrences(of: " ", with: "\\s*") }.joined(separator: "|")
        references = Pattern("\\b(\(names))\\.?\\s+(\\d{1,3})(?::(\\d{1,3})(?:\\s*[-–]\\s*(\\d{1,3}))?)?", ignoreCase: true)
    }

    /// Queries only fail if the app's own file is damaged, so callers get an empty list instead of an error to handle.
    private func query<T>(_ sql: String, _ args: [SQLValue] = [], _ map: (Row) -> T) -> [T] {
        do { return try db.query(sql, args, map) } catch {
            assertionFailure("\(error) in \(sql)")
            return []
        }
    }

    private static func place(_ r: Row) -> Place {
        // Names are stored as "Great_Sea".
        Place(id: r.int(0), name: r.text(1).replacingOccurrences(of: "_", with: " "), lat: r.double(2), lon: r.double(3), region: r.text(4), about: r.text(5))
    }
    private static func verse(_ r: Row) -> Verse { Verse(id: r.int(0), text: r.text(1)) }
    private static func lexEntry(_ r: Row) -> LexEntry {
        LexEntry(strong: r.text(0), lemma: r.text(1), translit: r.text(2), morph: r.text(3), gloss: r.text(4), definition: r.text(5))
    }

    // MARK: - Books, chapters and labels

    public func book(_ id: Int) -> Book? { books.indices.contains(id - 1) ? books[id - 1] : nil }

    public func index(of c: ChapterRef) -> Int? { chapterIndex[c] }

    /// The chapter `offset` places after (or before) this one, or nil past either end of the Bible.
    public func chapter(_ c: ChapterRef, offset: Int) -> ChapterRef? {
        guard let i = chapterIndex[c], chapters.indices.contains(i + offset) else { return nil }
        return chapters[i + offset]
    }

    public func label(_ c: ChapterRef) -> String {
        // One psalm is "Psalm 23"; the book is "Psalms".
        c.book == 19 ? "Psalm \(c.chapter)" : "\(book(c.book)?.name ?? "?") \(c.chapter)"
    }

    /// "John 3:16", or "John 3" for a whole chapter (verse 0).
    public func label(_ id: Int) -> String {
        verseOf(id) == 0 ? label(chapterRef(id)) : "\(label(chapterRef(id))):\(verseOf(id))"
    }

    /// "Romans 8:28–30", "Genesis 1:1–2:3", "Malachi 4:6 – Matthew 1:1".
    public func label(from start: Int, to end: Int) -> String {
        if end <= start { return label(start) }
        if chapterRef(start) == chapterRef(end) { return "\(label(start))–\(verseOf(end))" }
        if bookOf(start) == bookOf(end) { return "\(label(start))–\(chapterOf(end)):\(verseOf(end))" }
        return "\(label(start)) – \(label(end))"
    }

    /// "John 3:16–18, 20" for verses of one chapter.
    public func label(_ ids: [Int]) -> String {
        guard let first = ids.min() else { return "" }
        return "\(label(chapterRef(first))):\(verseListLabel(ids))"
    }

    /// Reads references such as "John 3:16", "1 cor 13", "ps 23". Returns a verse id; verse 0 means the whole chapter.
    /// A book name alone gives its first chapter.
    public func parseReference(_ raw: String) -> Int? {
        guard let m = Pattern("^\\s*([1-3]?\\s*[a-zA-Z][a-zA-Z .]*?)\\s*(?:(\\d+)(?:\\s*[:. ]\\s*(\\d+))?(?:\\s*[-–]\\s*\\d+)?)?\\s*$").first(raw)
        else { return nil }
        let name = m.groups[1].lowercased().filter { $0.isLetter || $0.isNumber }
        func flat(_ s: String) -> String { s.lowercased().filter { $0 != " " } }
        // Without a chapter number, only a full book name counts: "job" is a book, but "la" is a search.
        let exact = books.first { flat($0.name) == name || flat($0.shortName) == name } ?? (name == "psalm" ? book(19) : nil)
        if m.groups[2].isEmpty {
            guard let exact, flat(exact.name) == name || name == "psalm" else { return nil }
            return verseID(exact.id, 1, 0)
        }
        guard let found = exact ?? (name.count >= 2 ? books.first { flat($0.name).hasPrefix(name) } : nil),
              let chapter = Int(m.groups[2]), (1...found.chapters).contains(chapter) else { return nil }
        let verse = Int(m.groups[3]) ?? 0
        guard verse <= 200 else { return nil }
        return verseID(found.id, chapter, verse)
    }

    /// Every reference written in a text, with where it is, for making them clickable.
    public func referenceSpans(_ text: String) -> [(range: NSRange, id: Int, end: Int)] {
        references.matches(text).compactMap { m in
            guard let c = parseReference("\(m.groups[1]) \(m.groups[2])") else { return nil }
            let verse = Int(m.groups[3]) ?? 0
            let last = Int(m.groups[4]) ?? 0
            return (m.range, c + verse, last > verse ? c + last : c + verse)
        }
    }

    // MARK: - Verses

    public func chapter(_ c: ChapterRef) -> [Verse] {
        let lo = verseID(c.book, c.chapter, 0)
        return query("SELECT id,text FROM verses WHERE id BETWEEN ? AND ? ORDER BY id", [lo, lo + 999], Self.verse)
    }

    public func verses(_ ids: [Int]) -> [Verse] {
        let unique = Array(Set(ids)).sorted()
        return stride(from: 0, to: unique.count, by: 500).flatMap { i in
            let list = unique[i..<min(i + 500, unique.count)].map(String.init).joined(separator: ",")
            return query("SELECT id,text FROM verses WHERE id IN (\(list)) ORDER BY id", [], Self.verse)
        }
    }

    public func verses(from start: Int, to end: Int) -> [Verse] {
        query("SELECT id,text FROM verses WHERE id BETWEEN ? AND ? ORDER BY id", [start, max(start, end)], Self.verse)
    }

    public func verse(_ id: Int) -> Verse? { verses([id]).first }

    /// Verses in the order given. Verse 0, a whole chapter, is shown with the text of its first verse.
    public func versesInOrder(_ ids: [Int]) -> [Verse] {
        let found = Dictionary(uniqueKeysWithValues: verses(ids.map { verseOf($0) == 0 ? $0 + 1 : $0 }).map { ($0.id, $0.text) })
        return ids.compactMap { id in found[verseOf(id) == 0 ? id + 1 : id].map { Verse(id: id, text: $0) } }
    }

    /// Quotation text for copying and sharing: the words, then the reference.
    public func quotation(_ ids: [Int]) -> String {
        let verses = verses(ids)
        guard !verses.isEmpty else { return "" }
        let body = verses.map { verses.count > 1 ? "\($0.verse) \($0.text)" : $0.text }.joined(separator: " ")
        return "“\(body)”\n— \(label(verses.map(\.id))) (KJV)"
    }

    /// The styled words of every verse of a chapter, keyed by verse number.
    public func markup(_ c: ChapterRef) -> [Int: [Token]] {
        let lo = verseID(c.book, c.chapter, 0)
        return Dictionary(uniqueKeysWithValues: query("SELECT id,tokens FROM markup WHERE id BETWEEN ? AND ?", [lo, lo + 999]) {
            (verseOf($0.int(0)), Self.parseTokens($0.text(1)))
        })
    }

    static func parseTokens(_ raw: String) -> [Token] {
        raw.split(separator: " ").map { piece in
            var t = piece
            let red = t.first == "\u{1d}"
            if red { t = t.dropFirst() }
            let italic = t.first == "\u{1e}"
            if italic { t = t.dropFirst() }
            guard let i = t.firstIndex(of: "\u{1f}") else { return Token(word: String(t), strongs: [], italic: italic, red: red) }
            return Token(word: String(t[..<i]), strongs: t[t.index(after: i)...].split(separator: ",").map(String.init), italic: italic, red: red)
        }
    }

    /// Verse count of every chapter, for balancing reading plans.
    public func chapterSizes() -> [ChapterRef: Int] {
        Dictionary(uniqueKeysWithValues: query("SELECT book,chapter,COUNT(*) FROM verses GROUP BY book,chapter") {
            (ChapterRef($0.int(0), $0.int(1)), $0.int(2))
        })
    }

    public func verseOfTheDay(_ date: Date = Date()) -> Verse? {
        let n = Self.dailyVerses.count
        return verse(Self.dailyVerses[((epochDay(date) % n) + n) % n])
    }

    // MARK: - Search

    /// Full-text search. Words match as prefixes; text in quotes matches as a phrase. `testament`: 0 Old, 1 New, nil both.
    public func search(_ raw: String, testament: Int? = nil, limit: Int = 2000) -> [Verse] {
        guard let match = Self.ftsQuery(raw) else { return [] }
        let filter = testament == 0 ? " AND v.book<=39" : testament == 1 ? " AND v.book>=40" : ""
        return query("SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid "
            + "WHERE verses_fts MATCH ?\(filter) ORDER BY v.id LIMIT \(limit)", [match], Self.verse)
    }

    static func ftsQuery(_ raw: String) -> String? {
        let straight = raw.replacingOccurrences(of: "“", with: "\"").replacingOccurrences(of: "”", with: "\"")
            .replacingOccurrences(of: "’", with: "'")
        let word = Pattern("[\\p{L}\\p{N}']+")
        let parts: [String] = Pattern("\"([^\"]+)\"|([^\\s\"]+)").matches(straight).compactMap { m in
            if !m.groups[1].isEmpty {
                let words = word.matches(m.groups[1]).map { $0.groups[0] }
                return words.isEmpty ? nil : "\"\(words.joined(separator: " "))\""
            }
            let w = word.matches(m.groups[2]).map { $0.groups[0] }.joined()
            return w.isEmpty ? nil : "\(w)*"
        }
        return parts.isEmpty ? nil : parts.joined(separator: " ")
    }

    // MARK: - Hebrew and Greek

    public func words(_ id: Int) -> [Word] {
        query("SELECT pos,original,translit,gloss,strong,morph FROM words WHERE book=? AND chapter=? AND verse=? ORDER BY pos",
              [bookOf(id), chapterOf(id), verseOf(id)]) {
            Word(position: $0.int(0), original: $0.text(1), translit: $0.text(2), gloss: $0.text(3), strong: $0.text(4), morph: $0.text(5))
        }
    }

    /// "H7225G" and "h7225" both become "H7225"; "G26" becomes "G0026".
    public static func baseStrong(_ s: String) -> String {
        guard let m = Pattern("^([HG])\\s*0*(\\d{1,5})", ignoreCase: true).first(s) else { return s }
        return m.groups[1].uppercased() + String(repeating: "0", count: max(0, 4 - m.groups[2].count)) + m.groups[2]
    }

    public static func isStrong(_ s: String) -> Bool { Pattern("^\\s*[HG]\\s*\\d{1,4}\\s*$", ignoreCase: true).found(in: s) }

    public func lexicon(_ strong: String) -> LexEntry? {
        for key in [strong, Self.baseStrong(strong)] {
            if let hit = query("SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE strong=?", [key], Self.lexEntry).first {
                return hit
            }
        }
        return nil
    }

    private static func plainLetters(_ s: String) -> String {
        s.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil).filter { ("a"..."z").contains($0) }
    }

    public func searchLexicon(_ raw: String, limit: Int = 200) -> [LexEntry] {
        let q = raw.trimmed
        if q.isEmpty { return [] }
        if Self.isStrong(q) { return lexicon(Self.baseStrong(q)).map { [$0] } ?? [] }
        // Pronunciations are spelled with accents and syllable dots (a.ga.pē), so compare plain letters.
        let plain = Self.plainLetters(q)
        let sounds = plain.isEmpty ? [] : pronunciations.filter { $0.plain.hasPrefix(plain) }.sorted { $0.plain.count < $1.plain.count }
            .prefix(40).map { "'\($0.strong)'" }
        return query("SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE length(strong)=5 AND "
            + "(gloss LIKE ? OR lemma LIKE ? OR strong IN (\(sounds.joined(separator: ",")))) "
            + "ORDER BY (gloss LIKE ?) DESC, length(gloss), strong LIMIT \(limit)",
            ["%\(q)%", "%\(q)%", "\(q)%"], Self.lexEntry)
    }

    /// How the KJV translated a Strong's number, most often first.
    public func renderings(_ strong: String) -> [Rendering] {
        query("SELECT lower(english) e,count(*) n FROM kjv_strongs WHERE strong=? AND english<>'' GROUP BY e ORDER BY n DESC,e",
              [Self.baseStrong(strong)]) { Rendering(english: $0.text(0), count: $0.int(1)) }
    }

    /// Every KJV verse where a Strong's number occurs, with the English words used for it.
    public func strongHits(_ strong: String) -> [Hit] {
        let rows = query("SELECT k.verse_id,k.english,v.text FROM kjv_strongs k JOIN verses v ON v.id=k.verse_id "
            + "WHERE k.strong=? ORDER BY k.verse_id", [Self.baseStrong(strong)]) { ($0.int(0), $0.text(1).lowercased(), $0.text(2)) }
        var out: [Hit] = []
        for (id, english, text) in rows {
            if let last = out.last, last.id == id {
                out[out.count - 1] = Hit(verse: last.verse, words: last.words.union([english]))
            } else {
                out.append(Hit(verse: Verse(id: id, text: text), words: [english]))
            }
        }
        return out
    }

    // MARK: - Concordance and dictionary

    public func vocabulary(_ prefix: String = "") -> [VocabWord] {
        let p = prefix.trimmed.lowercased()
        return query("SELECT word,count,verses FROM vocab WHERE word >= ? AND word < ? ORDER BY word", [p, p + "\u{ffff}"]) {
            VocabWord(word: $0.text(0), count: $0.int(1), verses: $0.int(2))
        }
    }

    public func vocabularyWord(_ word: String) -> VocabWord? {
        query("SELECT word,count,verses FROM vocab WHERE word=?", [word.lowercased()]) {
            VocabWord(word: $0.text(0), count: $0.int(1), verses: $0.int(2))
        }.first
    }

    /// Every verse containing an exact English word.
    public func concordance(_ word: String) -> [Verse] {
        let w = word.lowercased().filter { ("a"..."z").contains($0) || $0 == "'" }
        if w.isEmpty { return [] }
        let exact = Pattern("\\b\(Pattern.escape(w))\\b", ignoreCase: true)
        return query("SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? ORDER BY v.id",
                     ["\"\(w)\""], Self.verse).filter { exact.found(in: $0.text) }
    }

    /// Strong's numbers the KJV used for an English word, most frequent first.
    public func strongs(for word: String) -> [(strong: String, count: Int)] {
        query("SELECT strong,count(*) n FROM kjv_strongs WHERE english=? COLLATE NOCASE GROUP BY strong ORDER BY n DESC,strong LIMIT 30", [word]) {
            ($0.text(0), $0.int(1))
        }
    }

    /// The Webster's 1828 headword for a word as the KJV spells it (abaseth -> abase).
    public func websterHeadword(_ raw: String) -> String? {
        let w = raw.lowercased().filter { $0.isLetter || $0 == "-" }
        if w.isEmpty { return nil }
        var candidates = [w] + query("SELECT root FROM webster_form WHERE form=?", [w]) { $0.text(0) }
        let endings = [("eth", ""), ("eth", "e"), ("est", ""), ("est", "e"), ("ed", ""), ("ed", "e"), ("ies", "y"),
                       ("es", ""), ("s", ""), ("ing", ""), ("ing", "e")]
        for (suffix, replacement) in endings where w.hasSuffix(suffix) && w.count > suffix.count + 2 {
            candidates.append(w.dropLast(suffix.count) + replacement)
        }
        return candidates.first { !query("SELECT 1 FROM webster WHERE word=? LIMIT 1", [$0]) { $0.int(0) }.isEmpty }
    }

    public func webster(_ word: String) -> [WebsterSense] {
        query("SELECT word,pos,etym,sense,def FROM webster WHERE word=? ORDER BY id", [word.lowercased()]) {
            WebsterSense(word: $0.text(0), partOfSpeech: $0.text(1), etymology: $0.text(2), sense: $0.int(3), definition: $0.text(4))
        }
    }

    /// Headwords starting with the text or, when there are none, headwords whose definitions contain its words.
    public func searchWebster(_ raw: String, limit: Int = 300) -> [WebsterHit] {
        let q = raw.trimmed.lowercased()
        if q.isEmpty { return [] }
        if !q.contains(" ") {
            let heads = query("SELECT word,def FROM webster WHERE word >= ? AND word < ? AND sense=1 ORDER BY word LIMIT \(limit)",
                              [q, q + "\u{ffff}"]) { WebsterHit(word: $0.text(0), snippet: $0.text(1)) }
            if !heads.isEmpty { return Self.unique(heads) }
        }
        let match = Pattern("[\\p{L}\\p{N}]{2,}").matches(q).map { $0.groups[0] }.joined(separator: " ")
        if match.isEmpty { return [] }
        return Self.unique(query("SELECT w.word,w.def FROM webster_fts f JOIN webster w ON w.id=f.docid WHERE webster_fts MATCH ? LIMIT \(limit)",
                                 [match]) { WebsterHit(word: $0.text(0), snippet: $0.text(1)) })
    }

    private static func unique(_ hits: [WebsterHit]) -> [WebsterHit] {
        var seen = Set<String>()
        return hits.filter { seen.insert($0.word).inserted }
    }

    // MARK: - Cross references and other versions

    public func crossRefs(_ id: Int, limit: Int = 200) -> [CrossRef] {
        query("SELECT x.to_start,x.to_end,x.votes,coalesce(v.text,'') FROM xrefs x LEFT JOIN verses v ON v.id=x.to_start "
            + "WHERE x.from_id=? ORDER BY x.votes DESC,x.to_start LIMIT \(limit)", [id]) {
            CrossRef(start: $0.int(0), end: $0.int(1), votes: $0.int(2), text: $0.text(3))
        }
    }

    /// Another version's text and what it leaves out, keyed by verse id.
    public func compare(_ version: Int, _ ids: [Int]) -> [Int: AltVerse] {
        if ids.isEmpty { return [:] }
        let list = ids.map(String.init).joined(separator: ",")
        let drops = Dictionary(uniqueKeysWithValues: query("SELECT id,words,missing FROM keydiff WHERE version=? AND id IN (\(list))", [version]) {
            ($0.int(0), ($0.text(1).split(separator: ",").map(String.init), $0.int(2) == 1))
        })
        let texts = Dictionary(uniqueKeysWithValues: query("SELECT id,text FROM alt WHERE version=? AND id IN (\(list))", [version]) {
            ($0.int(0), $0.text(1))
        })
        return Dictionary(uniqueKeysWithValues: Set(ids).map { id in
            let text = texts[id] ?? ""
            let drop = drops[id]
            return (id, AltVerse(id: id, text: text, dropped: drop?.0 ?? [], missing: drop?.1 == true || text.trimmed.isEmpty))
        })
    }

    /// Verses where a version leaves out a KJV key word ("" = whole verses left out).
    public func changes(_ version: Int, word: String) -> [Int] {
        word.isEmpty
            ? query("SELECT id FROM keydiff WHERE version=? AND missing=1 ORDER BY id", [version]) { $0.int(0) }
            : query("SELECT id FROM keydiff WHERE version=? AND (','||words||',') LIKE ? ORDER BY id", [version, "%,\(word),%"]) { $0.int(0) }
    }

    public func changeCounts(_ version: Int) -> [String: Int] {
        var out: [String: Int] = [:]
        for (words, missing) in query("SELECT words,missing FROM keydiff WHERE version=?", [version], { ($0.text(0), $0.int(1)) }) {
            if missing == 1 { out["", default: 0] += 1 }
            for w in words.split(separator: ",") { out[String(w), default: 0] += 1 }
        }
        return out
    }

    // MARK: - Places, journeys and timeline

    public func place(_ id: Int) -> Place? { placeIndex[id] }

    /// Places mentioned in a verse, or in the whole chapter for verse 0.
    public func places(in id: Int) -> [Place] {
        let one = verseOf(id) == 0 ? "" : " AND r.verse=\(verseOf(id))"
        return query("SELECT p.id,p.name,p.lat,p.lon,p.region,p.description FROM place_refs r JOIN places p ON p.id=r.place "
            + "WHERE r.book=? AND r.chapter=?\(one) GROUP BY p.id ORDER BY p.name", [bookOf(id), chapterOf(id)], Self.place)
    }

    public func verses(mentioning place: Int) -> [Int] {
        query("SELECT DISTINCT book,chapter,verse FROM place_refs WHERE place=? ORDER BY book,chapter,verse", [place]) {
            verseID($0.int(0), $0.int(1), $0.int(2))
        }
    }

    public func stops(_ journey: Int) -> [JourneyStop] {
        query("SELECT seq,name,lat,lon,verse,place,note FROM journey_stop WHERE journey=? ORDER BY seq", [journey]) {
            JourneyStop(seq: $0.int(0), name: $0.text(1), lat: $0.double(2), lon: $0.double(3), verse: $0.int(4), place: $0.int(5), note: $0.text(6))
        }
    }

    /// Journeys with a stop told in this chapter.
    public func journeys(in c: ChapterRef) -> [Journey] {
        let lo = verseID(c.book, c.chapter, 0)
        let ids = Set(query("SELECT DISTINCT journey FROM journey_stop WHERE verse BETWEEN ? AND ?", [lo, lo + 999]) { $0.int(0) })
        return journeys.filter { ids.contains($0.id) }
    }

    /// Timeline events told in a verse, or anywhere in the chapter for verse 0.
    public func events(in id: Int) -> [TimelineItem] {
        let ids = Set(query("SELECT DISTINCT item FROM tl_verse WHERE verse BETWEEN ? AND ?", [id, verseOf(id) == 0 ? id + 999 : id]) { $0.int(0) })
        return timeline.filter { ids.contains($0.id) }
    }

    /// The best timeline item for a verse: its own event, one in its chapter, or its book.
    public func timelineItem(for id: Int) -> TimelineItem? {
        events(in: id).first ?? events(in: verseID(bookOf(id), chapterOf(id), 0)).first
            ?? timeline.first { $0.kind == .book && $0.tag == "\(bookOf(id))" }
    }

    static let dailyVerses = [
        verseID(43, 3, 16), verseID(19, 23, 1), verseID(20, 3, 5), verseID(23, 40, 31), verseID(45, 8, 28),
        verseID(50, 4, 13), verseID(24, 29, 11), verseID(6, 1, 9), verseID(19, 46, 1), verseID(40, 11, 28),
        verseID(45, 12, 2), verseID(49, 2, 8), verseID(58, 11, 1), verseID(19, 119, 105), verseID(46, 13, 13),
        verseID(48, 5, 22), verseID(43, 14, 6), verseID(62, 1, 9), verseID(19, 27, 1), verseID(23, 41, 10),
        verseID(40, 6, 33), verseID(45, 5, 8), verseID(47, 5, 17), verseID(55, 1, 7), verseID(19, 37, 4),
        verseID(25, 3, 22), verseID(43, 16, 33), verseID(59, 1, 5), verseID(50, 4, 6), verseID(19, 91, 1),
        verseID(40, 5, 16), verseID(45, 10, 9), verseID(19, 34, 8), verseID(20, 18, 10), verseID(43, 1, 1),
        verseID(58, 4, 16), verseID(19, 118, 24), verseID(23, 26, 3), verseID(51, 3, 23), verseID(60, 5, 7),
        verseID(44, 1, 8), verseID(5, 31, 6), verseID(19, 139, 14), verseID(40, 28, 19), verseID(45, 15, 13),
        verseID(43, 15, 13), verseID(33, 6, 8), verseID(19, 121, 1), verseID(49, 6, 10), verseID(66, 21, 4),
        verseID(19, 103, 1), verseID(41, 10, 27), verseID(52, 5, 18), verseID(20, 16, 3), verseID(42, 1, 37),
        verseID(19, 16, 11), verseID(18, 19, 25), verseID(43, 11, 25), verseID(54, 6, 12), verseID(19, 51, 10),
    ]
}
