import AppKit
import KJVCore
import SwiftUI

extension NSColor {
    convenience init(rgb: Int) {
        self.init(srgbRed: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255, blue: CGFloat(rgb & 0xFF) / 255, alpha: 1)
    }

    /// One color for light windows and another for dark ones.
    static func pair(_ light: NSColor, _ dark: NSColor) -> NSColor {
        NSColor(name: nil) { $0.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua ? dark : light }
    }
}

extension Color {
    /// "#RRGGBB", as the database stores journey colors.
    init(hex: String) { self.init(nsColor: NSColor(rgb: Int(hex.dropFirst(), radix: 16) ?? 0x888888)) }
}

/// The colors of the page you read from. The rest of the window uses the system's own colors.
struct Palette: Identifiable {
    let key: String
    let name: String
    let page: (light: Int, dark: Int)
    let ink: (light: Int, dark: Int)
    let accent: (light: Int, dark: Int)
    var id: String { key }

    init(_ key: String, _ name: String, page: (Int, Int), ink: (Int, Int), accent: (Int, Int)) {
        self.key = key; self.name = name; self.page = page; self.ink = ink; self.accent = accent
    }

    static let all = [
        Palette("parchment", "Parchment", page: (0xFBF5EC, 0x17130F), ink: (0x2B2118, 0xEDE1CF), accent: (0x8A5A1F, 0xE3B66F)),
        Palette("sepia", "Sepia", page: (0xF4E9D8, 0x1E1813), ink: (0x3B2A1E, 0xE6D6C1), accent: (0x7B4B2A, 0xE0A981)),
        Palette("paper", "Paper", page: (0xFFFFFF, 0x121316), ink: (0x1B1B1F, 0xE4E1E6), accent: (0x3F51B5, 0xB9C3FF)),
        Palette("ocean", "Ocean", page: (0xF4FBFD, 0x0E1517), ink: (0x151D20, 0xDDE4E6), accent: (0x006A80, 0x7DD3EE)),
        Palette("forest", "Forest", page: (0xF6FBF2, 0x101510), ink: (0x181D17, 0xDFE4DA), accent: (0x2E6B3A, 0x95D69A)),
        Palette("royal", "Royal", page: (0xFDF8FF, 0x141218), ink: (0x1D1B20, 0xE6E0E9), accent: (0x6343A8, 0xD0BCFF)),
        Palette("rose", "Rose", page: (0xFFF8F7, 0x191113), ink: (0x22191B, 0xF0DEE1), accent: (0x9C4057, 0xFFB1C2)),
        Palette("gold", "Gold", page: (0xFFF9EE, 0x16130B), ink: (0x1F1B13, 0xEAE1D4), accent: (0x8B6B00, 0xF0C14B)),
        Palette("slate", "Slate", page: (0xF7F9FA, 0x111416), ink: (0x191C1E, 0xE0E3E5), accent: (0x455A64, 0xB0C8D4)),
        Palette("midnight", "Midnight", page: (0xF9F9FF, 0x0B1020), ink: (0x191C20, 0xDCE2F7), accent: (0x2E5AAC, 0xADC6FF)),
    ]

    static func named(_ key: String) -> Palette { all.first { $0.key == key } ?? all[0] }
}

struct ReaderStyle: Codable, Equatable {
    enum Layout: String, Codable { case verses, paragraphs }
    enum Appearance: String, Codable, CaseIterable, Identifiable {
        case system, light, dark
        var id: String { rawValue }
        var name: String { self == .system ? "Automatic" : rawValue.capitalizedFirst }
    }

    /// One of `ReaderFont.bundled`, or the name of any font family installed on this Mac.
    var font = "Literata"
    var fontSize = 18.0
    var weight = 400.0
    var lineHeight = 1.6
    var letterSpacing = 0.0
    var justify = false
    var hyphenate = false
    var layout = Layout.verses
    var verseSpacing = 7.0
    var textWidth = 680.0
    var verseNumbers = true
    var dropCap = true
    var strongs = false
    var italics = true
    var redLetters = true
    var palette = "parchment"
    var appearance = Appearance.system
    var pureBlack = false
    var originalSize = 24.0
    var pronunciation = true

    static let fontSizes = 12.0...40.0

    var pageColor: NSColor {
        let p = Palette.named(palette).page
        return .pair(NSColor(rgb: p.light), pureBlack ? .black : NSColor(rgb: p.dark))
    }
    var inkColor: NSColor {
        let p = Palette.named(palette).ink
        return .pair(NSColor(rgb: p.light), NSColor(rgb: p.dark))
    }
    var accentColor: NSColor {
        let p = Palette.named(palette).accent
        return .pair(NSColor(rgb: p.light), NSColor(rgb: p.dark))
    }
    static let redInk = NSColor.pair(NSColor(rgb: 0xB3261E), NSColor(rgb: 0xFF8A80))

    func nsFont(size: Double? = nil, weight: Double? = nil, italic: Bool = false) -> NSFont {
        ReaderFont.font(family: font, size: size ?? fontSize, weight: weight ?? self.weight, italic: italic)
    }
}

/// Fonts for reading: the ones in the app, and any other family installed on this Mac.
enum ReaderFont {
    struct Option: Identifiable {
        let family: String
        let about: String
        var id: String { family }
    }

    static let newYork = "New York"

    static let bundled = [
        Option(family: "Literata", about: "Designed for long reading"),
        Option(family: newYork, about: "Apple's book serif"),
        Option(family: "EB Garamond", about: "Classic book typeface"),
        Option(family: "Crimson Pro", about: "Elegant old-style serif"),
        Option(family: "Lora", about: "Warm, calligraphic serif"),
        Option(family: "IM FELL English", about: "Old English printing, 1600s"),
        Option(family: "Texturina", about: "Blackletter, like the 1611 KJV"),
        Option(family: "Inter", about: "Clean modern sans"),
        Option(family: "Nunito", about: "Soft, rounded sans"),
        Option(family: "Atkinson Hyperlegible", about: "Maximum legibility"),
    ]

