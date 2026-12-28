import Foundation

/// A reader of the audio Bible. The app comes with a whole recording by each.
public enum Voice: String, CaseIterable, Identifiable, Sendable {
    case heart, michael, george
    public var id: String { rawValue }
    public var name: String { rawValue.capitalized }
    public var about: String {
        switch self {
        case .heart: "Woman, American"
        case .michael: "Man, American"
        case .george: "Man, British"
        }
    }
}

/// One recorded chapter: how long it plays, and the second each verse starts.
public struct ChapterAudio: Equatable, Sendable {
    public let chapter: ChapterRef
    public let seconds: Double
    public let verses: [Double]

    public init(chapter: ChapterRef, seconds: Double, verses: [Double]) {
        self.chapter = chapter
        self.seconds = seconds
        self.verses = verses
    }

    public var fileName: String { String(format: "%02d-%03d.caf", chapter.book, chapter.chapter) }

    /// The verse being read; the chapter's announcement counts as verse 1.
    public func verse(at time: Double) -> Int { max(1, verses.prefix { $0 <= time + 0.05 }.count) }

    public func start(of verse: Int) -> Double { verse > 1 && verse <= verses.count ? verses[verse - 1] : 0 }
}

/// The recorded chapters that come with the app: one folder per voice, made by tools/pack_audio.py --apple.
public struct AudioLibrary: Sendable {
    private struct Index: Decodable {
        struct Entry: Decodable { let seconds: Double, verses: [Double] }
        let chapters: [String: Entry]
    }

    private let folder: URL

    public init(folder: URL) { self.folder = folder }

    public func file(_ voice: Voice, _ audio: ChapterAudio) -> URL {
        folder.appendingPathComponent(voice.rawValue, isDirectory: true).appendingPathComponent(audio.fileName)
    }

    /// The voice's chapters, or none when the app was built without them.
    public func chapters(_ voice: Voice) -> [ChapterRef: ChapterAudio] {
        let list = folder.appendingPathComponent(voice.rawValue, isDirectory: true).appendingPathComponent("index.json")
        guard let data = try? Data(contentsOf: list), let index = try? JSONDecoder().decode(Index.self, from: data) else { return [:] }
        var all: [ChapterRef: ChapterAudio] = [:]
        for (key, c) in index.chapters {
            let parts = key.split(separator: "-").compactMap { Int($0) }
            guard parts.count == 2 else { continue }
            let chapter = ChapterRef(parts[0], parts[1])
            all[chapter] = ChapterAudio(chapter: chapter, seconds: c.seconds, verses: c.verses)
        }
        return all
    }
}
