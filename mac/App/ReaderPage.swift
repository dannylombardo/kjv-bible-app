import AppKit
import KJVCore
import SwiftUI

extension NSAttributedString.Key {
    /// The verse id a character belongs to.
    static let verse = NSAttributedString.Key("app.kjvbible.verse")
    /// The first Strong's number behind a word.
    static let strong = NSAttributedString.Key("app.kjvbible.strong")
}

/// A chapter set as one piece of text, so that it selects, searches, prints and is read aloud like any Mac text.
struct ChapterText {
    let text: NSAttributedString
    /// Where each verse is, by verse id.
    let ranges: [Int: NSRange]
    /// The chapter number, drawn large beside the first lines.
    let dropCap: NSAttributedString?

    @MainActor
    static func build(_ app: AppModel, _ c: ChapterRef, style: ReaderStyle, plain: Bool = false) -> ChapterText {
        let bible = app.bible
        let ink = plain ? NSColor.black : style.inkColor
        let accent = plain ? NSColor.black : style.accentColor
        let quiet = ink.withAlphaComponent(0.6)
        let out = NSMutableAttributedString()

        func paragraph(_ align: NSTextAlignment, before: Double = 0, after: Double = 0, tabs: [NSTextTab] = []) -> NSMutableParagraphStyle {
            let p = NSMutableParagraphStyle()
            p.baseWritingDirection = .leftToRight  // or a line that opens with a Hebrew letter, as in Psalm 119, runs right to left
            p.alignment = align
            p.paragraphSpacingBefore = before
            p.paragraphSpacing = after
            p.tabStops = tabs
            return p
        }

        // Title, and links to what else happens in this chapter.
        let title = style.dropCap ? (c.book == 19 ? "Psalms" : bible.book(c.book)?.name ?? "") : bible.label(c)
        out.append(NSAttributedString(string: title + "\n", attributes: [
            .font: style.nsFont(size: style.fontSize * 1.9, weight: max(style.weight, 500)), .foregroundColor: ink,
            .paragraphStyle: paragraph(.center, after: 6),
        ]))
        if !plain {
            var links: [(String, URL)] = []
            let whole = verseID(c.book, c.chapter, 0)
            let places = bible.places(in: whole).count
            if places > 0 { links.append((places == 1 ? "1 place" : "\(places) places", Route.url("places", whole))) }
            if let item = bible.timelineItem(for: whole) { links.append((item.kind == .book ? "Timeline" : item.span, Route.url("timeline", item.id))) }
            for j in bible.journeys(in: c).prefix(2) { links.append((j.name, Route.url("journey", j.id))) }
            let small = NSFont.systemFont(ofSize: 12)
            let line = NSMutableAttributedString()
            for (i, link) in links.enumerated() {
                if i > 0 { line.append(NSAttributedString(string: "   ·   ", attributes: [.font: small, .foregroundColor: quiet])) }
                line.append(NSAttributedString(string: link.0, attributes: [.font: small, .foregroundColor: accent, .link: link.1]))
            }
            line.append(NSAttributedString(string: "\n", attributes: [.font: small]))
            line.addAttribute(.paragraphStyle, value: paragraph(.center, after: 26), range: NSRange(location: 0, length: line.length))
            out.append(line)
        }

        // The verses.
        let body = paragraph(style.justify ? .justified : .natural, after: style.layout == .verses ? style.verseSpacing : 0)
        body.lineHeightMultiple = style.lineHeight / 1.25
        if style.hyphenate { body.hyphenationFactor = 0.9 }
        let roman = style.nsFont(), italic = style.nsFont(italic: true)
        let numberFont = NSFont.monospacedDigitSystemFont(ofSize: max(9, style.fontSize * 0.6), weight: .semibold)
        let strongFont = NSFont.systemFont(ofSize: max(8, style.fontSize * 0.5), weight: .medium)
        let base: [NSAttributedString.Key: Any] = [.font: roman, .foregroundColor: ink, .paragraphStyle: body, .kern: style.letterSpacing]
        let markup = bible.markup(c)
        let verses = bible.chapter(c)
        var ranges: [Int: NSRange] = [:]

        for (i, verse) in verses.enumerated() {
            let from = out.length
            var attributes = base
            attributes[.verse] = verse.id
            if style.verseNumbers && !(i == 0 && style.dropCap) {
                var a = attributes
                a[.font] = numberFont
                a[.foregroundColor] = accent
                a[.baselineOffset] = style.fontSize * 0.28
                out.append(NSAttributedString(string: "\(verse.verse)\u{2005}", attributes: a))
            }
            if let tokens = markup[verse.verse] {
                for (n, t) in tokens.enumerated() {
                    var a = attributes
                    if t.italic && style.italics { a[.font] = italic }
                    if t.red && style.redLetters && !plain { a[.foregroundColor] = ReaderStyle.redInk }
                    if let s = t.strongs.first { a[.strong] = s }
                    out.append(NSAttributedString(string: t.word, attributes: a))
                    if style.strongs && !t.strongs.isEmpty {
                        var s = a
                        s[.font] = strongFont
                        s[.foregroundColor] = accent
                        s[.baselineOffset] = style.fontSize * 0.34
                        out.append(NSAttributedString(string: "\u{200A}" + t.strongs.map(strongLabel).joined(separator: " "), attributes: s))
                    }
                    if n < tokens.count - 1 {
                        // Slanted letters lean into the space after them.
                        var space = attributes
                        if t.italic && style.italics { space[.kern] = style.letterSpacing + style.fontSize * 0.07 }
                        out.append(NSAttributedString(string: " ", attributes: space))
                    }
                }
            } else {
                out.append(NSAttributedString(string: verse.text, attributes: attributes))
            }
            if !plain {
                func symbol(_ name: String, _ label: String, _ link: URL?) {
                    guard let image = NSImage(systemSymbolName: name, accessibilityDescription: label)?
                        .withSymbolConfiguration(.init(pointSize: style.fontSize * 0.62, weight: .medium).applying(.init(paletteColors: [accent]))) else { return }
                    let attachment = NSTextAttachment()
                    attachment.image = image
                    let piece = NSMutableAttributedString(string: "\u{2009}", attributes: attributes)
                    piece.append(NSAttributedString(attachment: attachment))
                    piece.addAttributes(attributes, range: NSRange(location: 0, length: piece.length))
                    if let link { piece.addAttribute(.link, value: link, range: NSRange(location: 1, length: 1)) }
                    out.append(piece)
                }
                if app.bookmarkedVerses.contains(verse.id) { symbol("bookmark.fill", "Bookmarked", nil) }
                for note in app.notes where !note.isGeneral && max(note.verse, note.verseEnd) == verse.id {
                    symbol("note.text", "Note", Route.url("note", note.id))
                }
            }
            ranges[verse.id] = NSRange(location: from, length: out.length - from)
            let last = i == verses.count - 1
            out.append(NSAttributedString(string: style.layout == .verses || last ? "\n" : " ", attributes: attributes))
        }

        // On to the next chapter.
        if !plain {
            let foot = NSMutableAttributedString()
            let font = NSFont.systemFont(ofSize: 13)
            if let p = bible.chapter(c, offset: -1) {
                foot.append(NSAttributedString(string: "‹ \(bible.label(p))", attributes: [.link: Route.url("read", verseID(p.book, p.chapter, 0))]))
            }
            if let n = bible.chapter(c, offset: 1) {
                foot.append(NSAttributedString(string: foot.length > 0 ? "      " : ""))
                foot.append(NSAttributedString(string: "\(bible.label(n)) ›", attributes: [.link: Route.url("read", verseID(n.book, n.chapter, 0))]))
            }
            foot.addAttributes([.font: font, .foregroundColor: accent, .paragraphStyle: paragraph(.center, before: 28)],
                               range: NSRange(location: 0, length: foot.length))
            out.append(foot)
        }
        let cap = style.dropCap ? NSAttributedString(string: "\(c.chapter)", attributes: [
            .font: style.nsFont(size: style.fontSize * style.lineHeight * 1.95, weight: 500), .foregroundColor: accent,
        ]) : nil
        return ChapterText(text: out, ranges: ranges, dropCap: cap)
    }
}

