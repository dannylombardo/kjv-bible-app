import AVFoundation
import KJVCore
import MediaPlayer
import Observation

/// Reads chapters aloud. There is one for the whole app. Media keys, headphones and Control Center work it too.
@MainActor @Observable
final class Narrator {
    enum State { case off, loading, playing, paused, failed }

    static let speeds = 0.5...2.0

    private(set) var state = State.off
    /// The chapter being read, or nil when the reader is off.
    private(set) var chapter: ChapterRef?
    private(set) var verse = 0
    private(set) var time = 0.0
    private(set) var length = 0.0
    private(set) var problem = ""

    /// Changing the voice carries on from the start of the same verse.
    var voice: Voice {
        didSet {
            guard voice != oldValue else { return }
            defaults.set(voice.rawValue, forKey: "audioVoice")
            let (now, from, paused) = (chapter, verse, state == .paused)
            halt()
            chapters = nil
            if let now { play(now, verse: from, paused: paused) }
        }
    }
    private(set) var speed: Double

    /// The voices that can be used, and the ones on their way with how much of each has arrived.
    private(set) var installed: Set<Voice> = []
    private(set) var downloads: [Voice: Double] = [:]
    private(set) var downloadProblems: [Voice: String] = [:]
    /// Whether the voices are showing. They come up by themselves when there is none to read with yet.
    var choosing = false

    @ObservationIgnored private let bible: Bible
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private let library: AudioLibrary
    @ObservationIgnored private lazy var player = makePlayer()
    @ObservationIgnored private var chapters: [ChapterRef: ChapterAudio]?
    @ObservationIgnored private var current: ChapterAudio?
    @ObservationIgnored private var loading: Task<Void, Never>?
    @ObservationIgnored private var transfers: [Voice: Download] = [:]

    init(bible: Bible, defaults: UserDefaults, folder: URL) {
        self.bible = bible
        self.defaults = defaults
        library = AudioLibrary(folder: folder)
        voice = defaults.string(forKey: "audioVoice").flatMap(Voice.init) ?? .heart
        let saved = defaults.double(forKey: "audioSpeed")
        speed = saved == 0 ? 1 : Self.tidy(saved)
        lookAgain()
    }

    // MARK: Voices

    func lookAgain() {
        installed = Set(Voice.allCases.filter(library.has))
        settle()
    }

    /// Picks a downloaded voice when the chosen one isn't.
    private func settle() {
        if !installed.contains(voice), let other = Voice.allCases.first(where: installed.contains) { voice = other }
    }

    func download(_ v: Voice) {
        guard downloads[v] == nil, !installed.contains(v) else { return }
        downloads[v] = 0
        downloadProblems[v] = nil
        transfers[v] = Download(v.url, to: library.tar(v)) { [weak self] p in
            self?.downloads[v] = p
        } onDone: { [weak self] error in
            guard let self else { return }
            transfers[v] = nil
            if let error { return finish(v, error) }
            Task {
                let problem = await Task.detached { [library = self.library] () -> Error? in
                    do { try library.unpack(v); return nil } catch { return error }
                }.value
                self.finish(v, problem)
            }
        }
    }

    private func finish(_ v: Voice, _ problem: Error?) {
        downloads[v] = nil
        downloadProblems[v] = problem?.localizedDescription
        guard problem == nil else { return }
        // The bar only said that a voice was needed.
        if installed.isEmpty, state == .failed { stop() }
        installed.insert(v)
        settle()
    }

    /// Once the whole file is here it is only being unpacked, which takes a moment.
    func canCancel(_ v: Voice) -> Bool { transfers[v] != nil }

    func cancelDownload(_ v: Voice) {
        guard let transfer = transfers.removeValue(forKey: v) else { return }
        transfer.cancel()
        downloads[v] = nil
    }

    func delete(_ v: Voice) {
        if v == voice { stop(); chapters = nil }
        try? library.delete(v)
        installed.remove(v)
        settle()
    }

    private static func tidy(_ speed: Double) -> Double {
        (min(max(speed, speeds.lowerBound), speeds.upperBound) * 10).rounded() / 10
    }

    // MARK: What the reader asks for

    /// Reads a chapter aloud, from a verse if one is given.
    func play(_ to: ChapterRef, verse from: Int = 0, paused: Bool = false) {
        if let current, chapter == to {
            if from > 0 { seek(current.start(of: from)) }
            run(true)
            return
        }
        halt()
        (chapter, state, verse, time, length, problem) = (to, .loading, 0, 0, 0, "")
        guard !installed.isEmpty else {
            fail("Download a voice to hear the Bible read aloud.")
            choosing = true
            return
        }
        let voice = voice
        loading = Task {
            var known = chapters
            if known == nil {
                known = await Task.detached { [library] in library.chapters(voice) }.value
                if Task.isCancelled { return }
                chapters = known
            }
            guard let audio = known?[to] else { return fail("\(voice.name) hasn't recorded \(bible.label(to)) yet.") }
            start(audio, library.file(voice, audio), at: audio.start(of: from), paused: paused)
        }
    }