    /// Variable fonts in the app, by file. Their weight is set on the font's own axis.
    private static let variable: [String: (roman: String, italic: String?)] = [
        "Literata": ("literata", nil), "EB Garamond": ("eb_garamond", nil), "Crimson Pro": ("crimson_pro", nil),
        "Lora": ("lora", nil), "Texturina": ("texturina", "texturina_italic"), "Inter": ("inter", nil), "Nunito": ("nunito", nil),
    ]
    private static let fixed: [String: (roman: String, italic: String?, bold: String?)] = [
        "IM FELL English": ("fell", "fell_italic", nil),
        "Atkinson Hyperlegible": ("atkinson_regular", nil, "atkinson_bold"),
    ]
    private static let weightAxis = NSNumber(value: 0x7767_6874) // "wght"
    private static var descriptors: [String: CTFontDescriptor] = [:]

    private static func descriptor(_ file: String) -> CTFontDescriptor? {
        if let d = descriptors[file] { return d }
        guard let url = Bundle.main.url(forResource: file, withExtension: "ttf"),
              let d = (CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor])?.first else { return nil }
        descriptors[file] = d
        return d
    }

    static func font(family: String, size: Double, weight: Double, italic: Bool) -> NSFont {
        var slanted = false
        var font: NSFont?
        if family == newYork {
            let system = NSFont.systemFont(ofSize: size, weight: systemWeight(weight))
            font = system.fontDescriptor.withDesign(.serif).flatMap { NSFont(descriptor: $0, size: size) } ?? system
        } else if let files = variable[family] {
            slanted = italic && files.italic != nil
            if let d = descriptor(slanted ? files.italic! : files.roman) {
                let varied = CTFontDescriptorCreateCopyWithAttributes(d, [kCTFontVariationAttribute: [weightAxis: weight]] as CFDictionary)
                font = CTFontCreateWithFontDescriptor(varied, size, nil) as NSFont
            }
        } else if let files = fixed[family] {
            slanted = italic && files.italic != nil
            let file = slanted ? files.italic! : weight >= 600 ? files.bold ?? files.roman : files.roman
            font = descriptor(file).map { CTFontCreateWithFontDescriptor($0, size, nil) as NSFont }
        } else {
            font = NSFontManager.shared.font(withFamily: family, traits: [], weight: weight >= 600 ? 9 : 5, size: size)
        }
        let roman = font ?? NSFont.systemFont(ofSize: size)
        guard italic, !slanted else { return roman }
        let real = NSFontManager.shared.convert(roman, toHaveTrait: .italicFontMask)
        if NSFontManager.shared.traits(of: real).contains(.italicFontMask) { return real }
        // No italic in this family: slant the letters.
        var slant = CGAffineTransform(a: 1, b: 0, c: 0.2, d: 1, tx: 0, ty: 0)
        return CTFontCreateCopyWithAttributes(roman, size, &slant, nil) as NSFont
    }

    private static func systemWeight(_ w: Double) -> NSFont.Weight {
        switch w {
        case ..<350: .light
        case ..<450: .regular
        case ..<550: .medium
        case ..<650: .semibold
        default: .bold
        }
    }
}

enum Highlight {
    static let names = ["Yellow", "Green", "Blue", "Pink", "Orange", "Purple"]
    static let colors = [0xFFE066, 0x9BE59B, 0x8EC9FF, 0xFFA8C5, 0xFFC078, 0xC9B3FF].map { NSColor(rgb: $0) }

    static func solid(_ i: Int) -> NSColor { colors[colors.indices.contains(i) ? i : 0] }
    /// The wash behind highlighted words.
    static func wash(_ i: Int) -> NSColor { .pair(solid(i).withAlphaComponent(0.5), solid(i).withAlphaComponent(0.28)) }
}

enum KingColor {
    static let right = NSColor.pair(NSColor(rgb: 0x2E7D32), NSColor(rgb: 0x5DAE62))
    static let evil = NSColor.pair(NSColor(rgb: 0xC62828), NSColor(rgb: 0xE0625F))
    static func of(_ item: TimelineItem) -> NSColor {
        item.tag == "right" ? right : item.tag == "evil" ? evil : .systemGray
    }
}

/// Text with some ranges marked.
func marked(_ text: String, _ ranges: [NSRange], _ style: (inout AttributedString) -> Void) -> AttributedString {
    var out = AttributedString()
    let ns = text as NSString
    var last = 0
    for r in ranges where r.location >= last {
        out += AttributedString(ns.substring(with: NSRange(location: last, length: r.location - last)))
        var piece = AttributedString(ns.substring(with: r))
        style(&piece)
        out += piece
        last = NSMaxRange(r)
    }
    return out + AttributedString(ns.substring(from: last))
}

/// Text with its words of interest in bold.
func emphasized(_ text: String, _ ranges: [NSRange]) -> AttributedString {
    marked(text, ranges) { $0.inlinePresentationIntent = .stronglyEmphasized }
}

/// Lexicon text with its bold and italic.
func styled(_ html: String) -> AttributedString {
    parseSimpleHTML(html).reduce(into: AttributedString()) { out, run in
        // The lexicons indent their numbered senses with underscores.
        var piece = AttributedString(run.text.replacingOccurrences(of: "__", with: "\u{2003}"))
        if run.bold { piece.inlinePresentationIntent = .stronglyEmphasized }
        if run.italic { piece.inlinePresentationIntent = .emphasized }
        out += piece
    }
}
