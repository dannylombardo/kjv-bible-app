import XCTest
@testable import KJVCore

/// Runs against the real Bible database. KJV_DB is the path of an unpacked bible.dat (see mac/README.md).
final class CoreTests: XCTestCase {
    static let bible = try! Bible(path: ProcessInfo.processInfo.environment["KJV_DB"] ?? "/tmp/bible.db")
    var bible: Bible { Self.bible }

    func testCanon() {
        XCTAssertEqual(bible.books.count, 66)
        XCTAssertEqual(bible.chapters.count, 1189)
        XCTAssertEqual(bible.chapter(ChapterRef(19, 119)).count, 176)
        XCTAssertEqual(bible.verse(verseID(43, 11, 35))?.text, "Jesus wept.")
        XCTAssertEqual(bible.chapter(ChapterRef(39, 4), offset: 1), ChapterRef(40, 1))
        XCTAssertNil(bible.chapter(ChapterRef(66, 22), offset: 1))
    }

    func testReferences() {
        XCTAssertEqual(bible.parseReference("John 3:16"), verseID(43, 3, 16))
        XCTAssertEqual(bible.parseReference("john 3 16"), verseID(43, 3, 16))
        XCTAssertEqual(bible.parseReference("1 cor 13"), verseID(46, 13, 0))
        XCTAssertEqual(bible.parseReference("ps 23:1"), verseID(19, 23, 1))
        XCTAssertEqual(bible.parseReference("Psalm 23"), verseID(19, 23, 0))
        XCTAssertEqual(bible.parseReference("Ruth"), verseID(8, 1, 0))
        XCTAssertEqual(bible.parseReference("Rom. 8:28-30"), verseID(45, 8, 28))
        XCTAssertNil(bible.parseReference("John 40"))
        XCTAssertNil(bible.parseReference("grace"))
        XCTAssertNil(bible.parseReference("love 3"))
        let spans = bible.referenceSpans("See 1 John 4:8, Psalm 23 and Romans 8:28-30.")
        XCTAssertEqual(spans.map(\.id), [verseID(62, 4, 8), verseID(19, 23, 0), verseID(45, 8, 28)])
        XCTAssertEqual(spans.last?.end, verseID(45, 8, 30))
    }

    func testLabels() {
        XCTAssertEqual(bible.label(verseID(43, 3, 16)), "John 3:16")
        XCTAssertEqual(bible.label(verseID(19, 23, 0)), "Psalm 23")
        XCTAssertEqual(bible.label(from: verseID(43, 7, 53), to: verseID(43, 8, 11)), "John 7:53–8:11")
        XCTAssertEqual(bible.label([1, 2, 3, 7].map { verseID(1, 1, $0) }), "Genesis 1:1–3, 7")
        XCTAssertEqual(bible.quotation([verseID(43, 11, 35)]), "“Jesus wept.”\n— John 11:35 (KJV)")
    }

    func testSearch() {
        XCTAssertEqual(bible.search("\"the Lord is my shepherd\"").map(\.id), [verseID(19, 23, 1)])
        XCTAssertEqual(bible.search("“the Lord is my shepherd”").count, 1)
        XCTAssertTrue(bible.search("grace", testament: 1).allSatisfy { $0.book >= 40 })
        XCTAssertEqual(bible.search("!!").count, 0)
        XCTAssertEqual(bible.search("\"").count, 0)
        XCTAssertGreaterThan(bible.search("god's").count, 0)
        XCTAssertEqual(searchRanges(in: "Grace be gracious", query: "grac").count, 2)
        // A phrase is one match, and its words don't count elsewhere.
        XCTAssertEqual(searchRanges(in: "The glory of the Son of man", query: "\"son of man\" glor").map(\.length), [5, 10])
    }

