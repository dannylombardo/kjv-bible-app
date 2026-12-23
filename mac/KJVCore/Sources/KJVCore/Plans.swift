import Foundation

/// Days since 1970-01-01 in the reader's own calendar day.
public func epochDay(_ date: Date = Date(), calendar: Calendar = .current) -> Int {
    let c = calendar.dateComponents([.year, .month, .day], from: date)
    var utc = Calendar(identifier: .gregorian)
    utc.timeZone = TimeZone(secondsFromGMT: 0)!
    return Int((utc.date(from: c)!.timeIntervalSince1970 / 86400).rounded(.down))
}

/// Midnight, in the reader's time zone, on a day counted from 1970-01-01.
public func date(epochDay day: Int, calendar: Calendar = .current) -> Date {
    var utc = Calendar(identifier: .gregorian)
    utc.timeZone = TimeZone(secondsFromGMT: 0)!
    let c = utc.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(day) * 86400))
    return calendar.date(from: c)!
}

/// A list of days, each a list of chapters. `start` is the day (since 1970) of day 1.
public struct ReadingPlan: Identifiable, Hashable, Sendable {
    public let id: Int
    public var name: String
    public var about: String
    public var start: Int
    public var days: [[ChapterRef]]
    public var done: Set<Int>

    public init(id: Int, name: String, about: String, start: Int, days: [[ChapterRef]], done: Set<Int> = []) {
        self.id = id; self.name = name; self.about = about; self.start = start; self.days = days; self.done = done
    }

    public var total: Int { days.count }
    public var doneCount: Int { done.filter(days.indices.contains).count }
    public var finished: Bool { doneCount >= total }
    public var progress: Double { total == 0 ? 0 : Double(doneCount) / Double(total) }
    /// The first day not yet read.
    public var nextDay: Int { days.indices.first { !done.contains($0) } ?? total }
    /// Which day of the plan today is on the schedule (it may be before the start or past the end).
    public func scheduledDay(today: Int = epochDay()) -> Int { today - start }
    /// Days before today that are still unread. Today's reading doesn't count yet.
    public func behind(today: Int = epochDay()) -> Int { max(0, min(scheduledDay(today: today), total) - doneCount) }
    public func doneForToday(today: Int = epochDay()) -> Bool { nextDay > scheduledDay(today: today) }

    public func status(today: Int = epochDay()) -> String {
        let late = behind(today: today)
        if finished { return "Finished" }
        if late > 0 { return late == 1 ? "1 day behind" : "\(late) days behind" }
        if nextDay > scheduledDay(today: today) + 1 { return "Ahead of schedule" }
        return doneForToday(today: today) ? "Done for today" : "On track"
    }
}

/// Stores a plan's days compactly, as the other versions of the app do:
/// chapters as book*1000+chapter, "," within a day, "|" between days.
public enum PlanCodec {
    public static func encode(_ days: [[ChapterRef]]) -> String {
        days.map { $0.map { String($0.book * 1000 + $0.chapter) }.joined(separator: ",") }.joined(separator: "|")
    }

    public static func decode(_ s: String) -> [[ChapterRef]] {
        if s.isEmpty { return [] }
        return s.split(separator: "|", omittingEmptySubsequences: false).map {
            $0.split(separator: ",").compactMap { Int($0) }.map { ChapterRef($0 / 1000, $0 % 1000) }
        }
    }
}

public enum PlanTemplate: String, CaseIterable, Identifiable, Sendable {
    case year, oldNew, newTestament90, gospels, wisdom
    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .year: "Bible in a Year"
        case .oldNew: "Old & New Testament"
        case .newTestament90: "New Testament in 90 Days"
        case .gospels: "The Gospels in 30 Days"
        case .wisdom: "Psalms & Proverbs"
        }
    }

    public var about: String {
        switch self {
        case .year: "Genesis to Revelation in 365 days, about 85 verses a day."
        case .oldNew: "A year of daily readings from both testaments side by side."
        case .newTestament90: "Matthew to Revelation in three months."
        case .gospels: "Matthew, Mark, Luke and John in a month."
        case .wisdom: "Psalms and Proverbs in two months."
        }
    }

    public func days(_ chapters: [ChapterRef], size: (ChapterRef) -> Int) -> [[ChapterRef]] {
        let old = chapters.filter { $0.book < 40 }, new = chapters.filter { $0.book >= 40 }
        switch self {
        case .year: return PlanBuilder.spread(chapters, size: size, days: 365)
        case .oldNew: return PlanBuilder.sideBySide(chapters, size: size, days: 365)
        case .newTestament90: return PlanBuilder.spread(new, size: size, days: 90)
        case .gospels: return PlanBuilder.spread(new.filter { $0.book <= 43 }, size: size, days: 30)
        case .wisdom: return PlanBuilder.spread(old.filter { $0.book == 19 || $0.book == 20 }, size: size, days: 60)
        }
    }
}

public enum PlanBuilder {
    /// Splits chapters, in order, into readings of about equal length. `size` gives each chapter's verse count,
    /// so a long chapter (Psalm 119) takes a day to itself.
    public static func spread(_ chapters: [ChapterRef], size: (ChapterRef) -> Int, days: Int) -> [[ChapterRef]] {
        if chapters.isEmpty { return [] }
        let n = min(max(days, 1), chapters.count)
        let total = chapters.reduce(0.0) { $0 + Double(size($1)) }
        var out = [[ChapterRef]](repeating: [], count: n)
        var read = 0.0
        var day = 0
        for (i, c) in chapters.enumerated() {
            let w = Double(size(c))
            // Move on when this day has its share, but never leave later days empty.
            if !out[day].isEmpty && day < n - 1
                && (read + w / 2 > total * Double(day + 1) / Double(n) || chapters.count - i <= n - day - 1) { day += 1 }
            out[day].append(c)
            read += w
        }
        return out.filter { !$0.isEmpty }
    }

    /// Old and New Testament readings each day.
    public static func sideBySide(_ chapters: [ChapterRef], size: (ChapterRef) -> Int, days: Int) -> [[ChapterRef]] {
        let a = spread(chapters.filter { $0.book < 40 }, size: size, days: days)
        let b = spread(chapters.filter { $0.book >= 40 }, size: size, days: days)
        return (0..<max(a.count, b.count)).map { (a.indices.contains($0) ? a[$0] : []) + (b.indices.contains($0) ? b[$0] : []) }
    }

    /// A fixed number of chapters each day.
    public static func chunks(_ chapters: [ChapterRef], perDay: Int) -> [[ChapterRef]] {
        let n = max(1, perDay)
        return stride(from: 0, to: chapters.count, by: n).map { Array(chapters[$0..<min($0 + n, chapters.count)]) }
    }
}

/// "Genesis 1–3", "Genesis 50; Exodus 1–2", "Psalm 119".
public func readingLabel(_ day: [ChapterRef], label: (ChapterRef) -> String) -> String {
    var parts: [String] = []
    var i = 0
    while i < day.count {
        var j = i
        while j + 1 < day.count && day[j + 1].book == day[i].book && day[j + 1].chapter == day[j].chapter + 1 { j += 1 }
        parts.append(label(day[i]) + (j > i ? "–\(day[j].chapter)" : ""))
        i = j + 1
    }
    return parts.joined(separator: "; ")
}

public extension Bible {
    func label(_ day: [ChapterRef]) -> String { readingLabel(day) { self.label($0) } }
}
