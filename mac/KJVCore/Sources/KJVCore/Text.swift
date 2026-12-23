import Foundation

/// NSRegularExpression with less ceremony.
public struct Pattern: @unchecked Sendable {
    private let regex: NSRegularExpression

    public init(_ pattern: String, ignoreCase: Bool = false) {
        regex = try! NSRegularExpression(pattern: pattern, options: ignoreCase ? [.caseInsensitive] : [])
    }

    public struct Match {
        public let range: NSRange
        /// The whole match, then each group ("" when a group took no part).
        public let groups: [String]
    }

    public func matches(_ s: String) -> [Match] {
        let ns = s as NSString
        return regex.matches(in: s, range: NSRange(location: 0, length: ns.length)).map { m in
            Match(range: m.range, groups: (0..<m.numberOfRanges).map { i in
                let r = m.range(at: i)
                return r.location == NSNotFound ? "" : ns.substring(with: r)
            })
        }
    }

    public func first(_ s: String) -> Match? { matches(s).first }

    public func found(in s: String) -> Bool {
        regex.firstMatch(in: s, range: NSRange(location: 0, length: (s as NSString).length)) != nil
    }

    public func replace(_ s: String, with template: String) -> String {
        regex.stringByReplacingMatches(in: s, range: NSRange(location: 0, length: (s as NSString).length), withTemplate: template)
    }

    public static func escape(_ s: String) -> String { NSRegularExpression.escapedPattern(for: s) }
}

public extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var capitalizedFirst: String { prefix(1).uppercased() + dropFirst() }
}

/// "H0430" -> "H430"
public func strongLabel(_ s: String) -> String {
    guard let head = s.first else { return s }
    return String(head) + s.dropFirst().drop { $0 == "0" }
}

// MARK: - Comparing two versions

private let wordPattern = Pattern("[A-Za-z0-9’']+")

private func normalized(_ w: String) -> String {
    let s = w.lowercased().filter { $0.isLetter || $0.isNumber }
    switch s {
    case "ghost": return "spirit"
    case "jehovah": return "lord"
    default: return s
    }
}

/// For each word of `a`, whether it also appears, in order, in `b` (longest common subsequence).
func matchedWords(_ a: [String], _ b: [String]) -> [Bool] {
    let x = a.map(normalized), y = b.map(normalized)
    let n = x.count, m = y.count
    var dp = [[Int]](repeating: [Int](repeating: 0, count: m + 1), count: n + 1)
    for i in stride(from: n - 1, through: 0, by: -1) {
        for j in stride(from: m - 1, through: 0, by: -1) {
            dp[i][j] = x[i] == y[j] ? dp[i + 1][j + 1] + 1 : max(dp[i + 1][j], dp[i][j + 1])
        }
    }
    var out = [Bool](repeating: false, count: n)
    var i = 0, j = 0
    while i < n && j < m {
        if x[i] == y[j] { out[i] = true; i += 1; j += 1 }
        else if dp[i + 1][j] >= dp[i][j + 1] { i += 1 }
        else { j += 1 }
    }
    return out
}

/// Ranges of the words of `text` that `other` does not have. With `onlyKeys`, only those key words are reported
/// (for modern-English versions, where every "thee" would differ otherwise).
public func differences(in text: String, from other: String, onlyKeys: Set<String>? = nil) -> [NSRange] {
    let words = wordPattern.matches(text)
    let matched = matchedWords(words.map { $0.groups[0] }, wordPattern.matches(other).map { $0.groups[0] })
    return zip(words, matched).compactMap { w, same in
        if same { return nil }
        guard let onlyKeys else { return w.range }
        let key = normalized(w.groups[0])
        return onlyKeys.contains(key) || (key == "sin" && onlyKeys.contains("sins")) ? w.range : nil
    }
}

/// Ranges of whole words of `text` that are in `words` (lower case).
public func wordRanges(in text: String, matching words: Set<String>) -> [NSRange] {
    guard !words.isEmpty else { return [] }
    return Pattern("[A-Za-z']+").matches(text)
        .filter { words.contains($0.groups[0].lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "'"))) }
        .map(\.range)
}

/// Ranges of `text` that a search matched: phrases in quotes, and words that begin with the other terms.
public func searchRanges(in text: String, query: String) -> [NSRange] {
    let straight = query.replacingOccurrences(of: "“", with: "\"").replacingOccurrences(of: "”", with: "\"")
    let word = Pattern("[\\p{L}\\p{N}']+")
    let terms: [String] = Pattern("\"([^\"]+)\"|([^\\s\"]+)").matches(straight).compactMap { m in
        let phrase = word.matches(m.groups[1]).map { Pattern.escape($0.groups[0]) }
        if !phrase.isEmpty { return phrase.joined(separator: "[^\\p{L}\\p{N}]+") + "\\b" }
        let w = word.matches(m.groups[2]).map { $0.groups[0] }.joined()
        return w.count < 2 ? nil : Pattern.escape(w) + "[\\p{L}']*"
    }
    guard !terms.isEmpty else { return [] }
    return Pattern("\\b(" + terms.joined(separator: "|") + ")", ignoreCase: true).matches(text).map(\.range)
}

/// "3:1–4, 7" style labels for chosen verses of one chapter.
public func verseListLabel(_ ids: [Int]) -> String {
    let nums = ids.map(verseOf).sorted()
    var parts: [String] = []
    var i = 0
    while i < nums.count {
        var j = i
        while j + 1 < nums.count && nums[j + 1] == nums[j] + 1 { j += 1 }
        parts.append(j > i ? "\(nums[i])–\(nums[j])" : "\(nums[i])")
        i = j + 1
    }
    return parts.joined(separator: ", ")
}

/// A piece of a lexicon definition, which uses simple <b> and <i> tags.
public struct StyledRun: Equatable, Sendable {
    public let text: String
    public let bold: Bool
    public let italic: Bool
}

public func parseSimpleHTML(_ html: String) -> [StyledRun] {
    let s = html.replacingOccurrences(of: "&nbsp;", with: " ").replacingOccurrences(of: "&amp;", with: "&")
        .replacingOccurrences(of: "&lt;", with: "‹").replacingOccurrences(of: "&gt;", with: "›")
    var runs: [StyledRun] = []
    var bold = 0, italic = 0
    var rest = Substring(s)
    while !rest.isEmpty {
        if rest.first == "<", let end = rest.firstIndex(of: ">") {
            switch rest[rest.index(after: rest.startIndex)..<end].trimmingCharacters(in: .whitespaces).lowercased() {
            case "b", "strong": bold += 1
            case "/b", "/strong": bold = max(0, bold - 1)
            case "i", "em": italic += 1
            case "/i", "/em": italic = max(0, italic - 1)
            case "br", "br/", "br /": runs.append(StyledRun(text: "\n", bold: false, italic: false))
            default: break
            }
            rest = rest[rest.index(after: end)...]
            continue
        }
        let from = rest.first == "<" ? rest.index(after: rest.startIndex) : rest.startIndex
        let next = rest[from...].firstIndex(of: "<") ?? rest.endIndex
        runs.append(StyledRun(text: String(rest[rest.startIndex..<next]), bold: bold > 0, italic: italic > 0))
        rest = rest[next...]
    }
    return runs
}