/// Draws highlights and the selected verses behind the words.
private final class PageLayoutManager: NSLayoutManager {
    var ranges: [Int: NSRange] = [:]
    var highlights: [Int: Int] = [:]
    var selected: [Int] = []
    var word: NSRange?
    /// The verse being read aloud.
    var reading: Int?
    var accent = NSColor.controlAccentColor

    override func drawBackground(forGlyphRange glyphs: NSRange, at origin: NSPoint) {
        let visible = characterRange(forGlyphRange: glyphs, actualGlyphRange: nil)
        if let reading, !selected.contains(reading) { fill(reading, accent.withAlphaComponent(0.09), visible, origin, inset: -3) }
        for id in selected { fill(id, accent.withAlphaComponent(0.13), visible, origin, inset: -3) }
        for (id, color) in highlights { fill(id, Highlight.wash(color), visible, origin, inset: 0) }
        if let word { fill(word, accent.withAlphaComponent(0.3), origin, inset: 0) }
        super.drawBackground(forGlyphRange: glyphs, at: origin)
    }

    private func fill(_ id: Int, _ color: NSColor, _ visible: NSRange, _ origin: NSPoint, inset: CGFloat) {
        guard let r = ranges[id], NSIntersectionRange(r, visible).length > 0 else { return }
        fill(r, color, origin, inset: inset)
    }

