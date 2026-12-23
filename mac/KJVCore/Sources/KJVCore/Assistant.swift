import Foundation

/// What the study assistant looked up in the Bible before answering. Shown under the answer.
public struct Grounding: Sendable {
    public let verses: [Verse]
    public let places: [Place]
    public let strongs: [String]
    public let words: [String]
}

/// Finds the verses, places, Strong's entries and definitions a question is about, so the assistant answers from the KJV itself.
public extension Bible {
    static let assistantInstructions = """
        You are a Bible study helper inside a King James Bible app. The user believes the King James Version is the preserved word of God in English, and you answer from that conviction.
        Rules:
        - Use only the King James Version. Quote it word for word from the verses given to you, and give the reference in brackets, like (John 3:16).
        - Prefer the verses given to you. If you cite another verse, give only its reference unless you are sure of the exact KJV words.
        - Answer plainly and warmly in under 200 words. Use short paragraphs or a short list.
        - When modern versions change a verse, explain what the KJV says and what was changed.
        - When a Webster's 1828 definition is given, use it to explain what the English word meant in the KJV.
        - If you do not know, say so. Never invent verses.
        """

    /// Verse ids for every reference in a text, e.g. "John 3:16", "Romans 8:28-30", "Psalm 23".
    func references(in text: String, limit: Int = 12) -> [Int] {
        var out: [Int] = []
        for span in referenceSpans(text) {
            let ids = verseOf(span.id) == 0 ? Array(span.id + 1...span.id + 6) : Array(span.id...min(span.end, span.id + 9))
            for id in ids where !out.contains(id) { out.append(id) }
            if out.count >= limit { break }
        }
        return Array(out.prefix(limit))
    }

    func ground(_ question: String, about verse: Int?) -> Grounding {
        let ids = (verse.map { [$0] } ?? []) + references(in: question)
        let direct = verses(ids)
        let related = direct.count >= 8 ? [] : relevantVerses(question, limit: 8 - min(direct.count, 4)).filter { !ids.contains($0.id) }
        var strongs: [String] = []
        for m in Pattern("\\b([HG])\\s?(\\d{1,4})\\b", ignoreCase: true).matches(question) {
            let s = Self.baseStrong(m.groups[0])
            if !strongs.contains(s) { strongs.append(s) }
        }
        return Grounding(verses: Array((direct + related).prefix(12)), places: places(named: question), strongs: Array(strongs.prefix(3)),
                         words: dictionaryWords(question))
    }

    /// The best KJV verses for a question in plain English. Rare words count for more.
    func relevantVerses(_ question: String, limit: Int = 8) -> [Verse] {
        var words: [String] = []
        for m in Pattern("[a-z]{3,}").matches(question.lowercased()) where !Self.commonWords.contains(m.groups[0]) && !words.contains(m.groups[0]) {
            words.append(m.groups[0])
        }
        var weights: [String: Double] = [:]
        for w in words {
            if let v = vocabularyWord(w) { weights[w] = log(31102.0 / Double(v.verses + 1)) }
        }
        let useful = words.filter { (weights[$0] ?? 0) > 1 }.sorted { weights[$0]! > weights[$1]! }.prefix(6)
        if useful.isEmpty { return [] }
        let found = (try? db.query("SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? LIMIT 600",
                                   [useful.joined(separator: " OR ")]) { Verse(id: $0.int(0), text: $0.text(1)) }) ?? []
        let patterns = useful.map { (Pattern("\\b\($0)\\b", ignoreCase: true), weights[$0]!) }
        let scored = found.map { v in (v, patterns.reduce(0.0) { $0 + ($1.0.found(in: v.text) ? $1.1 : 0) }) }
        return scored.sorted { $0.1 == $1.1 ? $0.0.id < $1.0.id : $0.1 > $1.1 }.prefix(limit).map(\.0).sorted { $0.id < $1.id }
    }

    func places(named text: String) -> [Place] {
        let words = Set(Pattern("[\\p{L}'-]+").matches(text.lowercased()).map { $0.groups[0] })
        return places.filter { p in
            let name = p.name.lowercased()
            guard name.count > 2, let first = name.split(separator: " ").first, words.contains(String(first)) else { return false }
            return Pattern("\\b\(Pattern.escape(name))\\b", ignoreCase: true).found(in: text)
        }.sorted { ($0.name.count, $1.name) > ($1.name.count, $0.name) }.prefix(4).map { $0 }
    }