    func testMarkup() {
        let john = bible.markup(ChapterRef(43, 3))
        XCTAssertTrue(john[16]!.allSatisfy(\.red))
        XCTAssertFalse(john[1]!.contains(where: \.red))
        XCTAssertEqual(bible.markup(ChapterRef(1, 1))[1]!.map(\.word).joined(separator: " "), "In the beginning God created the heaven and the earth.")
        XCTAssertTrue(bible.markup(ChapterRef(1, 1))[2]!.contains { $0.italic && $0.word == "was" })
        // The styled words must say exactly what the verse says, everywhere.
        for c in bible.chapters where c.chapter % 9 == 1 {
            let m = bible.markup(c)
            for v in bible.chapter(c) { XCTAssertEqual(m[v.verse]?.map(\.word).joined(separator: " "), v.text, bible.label(v.id)) }
        }
    }

    func testOriginalWords() {
        XCTAssertEqual(bible.words(verseID(1, 1, 1)).count, 7)
        XCTAssertEqual(Bible.baseStrong("H7225G"), "H7225")
        XCTAssertEqual(Bible.baseStrong("g26"), "G0026")
        XCTAssertEqual(bible.lexicon("G26")?.gloss, "love")
        XCTAssertEqual(bible.renderings("G0026").first?.english, "love")
        XCTAssertTrue(bible.renderings("G0026").contains { $0.english == "charity" })
        XCTAssertGreaterThan(bible.strongHits("G0026").count, 90)
        XCTAssertEqual(Morph.describe("HVqp3ms"), "Verb · Qal · perfect · 3rd person · masculine · singular")
        XCTAssertEqual(Morph.describe("A-NSM"), "Adjective · nominative · singular · masculine")
        XCTAssertEqual(Morph.describe("V-AAI-3S"), "Verb · aorist · active · indicative · 3rd person · singular")
        XCTAssertEqual(Morph.describe("Hc/Vqw3ms"), "Conjunction  +  Verb · Qal · sequential imperfect · 3rd person · masculine · singular")
    }

    func testWords() {
        XCTAssertEqual(bible.vocabulary().count, 12491)
        XCTAssertEqual(bible.concordance("charity").count, bible.vocabularyWord("charity")?.verses)
        XCTAssertEqual(bible.websterHeadword("abaseth"), "abase")
        XCTAssertFalse(bible.webster("charity").isEmpty)
        XCTAssertTrue(bible.searchWebster("conver").contains { $0.word == "conversation" })
        XCTAssertFalse(bible.strongs(for: "love").isEmpty)
        XCTAssertTrue(bible.searchLexicon("agape").contains { $0.strong == "G0026" })
        XCTAssertTrue(bible.searchLexicon("shalom").contains { $0.strong == "H7965" })
    }

    func testVersions() {
        let acts = verseID(44, 8, 37)
        XCTAssertTrue(bible.compare(1, [acts])[acts]!.missing)
        let colossians = verseID(51, 1, 14)
        XCTAssertTrue(bible.compare(1, [colossians])[colossians]!.dropped.contains("blood"))
        XCTAssertEqual(bible.changeCounts(1)["blood"], bible.changes(1, word: "blood").count)
        XCTAssertEqual(bible.changeCounts(1)[""], bible.changes(1, word: "").count)
        let ns = "In whom we have redemption through his blood" as NSString
        let marks = differences(in: ns as String, from: "in whom we have redemption", onlyKeys: ["blood"])
        XCTAssertEqual(marks.map(ns.substring(with:)), ["blood"])
        for p in Defense.topics.flatMap(\.passages) { XCTAssertNotNil(bible.verse(p.id), p.title) }
    }

    func testPlacesAndTime() {
        XCTAssertEqual(bible.places.count, 962)
        XCTAssertFalse(bible.places(in: verseID(40, 2, 1)).isEmpty)
        XCTAssertGreaterThanOrEqual(bible.places(in: verseID(40, 2, 0)).count, bible.places(in: verseID(40, 2, 1)).count)
        XCTAssertEqual(bible.journeys.count, 19)
        XCTAssertTrue(bible.journeys.allSatisfy { bible.stops($0.id).count > 1 })
        XCTAssertNotNil(bible.timelineItem(for: verseID(2, 14, 21)))
        XCTAssertEqual(TimelineYears.label(-4003), "4004 BC")
        XCTAssertEqual(TimelineYears.label(0), "1 BC")
        XCTAssertEqual(TimelineYears.label(30.3), "AD 30")
        XCTAssertEqual(TimelineYears.span(-974, -957), "975–958 BC")
        XCTAssertEqual(TimelineYears.span(-3, 30), "4 BC – AD 30")
    }