    private func fill(_ range: NSRange, _ color: NSColor, _ origin: NSPoint, inset: CGFloat) {
        guard let container = textContainers.first, let storage = textStorage, NSMaxRange(range) <= storage.length else { return }
        let font = storage.attribute(.font, at: NSMaxRange(range) - 1, effectiveRange: nil) as? NSFont ?? .systemFont(ofSize: 13)
        let glyphs = glyphRange(forCharacterRange: range, actualCharacterRange: nil)
        let path = NSBezierPath()
        enumerateLineFragments(forGlyphRange: glyphs) { _, _, _, line, _ in
            let part = NSIntersectionRange(line, glyphs)
            var box = self.boundingRect(forGlyphRange: part, in: container)
            // Line spacing sits above the letters. Hug the letters instead.
            let baseline = self.lineFragmentRect(forGlyphAt: part.location, effectiveRange: nil).minY + self.location(forGlyphAt: part.location).y
            box.origin.y = baseline - font.ascender
            box.size.height = font.ascender - font.descender
            box = box.insetBy(dx: -3, dy: inset - 1).offsetBy(dx: origin.x, dy: origin.y)
            path.append(NSBezierPath(roundedRect: box, xRadius: 4, yRadius: 4))
        }
        color.setFill()
        path.fill()
    }
}

/// The page itself.
final class ReaderPage: NSTextView {
    /// Room at the ends of lines for the round corners of highlights.
    private static let edge: CGFloat = 6
    private let manager: PageLayoutManager
    private(set) var chapter: ChapterText?
    var columnWidth: CGFloat = 680 { didSet { if columnWidth != oldValue { center(frame.width) } } }

    /// A verse, the Strong's number of the word clicked, and whether to add to the selection.
    var onVerse: (Int, String?, _ add: Bool) -> Void = { _, _, _ in }
    var onVerses: ([Int]) -> Void = { _ in }
    var onTurn: (Int) -> Void = { _ in }
    var onLink: (URL) -> Void = { _ in }
    var onMenu: (_ verse: Int, _ word: String?, _ strong: String?) -> NSMenu? = { _, _, _ in nil }
    /// Copy, when no words are selected.
    var onCopyVerses: () -> Void = {}
    private var followedLink = false

    static func scrollable() -> (NSScrollView, ReaderPage) {
        let storage = NSTextStorage()
        let manager = PageLayoutManager()
        storage.addLayoutManager(manager)
        let container = NSTextContainer(size: NSSize(width: 0, height: CGFloat.greatestFiniteMagnitude))
        container.widthTracksTextView = true
        container.lineFragmentPadding = Self.edge
        manager.addTextContainer(container)
        let page = ReaderPage(container, manager, storage)
        let scroll = ChapterScrollView()
        scroll.verticalScroller = ChapterScroller()
        scroll.hasVerticalScroller = true
        scroll.autohidesScrollers = false
        scroll.scrollerStyle = .legacy
        scroll.documentView = page
        scroll.drawsBackground = true
        return (scroll, page)
    }

    // The storage has to outlive the layout manager, which doesn't keep it.
    private let storage: NSTextStorage

