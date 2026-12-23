import Foundation

/// Turns Robinson (Greek) and OpenScriptures (Hebrew) grammar codes into plain English.
public enum Morph {
    public static func describe(_ code: String) -> String {
        guard let first = code.first, !code.trimmed.isEmpty else { return "" }
        // Hebrew codes begin with H and Aramaic ones with A, but so do a few Greek ones (A-NSM is a Greek adjective).
        let isGreek = ["A-", "ADV", "ADJ", "ARAM", "HEB"].contains { code.hasPrefix($0) }
        return (first == "H" || first == "A") && !isGreek ? hebrew(code) : greek(code)
    }

    private static let gPos: [String: String] = [
        "N": "Noun", "V": "Verb", "A": "Adjective", "T": "Article", "P": "Pronoun",
        "R": "Relative pronoun", "C": "Reciprocal pronoun", "D": "Demonstrative pronoun",
        "K": "Correlative pronoun", "I": "Interrogative pronoun", "X": "Indefinite pronoun",
        "Q": "Correlative/interrogative pronoun", "F": "Reflexive pronoun", "S": "Possessive pronoun",
        "ADV": "Adverb", "CONJ": "Conjunction", "PREP": "Preposition", "PRT": "Particle",
        "INJ": "Interjection", "COND": "Conditional", "HEB": "Hebrew word", "ARAM": "Aramaic word",
        "ADJ": "Adjective",
    ]
    private static let gCase: [Character: String] = ["N": "nominative", "G": "genitive", "D": "dative", "A": "accusative", "V": "vocative"]
    private static let gNum: [Character: String] = ["S": "singular", "P": "plural"]
    private static let gGen: [Character: String] = ["M": "masculine", "F": "feminine", "N": "neuter"]
    private static let gTense: [Character: String] = ["P": "present", "I": "imperfect", "F": "future", "A": "aorist", "R": "perfect", "L": "pluperfect", "X": "no tense"]
    private static let gVoice: [Character: String] = ["A": "active", "M": "middle", "P": "passive", "E": "middle or passive", "D": "middle deponent", "O": "passive deponent", "N": "middle or passive deponent", "Q": "impersonal active", "X": "no voice"]
    private static let gMood: [Character: String] = ["I": "indicative", "S": "subjunctive", "O": "optative", "M": "imperative", "N": "infinitive", "P": "participle", "R": "imperative participle"]
    private static let hPos: [Character: String] = [
        "A": "Adjective", "C": "Conjunction", "D": "Adverb", "N": "Noun", "P": "Pronoun",
        "R": "Preposition", "S": "Suffix", "T": "Particle", "V": "Verb",
        "c": "Conjunction",
    ]
    private static let hStem: [Character: String] = [
        "q": "Qal", "N": "Niphal", "p": "Piel", "P": "Pual", "h": "Hiphil", "H": "Hophal",
        "t": "Hithpael", "o": "Polel", "O": "Polal", "r": "Hithpolel", "m": "Poel", "M": "Poal",
        "k": "Palel", "K": "Pulal", "Q": "Qal passive", "l": "Pilpel", "L": "Polpal",
        "f": "Hithpalpel", "D": "Nithpael", "j": "Pealal", "i": "Pilel", "u": "Hothpaal",
        "c": "Tiphil", "v": "Hishtaphel", "w": "Nithpalel", "y": "Nithpoel", "z": "Hithpoel",
    ]
    private static let hConj: [Character: String] = [
        "p": "perfect", "q": "sequential perfect", "i": "imperfect", "w": "sequential imperfect",
        "h": "cohortative", "j": "jussive", "v": "imperative", "r": "participle active",
        "s": "participle passive", "a": "infinitive absolute", "c": "infinitive construct",
    ]
    private static let hGen: [Character: String] = ["m": "masculine", "f": "feminine", "b": "both genders", "c": "common"]
    private static let hNum: [Character: String] = ["s": "singular", "p": "plural", "d": "dual"]
    private static let hState: [Character: String] = ["a": "absolute", "c": "construct", "d": "determined"]
    private static let hParticle: [Character: String] = [
        "a": "affirmation", "d": "definite article", "e": "exhortation", "i": "interrogative",
        "j": "interjection", "m": "demonstrative", "n": "negative", "o": "direct object marker",
        "r": "relative",
    ]

    private static func ordinal(_ c: Character) -> String {
        switch c {
        case "1": return "1st"
        case "2": return "2nd"
        case "3": return "3rd"
        default: return String(c)
        }
    }

    /// Looks each letter up in its table, in order; unknown letters are skipped.
    private static func read(_ letters: Substring, _ tables: [[Character: String]]) -> [String] {
        zip(letters, tables).compactMap { $1[$0] }
    }

    private static func greek(_ code: String) -> String {
        let parts = code.split(separator: "-", omittingEmptySubsequences: false)
        let head = String(parts[0])
        var out = [gPos[head] ?? gPos[String(head.prefix(1))] ?? head]
        let caseNumberGender = [gCase, gNum, gGen]
        if head == "V", parts.count > 1 {
            let tvm = parts[1].first?.isNumber == true ? parts[1].dropFirst() : parts[1]
            out += read(tvm, [gTense, gVoice, gMood])
            if parts.count > 2 {
                let p = parts[2]
                if let c = p.first, c.isNumber {
                    out.append("\(ordinal(c)) person")
                    out += read(p.dropFirst(), [gNum])
                } else {
                    out += read(p, caseNumberGender)
                }
            }
        } else if parts.count > 1 {
            var p = parts[1]
            if let c = p.first, c.isNumber {
                out.append("\(ordinal(c)) person")
                p = p.dropFirst()
            }
            out += read(p, caseNumberGender)
        }
        return out.joined(separator: " · ")
    }

    private static func hebrew(_ code: String) -> String {
        let segments = code.dropFirst().split(separator: "/").map(hebrewSegment).filter { !$0.isEmpty }
        return (code.hasPrefix("A") ? "Aramaic " : "") + segments.joined(separator: "  +  ")
    }

    private static func hebrewSegment(_ seg: Substring) -> String {
        guard let kind = seg.first, let pos = hPos[kind] else { return String(seg) }
        let second = seg.dropFirst().first
        var rest = seg.dropFirst(2)
        var out: [String] = []
        func person() {
            guard let c = rest.first, c.isNumber else { return }
            out.append("\(ordinal(c)) person")
            rest = rest.dropFirst()
        }
        switch kind {
        case "V":
            out.append("Verb")
            if let s = second, let stem = hStem[s] { out.append(stem) }
            out += read(rest, [hConj])
            rest = rest.dropFirst()
            person()
            out += read(rest, [hGen, hNum, hState])
        case "T":
            out.append(second.flatMap { hParticle[$0] }?.capitalizedFirst ?? "Particle")
        case "N":
            out.append(second == "p" ? "Proper noun" : second == "g" ? "Gentilic noun" : "Noun")
            out += read(rest, [hGen, hNum, hState])
        case "A":
            out.append("Adjective")
            out += read(rest, [hGen, hNum, hState])
        case "S":
            switch second {
            case "d": out.append("Directional he")
            case "h": out.append("Paragogic he")
            case "n": out.append("Paragogic nun")
            default: out.append("Pronominal suffix")
            }
            if rest.first?.isNumber == true { person(); out += read(rest, [hGen, hNum]) }
        case "P":
            out.append("Pronoun")
            if rest.first?.isNumber == true { person(); out += read(rest, [hGen, hNum]) }
        default:
            out.append(pos)
        }
        return out.joined(separator: " · ")
    }
}