    func testTimelineScale() {
        for y in [-4003.0, -1, 30, 99, 10000, 10500] { XCTAssertEqual(TimelineScale.year(at: TimelineScale.position(y)), y, accuracy: 0.001) }
        for (span, points) in [(5000.0, 900.0), (400, 900), (12, 900)] {
            for from in stride(from: -4010.0, to: 1400, by: 97) {
                let t = TimelineScale.ticks(from: from, to: from + span, pointsPerYear: points / span).map(\.position)
                XCTAssertEqual(t, t.sorted())
                XCTAssertLessThan(t.count, 30)
            }
        }
        let people = bible.timeline.filter { $0.kind == .person }
        let packed = TimelineScale.pack(people, gap: 2) { ($0.start, $0.end) }
        for a in people { for b in people where a.id < b.id && packed.rows[a.id] == packed.rows[b.id] {
            XCTAssertTrue(a.end <= b.start || b.end <= a.start, "\(a.title) overlaps \(b.title)")
        } }
    }

    func testPlans() {
        let sizes = bible.chapterSizes()
        let size: (ChapterRef) -> Int = { sizes[$0]! }
        let year = PlanTemplate.year.days(bible.chapters, size: size)
        XCTAssertEqual(year.count, 365)
        XCTAssertEqual(year.flatMap { $0 }, bible.chapters)
        XCTAssertTrue(PlanTemplate.wisdom.days(bible.chapters, size: size).contains([ChapterRef(19, 119)]))
        let both = PlanTemplate.oldNew.days(bible.chapters, size: size)
        XCTAssertEqual(both.flatMap { $0 }.count, 1189)
        XCTAssertTrue(both[0].contains { $0.book < 40 } && both[0].contains { $0.book >= 40 })
        XCTAssertEqual(PlanCodec.decode(PlanCodec.encode(year)), year)
        XCTAssertEqual(PlanBuilder.chunks(Array(bible.chapters.prefix(10)), perDay: 3).map(\.count), [3, 3, 3, 1])
        XCTAssertEqual(bible.label([ChapterRef(1, 50), ChapterRef(2, 1), ChapterRef(2, 2)]), "Genesis 50; Exodus 1–2")
        var plan = ReadingPlan(id: 1, name: "", about: "", start: 100, days: year)
        XCTAssertEqual(plan.behind(today: 100), 0)
        XCTAssertEqual(plan.behind(today: 102), 2)
        plan.done = [0]
        XCTAssertTrue(plan.doneForToday(today: 100))
        XCTAssertEqual(plan.status(today: 100), "Done for today")
        XCTAssertEqual(epochDay(date(epochDay: 20000)), 20000)
    }

    func testLibrary() throws {
        let path = NSTemporaryDirectory() + "kjv-test-\(UUID().uuidString).db"
        defer { try? FileManager.default.removeItem(atPath: path) }
        var library = try Library(path: path)
        try library.setBookmarks([verseID(43, 3, 0), verseID(43, 3, 16)], on: true)
        try library.setHighlights([verseID(43, 3, 16)], color: 3)
        try library.setHighlights([verseID(43, 3, 17)], color: 1)
        try library.setHighlights([verseID(43, 3, 17)], color: nil)
        let note = Note(id: 7, verse: verseID(43, 3, 16), verseEnd: verseID(43, 3, 18), title: "It's", body: "a \"note\"")
        try library.save(note)
        var plan = ReadingPlan(id: 9, name: "Plan", about: "", start: 5, days: [[ChapterRef(1, 1)], [ChapterRef(1, 2)]], done: [1])
        try library.save(plan)
        plan.done = [0]
        try library.save(plan)
        library = try Library(path: path)
        XCTAssertEqual(try library.bookmarks().count, 2)
        XCTAssertEqual(try library.highlights().map(\.color), [3])
        XCTAssertEqual(try library.notes().first?.body, note.body)
        XCTAssertTrue(try library.notes()[0].covers(verseID(43, 3, 17)))
        XCTAssertEqual(try library.plans(), [plan])
        try library.deletePlan(9)
        XCTAssertTrue(try library.plans().isEmpty)
    }