    private init(_ container: NSTextContainer, _ manager: PageLayoutManager, _ storage: NSTextStorage) {
        self.manager = manager
        self.storage = storage
        super.init(frame: .zero, textContainer: container)
        isEditable = false
        isSelectable = true
        isRichText = true
        drawsBackground = false
        isVerticallyResizable = true
        isHorizontallyResizable = false
        autoresizingMask = [.width]
        maxSize = NSSize(width: CGFloat.greatestFiniteMagnitude, height: CGFloat.greatestFiniteMagnitude)
        usesFindBar = true
        isIncrementalSearchingEnabled = true
        linkTextAttributes = [.cursor: NSCursor.pointingHand]
        setAccessibilityLabel("Chapter")
    }

    required init?(coder: NSCoder) { fatalError("Not made from a nib") }

    func show(_ chapter: ChapterText, accent: NSColor) {
        self.chapter = chapter
        manager.ranges = chapter.ranges
        manager.word = nil
        manager.accent = accent
        textContainer?.exclusionPaths = []
        storage.setAttributedString(chapter.text)
        placeDropCap()
        needsDisplay = true
    }

    func mark(highlights: [Int: Int], selected: [Int], strong: String?, reading: Int?) {
        manager.highlights = highlights.filter { manager.ranges[$0.key] != nil }
        manager.selected = selected
        manager.reading = reading
        if strong == nil { manager.word = nil }
        needsDisplay = true
    }

    // MARK: Column and drop cap

    private func center(_ width: CGFloat) {
        let side = max(28, ((width - columnWidth) / 2).rounded())
        if textContainerInset.width != side { textContainerInset = NSSize(width: side, height: 40) }
    }

    override func setFrameSize(_ size: NSSize) {
        let old = frame.width
        center(size.width)
        super.setFrameSize(size)
        if old != size.width { placeDropCap() }
    }

    private var capBox = NSRect.zero