    func toggle() {
        switch state {
        case .playing: run(false)
        case .paused: run(true)
        case .failed: if let chapter { play(chapter) }
        case .loading: stop()
        case .off: break
        }
    }

    /// Faster or slower. The pitch of the voice stays as it is.
    func setSpeed(_ to: Double) {
        let to = Self.tidy(to)
        guard to != speed else { return }
        speed = to
        defaults.set(to, forKey: "audioSpeed")
        if state == .playing { player.rate = Float(to) }
        showInControlCenter()
    }

    func stop() {
        halt()
        (chapter, state, verse) = (nil, .off, 0)
    }

    func seek(_ to: Double) {
        guard let current else { return }
        let to = min(max(0, to), max(0, length - 0.2))
        player.seek(to: CMTime(seconds: to, preferredTimescale: 1000), toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in self?.showInControlCenter() }
        }
        move(to, in: current)
    }

    /// One verse back or forward. Going back restarts the verse first, once it is well under way.
    func step(_ by: Int) {
        guard let current else { return }
        let here = current.verse(at: time)
        let target = by < 0 && time - current.start(of: here) > 2 ? here : here + by
        if target > current.verses.count { skip(1) } else { seek(current.start(of: target)) }
    }

    /// One chapter back or forward.
    func skip(_ by: Int) {
        if let chapter, let to = bible.chapter(chapter, offset: by) { play(to) }
    }

    // MARK: Sound

    private func makePlayer() -> AVPlayer {
        let player = AVPlayer()
        player.actionAtItemEnd = .pause
        player.addPeriodicTimeObserver(forInterval: CMTime(value: 1, timescale: 5), queue: .main) { [weak self] now in
            MainActor.assumeIsolated {
                guard let self, self.state == .playing, let current = self.current, now.seconds.isFinite else { return }
                self.move(now.seconds, in: current)
            }
        }
        let center = NotificationCenter.default
        center.addObserver(forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated {
                guard let self, item === self.player.currentItem, let chapter = self.chapter else { return }
                if let next = self.bible.chapter(chapter, offset: 1) { self.play(next) } else { self.stop() }
            }
        }
        center.addObserver(forName: .AVPlayerItemFailedToPlayToEndTime, object: nil, queue: .main) { [weak self] note in
            let item = note.object as? AVPlayerItem
            MainActor.assumeIsolated {
                if let self, item === self.player.currentItem { self.fail("This chapter's audio couldn't be played.") }
            }
        }
        let remote = MPRemoteCommandCenter.shared()
        func on(_ command: MPRemoteCommand, _ action: @escaping @MainActor (Narrator) -> Void) {
            command.addTarget { [weak self] _ in
                Task { @MainActor in if let self { action(self) } }
                return .success
            }
        }
        on(remote.playCommand) { $0.run(true) }
        on(remote.pauseCommand) { $0.run(false) }
        on(remote.togglePlayPauseCommand) { $0.toggle() }
        on(remote.nextTrackCommand) { $0.skip(1) }
        on(remote.previousTrackCommand) { $0.skip(-1) }
        return player
    }

    private func start(_ audio: ChapterAudio, _ file: URL, at: Double, paused: Bool) {
        let item = AVPlayerItem(url: file)
        item.audioTimePitchAlgorithm = .timeDomain  // made for speech
        current = audio
        length = audio.seconds
        player.replaceCurrentItem(with: item)
        seek(at)
        run(!paused)
    }

    private func run(_ play: Bool) {
        guard current != nil else { return }
        state = play ? .playing : .paused
        player.rate = play ? Float(speed) : 0
        showInControlCenter()
    }

    private func move(_ to: Double, in audio: ChapterAudio) {
        time = to
        let now = audio.verse(at: to)
        if now != verse { verse = now }  // pages redraw when this is set
    }

    private func fail(_ what: String) {
        halt()
        (state, problem, length) = (.failed, what, 0)
    }

    private func halt() {
        loading?.cancel()
        loading = nil
        guard current != nil else { return }
        current = nil
        player.replaceCurrentItem(with: nil)
        showInControlCenter()
    }

    private func showInControlCenter() {
        let center = MPNowPlayingInfoCenter.default()
        guard current != nil, let chapter else {
            center.nowPlayingInfo = nil
            center.playbackState = .stopped
            return
        }
        center.nowPlayingInfo = [
            MPMediaItemPropertyTitle: bible.label(chapter),
            MPMediaItemPropertyArtist: "King James Bible",
            MPMediaItemPropertyPlaybackDuration: length,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: time,
            MPNowPlayingInfoPropertyPlaybackRate: state == .playing ? speed : 0,
        ]
        center.playbackState = state == .playing ? .playing : .paused
    }
}
