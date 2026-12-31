import Foundation

/// A reader of the audio Bible. Each is a recording of the whole Bible, downloaded in the app when it is wanted.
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
    public var megabytes: Int {
        switch self {
        case .heart: 560
        case .michael: 630
        case .george: 600
        }
    }
    /// Made by tools/release/publish-voices.sh. A new recording needs a new name there and here.
    public var url: URL { URL(string: "https://github.com/dannylombardo/kjv-bible-app/releases/download/voices/kjv-voice-\(rawValue)-apple.tar")! }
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

public enum RecordingError: LocalizedError {
    case damaged
    public var errorDescription: String? { "The file arrived damaged. Try again." }
}

private func freeing(_ work: () throws -> Void) rethrows {
    #if canImport(ObjectiveC)
    try autoreleasepool(invoking: work)
    #else
    try work()
    #endif
}

/// The downloaded voices: one folder of chapters for each.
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

    private func folder(of voice: Voice) -> URL { folder.appendingPathComponent(voice.rawValue, isDirectory: true) }

    public func has(_ voice: Voice) -> Bool {
        FileManager.default.fileExists(atPath: folder(of: voice).appendingPathComponent("index.json").path)
    }

    /// Where the voice's file is downloaded to.
    public func tar(_ voice: Voice) -> URL { folder.appendingPathComponent("\(voice.rawValue).tar") }

    public func delete(_ voice: Voice) throws {
        if FileManager.default.fileExists(atPath: folder(of: voice).path) { try FileManager.default.removeItem(at: folder(of: voice)) }
    }

    /// Turns the downloaded file, a plain tar, into a folder of chapters and deletes it. The list of chapters comes last
    /// in it, so a file that was cut short is noticed.
    public func unpack(_ voice: Voice) throws {
        let files = FileManager.default
        let part = folder.appendingPathComponent("\(voice.rawValue).unpacking", isDirectory: true)
        try? files.removeItem(at: part)
        try files.createDirectory(at: part, withIntermediateDirectories: true)
        do {
            defer { try? files.removeItem(at: tar(voice)) }
            let input = try FileHandle(forReadingFrom: tar(voice))
            defer { try? input.close() }
            var last = ""
            while let head = try input.read(upToCount: 512), head.count == 512, head[0] != 0 {
                func text(_ from: Int, _ count: Int) -> String { String(decoding: head[from..<(from + count)].prefix { $0 != 0 }, as: UTF8.self) }
                last = text(0, 100)
                guard last.range(of: #"^([0-9]{2}-[0-9]{3}\.caf|index\.json)$"#, options: .regularExpression) != nil,
                      let size = Int(text(124, 12).trimmingCharacters(in: .whitespaces), radix: 8) else { throw RecordingError.damaged }
                // A chapter is a few megabytes at most, and is let go of before the next one.
                try freeing {
                    let data = size == 0 ? Data() : try input.read(upToCount: size) ?? Data()
                    guard data.count == size else { throw RecordingError.damaged }
                    try data.write(to: part.appendingPathComponent(last))
                }
                let padding = (512 - size % 512) % 512
                if padding > 0, try input.read(upToCount: padding)?.count != padding { throw RecordingError.damaged }
            }
            guard last == "index.json" else { throw RecordingError.damaged }
            try delete(voice)
            try files.moveItem(at: part, to: folder(of: voice))
        } catch {
            try? files.removeItem(at: part)
            throw error
        }
    }

    /// The voice's chapters, or none when it isn't downloaded.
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
