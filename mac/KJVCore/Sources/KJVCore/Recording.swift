import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// A reader of the audio Bible. Each has a whole recording of its own, so only the chosen one is downloaded.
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

/// One recorded chapter: its file size, how long it plays, and the second each verse starts.
public struct ChapterAudio: Equatable, Sendable {
    public let chapter: ChapterRef
    public let bytes: Int
    public let seconds: Double
    public let verses: [Double]

    public init(chapter: ChapterRef, bytes: Int, seconds: Double, verses: [Double]) {
        self.chapter = chapter
        self.bytes = bytes
        self.seconds = seconds
        self.verses = verses
    }

    public var fileName: String { String(format: "%02d-%03d.mp3", chapter.book, chapter.chapter) }

    /// The verse being read; the chapter's announcement counts as verse 1.
    public func verse(at time: Double) -> Int { max(1, verses.prefix { $0 <= time + 0.05 }.count) }

    public func start(of verse: Int) -> Double { verse > 1 && verse <= verses.count ? verses[verse - 1] : 0 }
}

/// The recorded chapters, made by tools/record_audio.py. A chapter is downloaded the first time it is asked for and
/// kept, so it plays offline afterwards.
public actor AudioLibrary {
    public static let home = "https://github.com/dannylombardo/kjv-bible/releases/download"

    private struct Index: Decodable {
        struct Entry: Decodable { let bytes: Int, seconds: Double, verses: [Double] }
        let chapters: [String: Entry]
    }

    private let folder: URL
    private let home: String
    /// Downloads under way: a chapter being fetched ahead may be asked for before it has arrived.
    private var running: [URL: Task<URL, Error>] = [:]

    public init(folder: URL, home: String = AudioLibrary.home) {
        self.folder = folder
        self.home = home
    }

    private func place(_ voice: Voice, _ name: String) throws -> URL {
        let dir = folder.appendingPathComponent(voice.rawValue, isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent(name)
    }

    /// The voice's chapters, from the web or else the last copy, and whether the web answered.
    public func chapters(_ voice: Voice) async -> (chapters: [ChapterRef: ChapterAudio], reached: Bool) {
        var all: [ChapterRef: ChapterAudio] = [:]
        var reached = false
        for testament in ["ot", "nt"] {
            guard let file = try? place(voice, "\(testament).json") else { continue }
            if (try? await Self.download("\(home)/audio-\(voice.rawValue)-\(testament)/index.json", to: file)) != nil { reached = true }
            guard let data = try? Data(contentsOf: file), let index = try? JSONDecoder().decode(Index.self, from: data) else { continue }
            for (key, c) in index.chapters {
                let parts = key.split(separator: "-").compactMap { Int($0) }
                guard parts.count == 2 else { continue }
                let chapter = ChapterRef(parts[0], parts[1])
                all[chapter] = ChapterAudio(chapter: chapter, bytes: c.bytes, seconds: c.seconds, verses: c.verses)
            }
        }
        return (all, reached)
    }

    /// The chapter's sound file. Throws when it can't be had.
    public func fetch(_ voice: Voice, _ audio: ChapterAudio) async throws -> URL {
        let file = try place(voice, audio.fileName)
        if let task = running[file] { return try await task.value }
        if Self.size(file) == audio.bytes { return file }  // a chapter that was recorded again has a different size
        let url = "\(home)/audio-\(voice.rawValue)-\(audio.chapter.book < 40 ? "ot" : "nt")/\(audio.fileName)"
        let task = Task {
            try await Self.download(url, to: file)
            guard Self.size(file) == audio.bytes else {
                try? FileManager.default.removeItem(at: file)
                throw URLError(.cannotParseResponse)
            }
            return file
        }
        running[file] = task
        defer { running[file] = nil }
        return try await task.value
    }

    private static func size(_ file: URL) -> Int? {
        (try? FileManager.default.attributesOfItem(atPath: file.path))?[.size] as? Int
    }

    /// Saves a file, or nothing if the server doesn't have it.
    private static func download(_ address: String, to file: URL) async throws {
        guard let url = URL(string: address) else { throw URLError(.badURL) }
        let (data, response) = try await URLSession.shared.data(from: url)
        switch (response as? HTTPURLResponse)?.statusCode {
        case 200: try data.write(to: file, options: .atomic)
        case 404: break
        default: throw URLError(.badServerResponse)
        }
    }
}
