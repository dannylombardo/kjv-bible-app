import AppKit
import KJVCore

/// Opens each screen in turn and takes its picture, for checking builds on a machine nobody is sitting at.
/// Runs only when KJV_TOUR names a folder. With KJV_MODEL as well, it asks the downloaded model a question.
@MainActor
enum ScreenTour {
    private static var begun = false

    static func begin(_ window: WindowModel) {
        guard !begun, let path = ProcessInfo.processInfo.environment["KJV_TOUR"] else { return }
        begun = true
        Task { await run(window, URL(fileURLWithPath: path, isDirectory: true)) }
    }

    private static func run(_ w: WindowModel, _ folder: URL) async {
        let app = w.app
        try? await Task.sleep(for: .seconds(2))
        NSApp.activate(ignoringOtherApps: true)
        guard let main = NSApp.windows.first(where: { $0.isVisible && $0.styleMask.contains(.titled) }) else { fail("No window opened") }
        main.setContentSize(NSSize(width: 1300, height: 820))

        func shot(_ name: String, wait: Double = 1.2, _ window: NSWindow? = nil) async {
            try? await Task.sleep(for: .seconds(wait))
            let target = window ?? main
            let file = folder.appending(path: "\(name).png")
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/usr/sbin/screencapture")
            p.arguments = ["-x", "-o", "-l", "\(target.windowNumber)", file.path(percentEncoded: false)]
            try? p.run()
            while p.isRunning { try? await Task.sleep(for: .milliseconds(50)) }
            if !FileManager.default.fileExists(atPath: file.path(percentEncoded: false)), let view = target.contentView?.superview,
               let image = view.bitmapImageRepForCachingDisplay(in: view.bounds) {
                view.cacheDisplay(in: view.bounds, to: image)
                try? image.representation(using: .png, properties: [:])?.write(to: file)
            }
            print("TOUR \(name)")
        }

        await shot("01-today")
        app.highlight([43003016, 43003017], 0)
        app.highlight([43003003], 1)
        app.setBookmarks([43003016, 19023000, 45008028], on: true)
        var note = app.newNote(on: [43003016])
        note.title = "The gift of God"
        note.body = "Compare Romans 6:23."
        app.save(note)
        w.go(.read(43003000))
        await shot("02-reader")
        expect(main.frame.width < 1350, "The window keeps its size")
        w.selection = [43003016]
        w.strong = "G0025"
        w.stepVerse(1)
        w.stepVerse(-1)
        w.strong = "G0025"
        await shot("03-verse")
        w.inspect(.original)
        await shot("04-original")
        await listening(w, picture: { await shot("04-voices", wait: 0.1, $0) }) { await shot("04-listening", wait: 0.1) }
        w.go(.read(1001001))
        await shot("05-hebrew")
        w.inspect(.references)
        app.style.layout = .paragraphs
        app.style.font = "IM FELL English"
        app.style.strongs = true
        await shot("06-paragraphs-strongs")
        w.inspect(.versions)
        app.style = ReaderStyle()
        app.style.appearance = .dark
        w.go(.read(19023001))
        await shot("07-dark")
        w.go(.timeline(app.bible.events(in: 2014000).first?.id))
        await shot("08-timeline-dark")
        app.style.appearance = .system
        await shot("09-timeline")
        w.go(.search("\"son of man\" glory"))
        await shot("10-search", wait: 2)
        w.go(.concordance("charity"))
        await shot("11-concordance", wait: 2)
        w.go(.strongs("G0026"))
        await shot("12-strongs", wait: 2)
        w.go(.dictionary("charity"))
        await shot("13-dictionary", wait: 2)
        w.go(.compare(ChapterRef(44, 8)))
        w.selection = [44008036]
        await shot("14-compare", wait: 2)
        w.go(.defense("blood"))
        await shot("15-defense")
        w.go(.changes(""))
        await shot("16-changes")
        w.go(.atlas(passage: nil, place: nil))
        await shot("17-atlas", wait: 6)
        w.go(.atlas(passage: 43004000, place: app.bible.places(in: 43004000).first?.id))
        await shot("18-places", wait: 5)
        w.stop = 3
        w.go(.journeys(4))
        await shot("19-journey", wait: 6)
        w.go(.bookmarks)
        await shot("20-bookmarks")
        w.go(.notes(note.id))
        await shot("21-notes")
        w.go(.plans(nil))
        await shot("22-plans")
        var plan = app.startPlan(.year)
        plan.start -= 5
        plan.done = [0, 1, 2]
        app.save(plan)
        w.go(.plans(plan.id))
        await shot("23-plan")
        w.go(.ask(verse: nil))
        await shot("24-ask")
        w.go(.read(40005003))
        w.showPassagePicker = true
        await shot("25-passage")
        if let popover = NSApp.windows.first(where: { $0.isVisible && $0 !== main && $0.className.contains("Popover") }) { await shot("26-passage-picker", wait: 0.3, popover) }
        w.showPassagePicker = false
        try? await Task.sleep(for: .seconds(1))
        if let item = NSApp.mainMenu?.items.first?.submenu?.items.first(where: { $0.keyEquivalent == "," }), let action = item.action {
            NSApp.sendAction(action, to: item.target, from: item)
            try? await Task.sleep(for: .seconds(1))
            if let settings = NSApp.windows.first(where: { $0.isVisible && $0 !== main && $0.styleMask.contains(.titled) }) { await shot("27-settings", wait: 0.5, settings); settings.close() }
        }
        main.setContentSize(NSSize(width: 900, height: 600))
        await shot("28-small")
        checks(w)
        if ProcessInfo.processInfo.environment["KJV_MODEL"] != nil { await model(w, shot: { await shot("29-answer") }) }
        print("TOUR done")
        exit(0)
    }