    /// Keeps the first two lines clear of the big chapter number.
    private func placeDropCap() {
        guard let chapter, let cap = chapter.dropCap, let container = textContainer,
              let first = chapter.ranges.values.min(by: { $0.location < $1.location }) else {
            capBox = .zero
            return
        }
        // The first verse starts at the same height whether or not the space is reserved.
        let glyph = manager.glyphIndexForCharacter(at: first.location)
        let line = manager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: nil)
        let box = NSRect(x: 0, y: line.minY, width: ceil(cap.size().width) + 10, height: line.height * 1.6)
        if box != capBox || container.exclusionPaths.isEmpty {
            capBox = box
            container.exclusionPaths = [NSBezierPath(rect: box)]
        }
    }

    override func draw(_ dirty: NSRect) {
        super.draw(dirty)
        guard let cap = chapter?.dropCap, let range = chapter?.ranges.values.min(by: { $0.location < $1.location }), capBox.width > 0,
              let font = cap.attribute(.font, at: 0, effectiveRange: nil) as? NSFont else { return }
        // Sit the number on the baseline of the second line.
        let glyph = manager.glyphIndexForCharacter(at: range.location)
        var line = NSRange()
        let one = manager.lineFragmentRect(forGlyphAt: glyph, effectiveRange: &line)
        var baseline = one.minY + manager.location(forGlyphAt: glyph).y
        if NSMaxRange(line) < manager.numberOfGlyphs {
            let next = manager.lineFragmentRect(forGlyphAt: NSMaxRange(line), effectiveRange: nil)
            baseline = next.minY + manager.location(forGlyphAt: NSMaxRange(line)).y
        }
        let origin = textContainerOrigin
        cap.draw(at: NSPoint(x: origin.x + Self.edge, y: origin.y + baseline - font.ascender))
    }

    // MARK: Scrolling

    /// The top of the page, below the toolbar that the page slides under.
    private var top: CGFloat { -(enclosingScrollView?.contentInsets.top ?? 0) }

    /// Keeps the verse being read in view, unless the reader has scrolled away from the one before it.
    func follow(_ id: Int, after before: Int?) {
        if let before, let old = box(of: before), let scroll = enclosingScrollView, !old.intersects(scroll.documentVisibleRect) { return }
        scroll(toVerse: id, animated: true)
    }

    /// Where a verse is on the page.
    private func box(of id: Int) -> NSRect? {
        guard let container = textContainer, let range = chapter?.ranges[id] else { return nil }
        let glyphs = manager.glyphRange(forCharacterRange: range, actualCharacterRange: nil)
        return manager.boundingRect(forGlyphRange: glyphs, in: container).offsetBy(dx: 0, dy: textContainerOrigin.y)
    }

    func scroll(toVerse id: Int?, animated: Bool) {
        guard let scroll = enclosingScrollView, let container = textContainer else { return }
        manager.ensureLayout(for: container)
        var y = top
        if let id, let box = box(of: id) {
            let visible = scroll.documentVisibleRect
            // Leave the page still when the verse is already in view.
            if animated && box.minY > visible.minY + 20 && box.maxY < visible.maxY - 20 { return }
            y = box.minY - visible.height * 0.28
        }
        y = min(max(top, y), max(top, frame.height - scroll.contentView.bounds.height))
        if animated {
            NSAnimationContext.runAnimationGroup { context in
                context.duration = 0.3
                scroll.contentView.animator().setBoundsOrigin(NSPoint(x: 0, y: y))
            }
        } else {
            scroll.contentView.scroll(to: NSPoint(x: 0, y: y))
        }
        scroll.reflectScrolledClipView(scroll.contentView)
    }

    // MARK: Mouse

    private func character(at event: NSEvent) -> Int? {
        guard let container = textContainer, storage.length > 0 else { return nil }
        let p = convert(event.locationInWindow, from: nil)
        let q = NSPoint(x: p.x - textContainerOrigin.x, y: p.y - textContainerOrigin.y)
        let glyph = manager.glyphIndex(for: q, in: container)
        guard manager.lineFragmentUsedRect(forGlyphAt: glyph, effectiveRange: nil).insetBy(dx: -6, dy: -2).contains(q) else { return nil }
        return manager.characterIndexForGlyph(at: glyph)
    }

    private func verse(at i: Int) -> Int? { storage.attribute(.verse, at: i, effectiveRange: nil) as? Int }
    private func strong(at i: Int, _ range: UnsafeMutablePointer<NSRange>? = nil) -> String? {
        storage.attribute(.strong, at: i, longestEffectiveRange: range, in: NSRange(location: 0, length: storage.length)) as? String
    }

    override func mouseDown(with event: NSEvent) {
        let add = !event.modifierFlags.isDisjoint(with: [.command, .shift])
        if add && selectedRange().length == 0, let i = character(at: event), let id = verse(at: i) {
            return onVerse(id, nil, true)
        }
        followedLink = false
        super.mouseDown(with: event) // Returns when the button comes up.
        if followedLink { return }
        let chosen = selectedRange()
        if chosen.length > 0 {
            let verses = (chapter?.ranges ?? [:]).filter { NSIntersectionRange($0.value, chosen).length > 0 }.keys.sorted()
            if event.clickCount == 1 && !verses.isEmpty { onVerses(verses) }
        } else if let i = character(at: event), let id = verse(at: i) {
            var range = NSRange()
            let s = strong(at: i, &range)
            manager.word = s == nil ? nil : range
            onVerse(id, s, false)
        } else {
            onVerses([])
        }
    }

    override func clicked(onLink link: Any, at index: Int) {
        followedLink = true
        if let url = link as? URL { onLink(url) }
    }

    override func menu(for event: NSEvent) -> NSMenu? {
        guard let i = character(at: event), let id = verse(at: i) else { return nil }
        let word = selectionRange(forProposedRange: NSRange(location: i, length: 0), granularity: .selectByWord)
        let text = (storage.string as NSString).substring(with: word)
        return onMenu(id, text.contains(where: \.isLetter) ? text : nil, strong(at: i))
    }

    // MARK: Keyboard and trackpad

    override func keyDown(with event: NSEvent) {
        guard event.modifierFlags.isDisjoint(with: [.command, .option, .control, .shift]) else { return super.keyDown(with: event) }
        switch event.specialKey {
        case .leftArrow: onTurn(-1)
        case .rightArrow: onTurn(1)
        case .upArrow: nudge(-60)
        case .downArrow: nudge(60)
        default: super.keyDown(with: event)
        }
    }

    private func nudge(_ dy: CGFloat) {
        guard let clip = enclosingScrollView?.contentView else { return }
        let y = min(max(top, clip.bounds.minY + dy), max(top, frame.height - clip.bounds.height))
        clip.scroll(to: NSPoint(x: 0, y: y))
        enclosingScrollView?.reflectScrolledClipView(clip)
    }

    override func wantsScrollEventsForSwipeTracking(on axis: NSEvent.GestureAxis) -> Bool { axis == .horizontal }

    override func scrollWheel(with event: NSEvent) {
        // Two fingers sideways turn the page, as in Books and Preview.
        guard event.phase == .began, abs(event.scrollingDeltaX) > abs(event.scrollingDeltaY) * 1.5, NSEvent.isSwipeTrackingFromScrollEventsEnabled else {
            return super.scrollWheel(with: event)
        }
        event.trackSwipeEvent(options: [.lockDirection, .clampGestureAmount], dampenAmountThresholdMin: -1, max: 1) { [weak self] amount, phase, _, _ in
            if phase == .ended && abs(amount) > 0.4 { self?.onTurn(amount > 0 ? -1 : 1) }
        }
    }

    /// Copies the words without the bookmark and note symbols.
    override func copy(_ sender: Any?) {
        let range = selectedRange()
        guard range.length > 0 else {
            return onCopyVerses()
        }
        let text = (storage.string as NSString).substring(with: range)
            .replacingOccurrences(of: "\u{2009}\u{FFFC}", with: "").replacingOccurrences(of: "\u{2005}", with: " ")
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(text, forType: .string)
    }

    override func validateUserInterfaceItem(_ item: NSValidatedUserInterfaceItem) -> Bool {
        if item.action == #selector(NSText.copy(_:)) { return selectedRange().length > 0 || !manager.selected.isEmpty }
        return super.validateUserInterfaceItem(item)
    }

    // MARK: Printing

    /// Prints the chapter in black, set for paper.
    @MainActor
    static func print(_ app: AppModel, _ c: ChapterRef, in window: NSWindow?) {
        var style = app.style
        style.fontSize = 11
        style.dropCap = false
        style.strongs = false
        let info = NSPrintInfo.shared.copy() as! NSPrintInfo
        info.isVerticallyCentered = false
        info.horizontalPagination = .fit
        let width = info.paperSize.width - info.leftMargin - info.rightMargin
        let view = NSTextView(frame: NSRect(x: 0, y: 0, width: width, height: 100))
        view.appearance = NSAppearance(named: .aqua)
        view.textStorage?.setAttributedString(ChapterText.build(app, c, style: style, plain: true).text)
        view.sizeToFit()
        let job = NSPrintOperation(view: view, printInfo: info)
        job.jobTitle = "\(app.bible.label(c)) (KJV)"
        if let window { job.runModal(for: window, delegate: nil, didRun: nil, contextInfo: nil) } else { job.run() }
    }
}