    func testAssistantLookups() {
        let g = bible.ground("What does \"conversation\" mean in 1 Peter 1:15?", about: nil)
        XCTAssertTrue(g.verses.contains { $0.id == verseID(60, 1, 15) })
        XCTAssertEqual(g.words, ["conversation"])
        XCTAssertEqual(bible.ground("Where is Bethlehem?", about: nil).places.first?.name.hasPrefix("Bethlehem"), true)
        XCTAssertEqual(bible.ground("What does G26 agape mean?", about: nil).strongs, ["G0026"])
        let prompt = bible.prompt("Do modern versions change this?", about: verseID(51, 1, 14), bible.ground("", about: verseID(51, 1, 14)))
        XCTAssertTrue(prompt.contains("How modern versions differ") && prompt.contains("through his blood"))
        XCTAssertEqual(parseSimpleHTML("a <b>b</b> 1 < 2").map(\.text).joined(), "a b 1 < 2")
    }

    /// A voice's file becomes a folder of chapters, unless it is damaged.
    func testUnpackingAVoice() throws {
        func entry(_ name: String, _ data: Data) -> Data {
            var head = Data(count: 512)
            head.replaceSubrange(0..<name.utf8.count, with: Data(name.utf8))
            head.replaceSubrange(124..<135, with: Data(String(format: "%011o", data.count).utf8))
            return head + data + Data(count: (512 - data.count % 512) % 512)
        }
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("kjv-voices-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        let library = AudioLibrary(folder: root)
        let chapter = Data((0..<70_000).map { UInt8(truncatingIfNeeded: $0 &* 7) })
        let list = Data(#"{"chapters":{"43-3":{"seconds":12.5,"verses":[1.5,4]}}}"#.utf8)
        let whole = entry("43-003.caf", chapter) + entry("index.json", list) + Data(count: 1024)

        try whole.write(to: library.tar(.michael))
        XCTAssertFalse(library.has(.michael))
        try library.unpack(.michael)
        XCTAssertTrue(library.has(.michael))
        let john = try XCTUnwrap(library.chapters(.michael)[ChapterRef(43, 3)])
        XCTAssertEqual(try Data(contentsOf: library.file(.michael, john)), chapter)
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: root.path), ["michael"])
        try library.delete(.michael)
        XCTAssertFalse(library.has(.michael))

        for bad in [Data(), whole.prefix(300), whole.prefix(40_000), entry("43-003.caf", chapter), entry("../index.json", list), Data("<html>".utf8) + Data(repeating: 60, count: 3000)] {
            try bad.write(to: library.tar(.michael))
            XCTAssertThrowsError(try library.unpack(.michael))
            XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: root.path), [])
        }
    }

    /// The downloaded recordings.
    func testRecordings() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("kjv-audio-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let mine = root.appendingPathComponent("heart")
        try FileManager.default.createDirectory(at: mine, withIntermediateDirectories: true)
        try Data(#"{"chapters":{"43-3":{"seconds":12.5,"verses":[1.5,4,9.25]},"43-4":{"seconds":3,"verses":[1]}}}"#.utf8)
            .write(to: mine.appendingPathComponent("index.json"))

        let library = AudioLibrary(folder: root)
        let chapters = library.chapters(.heart)
        XCTAssertEqual(chapters.count, 2)
        let john = try XCTUnwrap(chapters[ChapterRef(43, 3)])
        XCTAssertEqual([0, 3.9, 4, 12].map(john.verse(at:)), [1, 1, 2, 3])
        XCTAssertEqual([1, 2, 3].map(john.start(of:)), [0, 4, 9.25])
        XCTAssertEqual(library.file(.heart, john), mine.appendingPathComponent("43-003.caf"))
        XCTAssertTrue(library.chapters(.george).isEmpty)
    }
}