    private static func expect(_ ok: Bool, _ what: String) { if !ok { fail(what) } }

    /// Listen offers the voices to download. One is a silent John 3 with a verse every 8 seconds, put where its download
    /// would be; with KJV_VOICE, another is really downloaded.
    private static func listening(_ w: WindowModel, picture: (NSWindow) async -> Void, shot: () async -> Void) async {
        let n = w.app.narrator
        w.go(.read(43003000))
        try? await Task.sleep(for: .seconds(1))
        n.play(ChapterRef(43, 3))
        try? await Task.sleep(for: .seconds(1.5))
        expect(n.state == .failed && n.choosing, "Listen asks for a voice first (\(n.state))")
        if let panel = NSApp.windows.first(where: { $0.isVisible && $0.className.contains("Popover") }) { await picture(panel) } else { fail("The voices don't show") }
        if ProcessInfo.processInfo.environment["KJV_VOICE"] != nil {
            n.download(.george)
            while n.downloads[.george] != nil { try? await Task.sleep(for: .milliseconds(500)) }
            expect(n.voice == .george && n.state == .off, "George is downloaded (\(n.downloadProblems[.george] ?? ""))")
            n.play(ChapterRef(43, 3), verse: 16)
            try? await Task.sleep(for: .seconds(4))
            expect(n.state == .playing && n.verse >= 16, "George reads John 3:16 (\(n.state), \(n.time), \(n.problem))")
            print("TOUR George was downloaded and read")
            n.delete(.george)
        }
        if let drop = ProcessInfo.processInfo.environment["KJV_DROP"], let url = URL(string: drop) {
            let file = w.app.folder.appending(path: "drop.bin")
            let problem = await withCheckedContinuation { (done: CheckedContinuation<Error?, Never>) in
                _ = Download(url, to: file) { _ in } onDone: { done.resume(returning: $0) }
            }
            let size = (try? Data(contentsOf: file).count) ?? 0
            expect(problem == nil && size == 24_000_000, "A dropped download carries on (\(size) bytes, \(problem?.localizedDescription ?? ""))")
            try? FileManager.default.removeItem(at: file)
            print("TOUR A dropped download carried on")
        }
        n.choosing = false
        n.stop()
        let folder = w.app.folder.appending(path: "Voices/heart", directoryHint: .isDirectory)
        let verses = (0..<36).map { String($0 * 8 + 2) }.joined(separator: ",")
        let list = #"{"chapters":{"43-3":{"seconds":298,"verses":[\#(verses)]}}}"#
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        if let silence = Bundle.main.url(forResource: "silence", withExtension: "caf") {
            try? FileManager.default.copyItem(at: silence, to: folder.appending(path: "43-003.caf"))
        }
        try? Data(list.utf8).write(to: folder.appending(path: "index.json"))
        n.lookAgain()
        w.go(.read(43003000))
        try? await Task.sleep(for: .seconds(1))  // the page settles at the top first, so that the picture shows it following
        n.setSpeed(1.5)
        n.play(ChapterRef(43, 3), verse: 16)
        try? await Task.sleep(for: .seconds(3))
        expect(n.state == .playing && n.verse == 16 && n.time > 122.5, "Verse 16 is read aloud (\(n.state), \(n.time), \(n.problem))")
        await shot()
        n.setSpeed(1)
        n.stop()
    }

    /// The parts pictures can't show.
    private static func checks(_ w: WindowModel) {
        let app = w.app
        w.searchText = "1 cor 13:4"
        w.submitSearch()
        expect(w.route == .read(46013004) && w.selection == [46013004], "A typed reference opens its verse")
        w.turnPage(1)
        expect(w.chapter == ChapterRef(46, 14), "Next chapter")
        w.goBack()
        expect(w.route == .read(46013004), "Back")
        let undo = UndoManager()
        undo.groupsByEvent = false
        undo.beginUndoGrouping()
        app.highlight([46013004], 2, undo: undo)
        undo.endUndoGrouping()
        expect(app.highlightColors[46013004] == 2, "Highlight")
        undo.undo()
        expect(app.highlightColors[46013004] == nil, "Undo highlight")
        expect(Route(url: URL(string: "kjvbible://read/43003016")!, bible: app.bible) == .read(43003016), "Links")
        for f in ReaderFont.bundled {
            let font = ReaderFont.font(family: f.family, size: 18, weight: 400, italic: false)
            print("FONT \(f.family): \(font.fontName)")
            expect(f.family == ReaderFont.newYork || !font.fontName.hasPrefix("."), "\(f.family) is in the app")
        }
        print("TOUR checks passed")
    }

    private static func model(_ w: WindowModel, shot: () async -> Void) async {
        let a = w.app.assistant
        a.startDownload(.standard)
        while a.downloading != nil { try? await Task.sleep(for: .seconds(1)) }
        guard a.installed.contains(.standard) else { fail("Model download: \(a.downloadProblem ?? "?")") }
        w.go(.ask(verse: 43003016))
        let began = Date()
        a.ask("What does this verse mean?", about: 43003016)
        while a.isAnswering && Date().timeIntervalSince(began) < 420 { try? await Task.sleep(for: .seconds(1)) }
        print("ANSWER after \(Int(Date().timeIntervalSince(began)))s: \(a.exchanges.last?.answer ?? "") \(a.exchanges.last?.problem ?? "")")
        await shot()
    }

    private static func fail(_ message: String) -> Never {
        print("TOUR FAILED: \(message)")
        exit(1)
    }
}