/// A menu item that runs a closure.
final class ActionItem: NSMenuItem {
    private let run: () -> Void
    init(_ title: String, symbol: String? = nil, _ run: @escaping () -> Void) {
        self.run = run
        super.init(title: title, action: #selector(fire), keyEquivalent: "")
        target = self
        if let symbol { image = NSImage(systemSymbolName: symbol, accessibilityDescription: nil) }
    }
    required init(coder: NSCoder) { fatalError("Not made from a nib") }
    @objc private func fire() { run() }
}

// MARK: - Scroll bar

/// Keeps the scroll bar in view even when the Mac hides scroll bars, because its length tells how long the chapter is.
private final class ChapterScrollView: NSScrollView {
    // AppKit sets this again whenever the system setting changes.
    override var scrollerStyle: NSScroller.Style {
        get { super.scrollerStyle }
        set { super.scrollerStyle = .legacy }
    }
}

/// A plain handle on the color of the page. It fills the bar when the whole chapter fits in the window.
private final class ChapterScroller: NSScroller {
    override func draw(_ dirtyRect: NSRect) {
        (enclosingScrollView?.backgroundColor ?? .textBackgroundColor).setFill()
        bounds.fill()
        let fits = !isEnabled || knobProportion >= 1
        let handle = rect(for: fits ? .knobSlot : .knob)
        let width: CGFloat = 7
        let box = NSRect(x: bounds.midX - width / 2, y: handle.minY + 2, width: width, height: max(width, handle.height - 4))
        NSColor.labelColor.withAlphaComponent(0.35).setFill()
        NSBezierPath(roundedRect: box, xRadius: width / 2, yRadius: width / 2).fill()
    }
}
