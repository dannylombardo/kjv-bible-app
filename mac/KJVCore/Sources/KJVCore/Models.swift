import Foundation

public struct Book: Identifiable, Hashable, Sendable {
    public let id: Int
    public let name: String
    public let shortName: String
    public let testament: Int
    public let chapters: Int
    public var isOld: Bool { testament == 0 }

    public init(id: Int, name: String, shortName: String, testament: Int, chapters: Int) {
        self.id = id; self.name = name; self.shortName = shortName; self.testament = testament; self.chapters = chapters
    }
}

public struct ChapterRef: Hashable, Codable, Sendable {
    public let book: Int
    public let chapter: Int
    public init(_ book: Int, _ chapter: Int) { self.book = book; self.chapter = chapter }
    public var firstVerse: Int { verseID(book, chapter, 1) }
}

// A verse is one number: book * 1,000,000 + chapter * 1,000 + verse. Verse 0 stands for the whole chapter.
public func verseID(_ book: Int, _ chapter: Int, _ verse: Int) -> Int { book * 1_000_000 + chapter * 1000 + verse }
public func bookOf(_ id: Int) -> Int { id / 1_000_000 }
public func chapterOf(_ id: Int) -> Int { id / 1000 % 1000 }
public func verseOf(_ id: Int) -> Int { id % 1000 }
public func chapterRef(_ id: Int) -> ChapterRef { ChapterRef(bookOf(id), chapterOf(id)) }

public struct Verse: Identifiable, Hashable, Sendable {
    public let id: Int
    public let text: String
    public var book: Int { bookOf(id) }
    public var chapter: Int { chapterOf(id) }
    public var verse: Int { verseOf(id) }
    public init(id: Int, text: String) { self.id = id; self.text = text }
}

/// One Hebrew or Greek word of a verse.
public struct Word: Identifiable, Hashable, Sendable {
    public let position: Int
    public let original: String
    public let translit: String
    public let gloss: String
    public let strong: String
    public let morph: String
    public var id: Int { position }
}

public struct LexEntry: Identifiable, Hashable, Sendable {
    public let strong: String
    public let lemma: String
    public let translit: String
    public let morph: String
    public let gloss: String
    public let definition: String
    public var id: String { strong }
}

public struct Place: Identifiable, Hashable, Sendable {
    public let id: Int
    public let name: String
    public let lat: Double
    public let lon: Double
    public let region: String
    public let about: String
}

/// One KJV word with its Strong's numbers. Italic marks words the translators supplied; red marks the words of Christ.
public struct Token: Hashable, Sendable {
    public let word: String
    public let strongs: [String]
    public let italic: Bool
    public let red: Bool
}

public struct CrossRef: Identifiable, Hashable, Sendable {
    public let start: Int
    public let end: Int
    public let votes: Int
    public let text: String
    public var id: String { "\(start)-\(end)" }
}

public struct VocabWord: Identifiable, Hashable, Sendable {
    public let word: String
    public let count: Int
    public let verses: Int
    public var id: String { word }
}

public struct Rendering: Identifiable, Hashable, Sendable {
    public let english: String
    public let count: Int
    public var id: String { english }
}

/// A verse in a list of results, with the words to emphasize.
public struct Hit: Identifiable, Hashable, Sendable {
    public let verse: Verse
    public let words: Set<String>
    public var id: Int { verse.id }
    public init(verse: Verse, words: Set<String>) { self.verse = verse; self.words = words }
}

public struct Version: Identifiable, Hashable, Sendable {
    public let id: Int
    public let code: String
    public let name: String
    public let about: String
}

/// A verse in another version, with the KJV key words (blood, Jesus, Lord...) it does not have.
public struct AltVerse: Hashable, Sendable {
    public let id: Int
    public let text: String
    public let dropped: [String]
    public let missing: Bool
    public var changed: Bool { missing || !dropped.isEmpty }
}

public struct WebsterSense: Identifiable, Hashable, Sendable {
    public let word: String
    public let partOfSpeech: String
    public let etymology: String
    public let sense: Int
    public let definition: String
    public var id: Int { sense }
}

public struct WebsterHit: Identifiable, Hashable, Sendable {
    public let word: String
    public let snippet: String
    public var id: String { word }
}

public struct Journey: Identifiable, Hashable, Sendable {
    public let id: Int
    public let name: String
    public let about: String
    /// "#RRGGBB"
    public let color: String
    public let start: Double
    public let end: Double
    public let verse: Int
}

public struct JourneyStop: Identifiable, Hashable, Sendable {
    public let seq: Int
    public let name: String
    public let lat: Double
    public let lon: Double
    public let verse: Int
    public let place: Int
    public let note: String
    public var id: Int { seq }
}
