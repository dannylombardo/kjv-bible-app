import Foundation

/// One bar or point on the timeline. Years are astronomical: 1 BC = 0, 4004 BC = -4003.
public struct TimelineItem: Identifiable, Hashable, Sendable {
    public enum Kind: String, Sendable {
        case era, event, person, judah, israel, united, prophet, dispensation, book

        public var label: String {
            switch self {
            case .era: "Era"
            case .event: "Event"
            case .person: "Lifetime"
            case .judah: "King of Judah"
            case .israel: "King of Israel"
            case .united: "King of all Israel"
            case .prophet: "Prophet"
            case .dispensation: "Dispensation"
            case .book: "Book of the Bible"
            }
        }
    }

    public let id: Int
    public let kind: Kind
    public let title: String
    public let start: Double
    public let end: Double
    public let verse: Int
    public let place: Int
    public let note: String
    /// "right" or "evil" for a king; the book number for a book.
    public let tag: String
    public let writtenStart: Double
    public let writtenEnd: Double

    public var span: String { TimelineYears.span(start, end) }
    public var written: String { TimelineYears.span(writtenStart, writtenEnd) }

    /// "40 years", "3 months", or "" for a single day.
    public var length: String {
        let y = end - start
        if end >= TimelineYears.eternity - 1 { return "for ever" }
        if start < TimelineYears.future - 1 && end >= TimelineYears.future - 1 { return "" }
        if y >= 1.5 { return "\(Int(y.rounded())) years" }
        if y >= 0.95 { return "1 year" }
        if y >= 1.5 / 12 { return "\(Int((y * 12).rounded())) months" }
        return ""
    }
}

public enum TimelineYears {
    /// Prophesied events have no dates: they are stored as years after this one, the Lord's coming for his church.
    public static let future = 10000.0
    public static let eternity = future + 1120

    /// "4004 BC", "AD 30".
    public static func label(_ y: Double) -> String {
        if y >= future - 1 { return "Future" }
        let n = Int((y + 1e-6).rounded(.down))
        return n <= 0 ? "\(1 - n) BC" : "AD \(n)"
    }

    /// "975–958 BC", "4 BC – AD 30", "AD 57".
    public static func span(_ start: Double, _ end: Double) -> String {
        if start >= future - 1 { return "Future" }
        if end >= future - 1 { return "\(label(start)) – future" }
        let a = Int((start + 1e-6).rounded(.down)), b = Int((end + 1e-6).rounded(.down))
        if b <= a { return label(start) }
        if b <= 0 { return "\(1 - a)–\(1 - b) BC" }
        if a > 0 { return "AD \(a)–\(b)" }
        return "\(label(start)) – \(label(end))"
    }
}

/// The chart's horizontal scale. It squeezes the church age, whose length is not revealed, into a short gap
/// and then lays out the prophesied future in years after the Lord's coming.
public enum TimelineScale {
    public static let first = -4010.0
    /// The end of the Bible's own history.
    public static let historyEnd = 105.0
    public static let gapStart = 100.0
    public static let gapEnd = 320.0
    public static let last = position(TimelineYears.eternity) + 5

    public static func position(_ year: Double) -> Double {
        if year <= gapStart { return year }
        if year < TimelineYears.future { return gapStart + (year - gapStart) / (TimelineYears.future - gapStart) * (gapEnd - gapStart) }
        return gapEnd + year - TimelineYears.future
    }

    public static func year(at position: Double) -> Double {
        if position <= gapStart { return position }
        return position < gapEnd ? TimelineYears.future : TimelineYears.future + position - gapEnd
    }

    /// Labelled marks for the visible part of the scale, at least `spacing` points apart.
    public static func ticks(from: Double, to: Double, pointsPerYear: Double, spacing: Double = 76) -> [(position: Double, label: String)] {
        let step = [1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000].first { Double($0) * pointsPerYear >= spacing } ?? 1000
        var out: [(position: Double, label: String)] = []
        if from <= 0 {
            // Round BC years: 1000 BC is at -999.
            let low = max(1, Int((1 - min(to, 0)).rounded(.up)))
            var bc = Int((1 - from).rounded(.down)) / step * step
            while bc >= low { out.append((Double(1 - bc), "\(bc) BC")); bc -= step }
        }
        if to > 0 && from < gapStart {
            var ad = max(step, Int((max(from, 1) / Double(step)).rounded(.up)) * step)
            while Double(ad) <= min(to, gapStart) { out.append((Double(ad), "AD \(ad)")); ad += step }
        }
        if to > gapEnd {
            out.append((gapEnd, "His coming"))
            var n = max(step, Int((max(from - gapEnd, 1) / Double(step)).rounded(.up)) * step)
            while gapEnd + Double(n) <= to && n <= 1010 { out.append((gapEnd + Double(n), "+\(n) yrs")); n += step }
        }
        return out
    }

    /// Puts bars into rows so that none overlap. Returns each item's row and the number of rows.
    public static func pack(_ items: [TimelineItem], gap: Double, extent: (TimelineItem) -> (Double, Double)) -> (rows: [Int: Int], count: Int) {
        var ends: [Double] = []
        var rows: [Int: Int] = [:]
        for item in items.sorted(by: { extent($0).0 < extent($1).0 }) {
            let (start, end) = extent(item)
            if let r = ends.firstIndex(where: { $0 + gap <= start }) {
                ends[r] = end
                rows[item.id] = r
            } else {
                rows[item.id] = ends.count
                ends.append(end)
            }
        }
        return (rows, ends.count)
    }
}
