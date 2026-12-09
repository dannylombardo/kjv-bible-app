package app.kjvbible.data

/** Turns Robinson (Greek) and OpenScriptures (Hebrew) morphology codes into plain English. */
object Morph {
    fun describe(code: String): String {
        if (code.isBlank()) return ""
        return if (code.startsWith("H") || code.startsWith("A")) hebrew(code) else greek(code)
    }

    // ---------- Greek (Robinson) ----------
    private val gPos = mapOf(
        "N" to "Noun", "V" to "Verb", "A" to "Adjective", "T" to "Article", "P" to "Pronoun",
        "R" to "Relative pronoun", "C" to "Reciprocal pronoun", "D" to "Demonstrative pronoun",
        "K" to "Correlative pronoun", "I" to "Interrogative pronoun", "X" to "Indefinite pronoun",
        "Q" to "Correlative/interrogative pronoun", "F" to "Reflexive pronoun", "S" to "Possessive pronoun",
        "ADV" to "Adverb", "CONJ" to "Conjunction", "PREP" to "Preposition", "PRT" to "Particle",
        "INJ" to "Interjection", "COND" to "Conditional", "HEB" to "Hebrew word", "ARAM" to "Aramaic word",
        "ADJ" to "Adjective",
    )
    private val gCase = mapOf('N' to "nominative", 'G' to "genitive", 'D' to "dative", 'A' to "accusative", 'V' to "vocative")
    private val gNum = mapOf('S' to "singular", 'P' to "plural")
    private val gGen = mapOf('M' to "masculine", 'F' to "feminine", 'N' to "neuter")
    private val gTense = mapOf('P' to "present", 'I' to "imperfect", 'F' to "future", 'A' to "aorist", 'R' to "perfect", 'L' to "pluperfect", 'X' to "no tense")
    private val gVoice = mapOf('A' to "active", 'M' to "middle", 'P' to "passive", 'E' to "middle or passive", 'D' to "middle deponent", 'O' to "passive deponent", 'N' to "middle or passive deponent", 'Q' to "impersonal active", 'X' to "no voice")
    private val gMood = mapOf('I' to "indicative", 'S' to "subjunctive", 'O' to "optative", 'M' to "imperative", 'N' to "infinitive", 'P' to "participle", 'R' to "imperative participle")

    private fun greek(code: String): String {
        val parts = code.split("-")
        val head = parts[0]
        val pos = gPos[head] ?: gPos[head.take(1)] ?: head
        val out = mutableListOf(pos)
        if (head == "V" && parts.size > 1) {
            val tvm = parts[1].replace(Regex("^\\d"), "")
            tvm.getOrNull(0)?.let { gTense[it] }?.let(out::add)
            tvm.getOrNull(1)?.let { gVoice[it] }?.let(out::add)
            tvm.getOrNull(2)?.let { gMood[it] }?.let(out::add)
            parts.getOrNull(2)?.let { p ->
                if (p.firstOrNull()?.isDigit() == true) {
                    out += "${ordinal(p[0])} person"
                    p.getOrNull(1)?.let { gNum[it] }?.let(out::add)
                } else {
                    caseNumGender(p, out)
                }
            }
        } else if (parts.size > 1) {
            val p = parts[1]
            val start = if (p.firstOrNull()?.isDigit() == true) {
                out += "${ordinal(p[0])} person"; 1
            } else 0
            caseNumGender(p.substring(start), out)
        }
        return out.joinToString(" · ")
    }

    private fun caseNumGender(p: String, out: MutableList<String>) {
        p.getOrNull(0)?.let { gCase[it] }?.let(out::add)
        p.getOrNull(1)?.let { gNum[it] }?.let(out::add)
        p.getOrNull(2)?.let { gGen[it] }?.let(out::add)
    }

    private fun ordinal(c: Char) = when (c) { '1' -> "1st"; '2' -> "2nd"; '3' -> "3rd"; else -> "$c" }