    /// Words to look up in Webster's 1828: quoted words, words after "mean" or "define", or uncommon KJV words.
    private func dictionaryWords(_ question: String) -> [String] {
        let q = question.lowercased()
        var asked = Pattern("[\"“']([a-z-]{3,})[\"”']").matches(q).map { $0.groups[1] }
        if q.contains("mean") || q.contains("defin") {
            asked += Pattern("(?:define|definition of|meaning of|word|does|did)\\s+([a-z-]{3,})").matches(q).map { $0.groups[1] }
        }
        asked += Pattern("([a-z-]{3,})\\s+mean").matches(q).map { $0.groups[1] }
        let stop: Set<String> = ["what", "does", "did", "the", "this", "that", "word", "verse", "bible", "kjv", "mean", "means"]
        var out: [String] = []
        func add(_ w: String) {
            if let head = websterHeadword(w), !out.contains(head) { out.append(head) }
        }
        for w in asked where !stop.contains(w) && out.count < 2 { add(w) }
        if out.isEmpty {
            for w in Pattern("[a-z]{4,}").matches(q).map({ $0.groups[0] }) where !stop.contains(w) && out.count < 2 {
                if let n = vocabularyWord(w)?.verses, n <= 250 { add(w) }
            }
        }
        return out
    }

    /// The question with everything that was looked up, ready for a language model.
    func prompt(_ question: String, about verse: Int?, _ g: Grounding) -> String {
        var parts: [String] = []
        if !g.verses.isEmpty { parts.append("KJV verses:\n" + g.verses.map { "\(label($0.id)): \($0.text)" }.joined(separator: "\n")) }

        let asksVersions = Pattern("\\b(niv|esv|nasb|nkjv|csb|rsv|asv|bsb|nlt|version|versions|translation|modern|changed|removed|missing|omit)", ignoreCase: true)
            .found(in: question)
        let notes = Defense.topics.flatMap(\.passages).filter { p in g.verses.contains { $0.id == p.id } }
        if asksVersions || !notes.isEmpty || verse != nil {
            let ids = g.verses.prefix(6).map(\.id)
            let alt = compare(1, ids)
            let lines: [String] = ids.compactMap { id in
                guard let a = alt[id], a.changed else { return nil }
                return a.missing ? "\(label(id)): modern versions (NIV, ESV, BSB) leave this verse out."
                    : "\(label(id)): the BSB/NIV-type text reads \"\(a.text)\" and does not have: \(a.dropped.joined(separator: ", "))."
            } + notes.map { "\(label($0.id)): \($0.note)" }
            if !lines.isEmpty { parts.append("How modern versions differ:\n" + lines.joined(separator: "\n")) }
        }
        if !g.places.isEmpty { parts.append("Places:\n" + g.places.map { "\($0.name): \($0.about.prefix(300))" }.joined(separator: "\n")) }
        for w in g.words {
            let senses = webster(w).prefix(4).map { "\($0.sense). \($0.definition.prefix(260))" }
            if !senses.isEmpty { parts.append("Webster's 1828 dictionary, \"\(w)\":\n" + senses.joined(separator: "\n")) }
        }
        for s in g.strongs {
            if let e = lexicon(s) {
                let definition = parseSimpleHTML(e.definition).map(\.text).joined()
                parts.append("Strong's \(strongLabel(s)) \(e.lemma) (\(e.translit)): \(e.gloss). \(definition.prefix(300))")
            }
        }
        return (parts + ["Question: \(question.trimmed)"]).joined(separator: "\n\n")
    }

    private static var commonWords: Set<String> {
        ["the", "and", "that", "what", "who", "why", "how", "does", "did", "for", "with", "about", "this", "from", "was",
         "were", "are", "bible", "verse", "verses", "say", "says", "said", "mean", "means", "tell", "explain", "where",
         "when", "which", "his", "her", "their", "there", "you", "your", "can", "will", "shall", "into", "unto", "have",
         "has", "had", "not", "but", "all", "any", "kjv", "king", "james", "please", "show", "give", "find", "book"]
    }
}