    // ---------- Hebrew (OpenScriptures) ----------
    private val hPos = mapOf(
        'A' to "Adjective", 'C' to "Conjunction", 'D' to "Adverb", 'N' to "Noun", 'P' to "Pronoun",
        'R' to "Preposition", 'S' to "Suffix", 'T' to "Particle", 'V' to "Verb",
    )
    private val hStem = mapOf(
        'q' to "Qal", 'N' to "Niphal", 'p' to "Piel", 'P' to "Pual", 'h' to "Hiphil", 'H' to "Hophal",
        't' to "Hithpael", 'o' to "Polel", 'O' to "Polal", 'r' to "Hithpolel", 'm' to "Poel", 'M' to "Poal",
        'k' to "Palel", 'K' to "Pulal", 'Q' to "Qal passive", 'l' to "Pilpel", 'L' to "Polpal",
        'f' to "Hithpalpel", 'D' to "Nithpael", 'j' to "Pealal", 'i' to "Pilel", 'u' to "Hothpaal",
        'c' to "Tiphil", 'v' to "Hishtaphel", 'w' to "Nithpalel", 'y' to "Nithpoel", 'z' to "Hithpoel",
    )
    private val hConj = mapOf(
        'p' to "perfect", 'q' to "sequential perfect", 'i' to "imperfect", 'w' to "sequential imperfect",
        'h' to "cohortative", 'j' to "jussive", 'v' to "imperative", 'r' to "participle active",
        's' to "participle passive", 'a' to "infinitive absolute", 'c' to "infinitive construct",
    )
    private val hGen = mapOf('m' to "masculine", 'f' to "feminine", 'b' to "both genders", 'c' to "common")
    private val hNum = mapOf('s' to "singular", 'p' to "plural", 'd' to "dual")
    private val hState = mapOf('a' to "absolute", 'c' to "construct", 'd' to "determined")
    private val hParticle = mapOf(
        'a' to "affirmation", 'd' to "definite article", 'e' to "exhortation", 'i' to "interrogative",
        'j' to "interjection", 'm' to "demonstrative", 'n' to "negative", 'o' to "direct object marker",
        'r' to "relative",
    )

    private fun hebrew(code: String): String {
        val lang = if (code.startsWith("A")) "Aramaic " else ""
        val segments = code.drop(1).split("/")
        val described = segments.map { seg -> hebSegment(seg) }.filter { it.isNotBlank() }
        return lang + described.joinToString("  +  ")
    }

    private fun hebSegment(seg: String): String {
        if (seg.isEmpty()) return ""
        val pos = hPos[seg[0]] ?: return seg
        val out = mutableListOf<String>()
        when (seg[0]) {
            'V' -> {
                out += "Verb"
                seg.getOrNull(1)?.let { hStem[it] }?.let(out::add)
                seg.getOrNull(2)?.let { hConj[it] }?.let(out::add)
                val rest = seg.drop(3)
                var i = 0
                if (rest.getOrNull(0)?.isDigit() == true) {
                    out += "${ordinal(rest[0])} person"; i = 1
                }
                rest.getOrNull(i)?.let { hGen[it] }?.let(out::add)
                rest.getOrNull(i + 1)?.let { hNum[it] }?.let(out::add)
                rest.getOrNull(i + 2)?.let { hState[it] }?.let(out::add)
            }
            'T' -> {
                out += hParticle[seg.getOrNull(1) ?: ' '] ?: "Particle"
            }
            'N' -> {
                out += when (seg.getOrNull(1)) { 'p' -> "Proper noun"; 'g' -> "Gentilic noun"; else -> "Noun" }
                seg.getOrNull(2)?.let { hGen[it] }?.let(out::add)
                seg.getOrNull(3)?.let { hNum[it] }?.let(out::add)
                seg.getOrNull(4)?.let { hState[it] }?.let(out::add)
            }
            'S' -> {
                out += when (seg.getOrNull(1)) { 'd' -> "Directional he"; 'h' -> "Paragogic he"; 'n' -> "Paragogic nun"; else -> "Pronominal suffix" }
                val rest = seg.drop(2)
                if (rest.firstOrNull()?.isDigit() == true) {
                    out += "${ordinal(rest[0])} person"
                    rest.getOrNull(1)?.let { hGen[it] }?.let(out::add)
                    rest.getOrNull(2)?.let { hNum[it] }?.let(out::add)
                }
            }
            'A' -> {
                out += "Adjective"
                seg.getOrNull(2)?.let { hGen[it] }?.let(out::add)
                seg.getOrNull(3)?.let { hNum[it] }?.let(out::add)
                seg.getOrNull(4)?.let { hState[it] }?.let(out::add)
            }
            'P' -> {
                out += "Pronoun"
                val rest = seg.drop(2)
                if (rest.firstOrNull()?.isDigit() == true) {
                    out += "${ordinal(rest[0])} person"
                    rest.getOrNull(1)?.let { hGen[it] }?.let(out::add)
                    rest.getOrNull(2)?.let { hNum[it] }?.let(out::add)
                }
            }
            else -> out += pos
        }
        return out.joinToString(" · ")
    }
}
