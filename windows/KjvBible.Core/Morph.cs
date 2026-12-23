using System.Text.RegularExpressions;

namespace KjvBible.Core;

/// <summary>Turns Robinson (Greek) and OpenScriptures (Hebrew) morphology codes into plain English.</summary>
public static class Morph
{
    public static string Describe(string code) =>
        string.IsNullOrWhiteSpace(code) ? "" : code[0] is 'H' or 'A' && !code.StartsWith("A-") && !code.StartsWith("ADV") && !code.StartsWith("ARAM") && !code.StartsWith("HEB")
            ? Hebrew(code) : Greek(code);

    private static void Add<T>(List<string> list, Dictionary<T, string> names, string s, int i) where T : notnull
    {
        if (i < s.Length && s[i] is T key && names.TryGetValue(key, out var name)) list.Add(name);
    }

    private static bool DigitAt(string s, int i) => i < s.Length && char.IsDigit(s[i]);

    private static string Person(char c) => (c switch { '1' => "1st", '2' => "2nd", '3' => "3rd", _ => c.ToString() }) + " person";

    private static string Greek(string code)
    {
        var parts = code.Split('-');
        var head = parts[0];
        var list = new List<string> { GPos.GetValueOrDefault(head) ?? GPos.GetValueOrDefault(head[..1]) ?? head };
        if (head == "V" && parts.Length > 1)
        {
            var tvm = Regex.Replace(parts[1], @"^\d", "");
            Add(list, GTense, tvm, 0);
            Add(list, GVoice, tvm, 1);
            Add(list, GMood, tvm, 2);
            if (parts.Length > 2)
            {
                var p = parts[2];
                if (DigitAt(p, 0))
                {
                    list.Add(Person(p[0]));
                    Add(list, GNum, p, 1);
                }
                else CaseNumberGender(p, list);
            }
        }
        else if (parts.Length > 1)
        {
            var p = parts[1];
            if (DigitAt(p, 0))
            {
                list.Add(Person(p[0]));
                p = p[1..];
            }
            CaseNumberGender(p, list);
        }
        return string.Join(" · ", list);
    }

    private static void CaseNumberGender(string p, List<string> list)
    {
        Add(list, GCase, p, 0);
        Add(list, GNum, p, 1);
        Add(list, GGen, p, 2);
    }

    private static string Hebrew(string code) => (code[0] == 'A' ? "Aramaic " : "") +
        string.Join("  +  ", code[1..].Split('/').Select(Segment).Where(s => s.Length > 0));

    private static string Segment(string seg)
    {
        if (seg.Length == 0) return "";
        if (!HPos.TryGetValue(seg[0], out var pos)) return seg;
        var kind = seg.Length > 1 ? seg[1] : ' ';
        var list = new List<string>();
        switch (seg[0])
        {
            case 'V':
                list.Add("Verb");
                Add(list, HStem, seg, 1);
                Add(list, HConj, seg, 2);
                var i = 3;
                if (DigitAt(seg, i)) list.Add(Person(seg[i++]));
                Add(list, HGen, seg, i);
                Add(list, HNum, seg, i + 1);
                Add(list, HState, seg, i + 2);
                break;
            case 'T':
                list.Add(HParticle.GetValueOrDefault(kind, "Particle"));
                break;
            case 'N':
            case 'A':
                list.Add(seg[0] == 'A' ? "Adjective" : kind switch { 'p' => "Proper noun", 'g' => "Gentilic noun", _ => "Noun" });
                Add(list, HGen, seg, 2);
                Add(list, HNum, seg, 3);
                Add(list, HState, seg, 4);
                break;
            case 'S':
            case 'P':
                list.Add(seg[0] == 'P' ? "Pronoun" : kind switch { 'd' => "Directional he", 'h' => "Paragogic he", 'n' => "Paragogic nun", _ => "Pronominal suffix" });
                if (DigitAt(seg, 2))
                {
                    list.Add(Person(seg[2]));
                    Add(list, HGen, seg, 3);
                    Add(list, HNum, seg, 4);
                }
                break;
            default:
                list.Add(pos);
                break;
        }
        return string.Join(" · ", list);
    }

    private static readonly Dictionary<string, string> GPos = new()
    {
        ["N"] = "Noun", ["V"] = "Verb", ["A"] = "Adjective", ["T"] = "Article", ["P"] = "Pronoun", ["R"] = "Relative pronoun",
        ["C"] = "Reciprocal pronoun", ["D"] = "Demonstrative pronoun", ["K"] = "Correlative pronoun", ["I"] = "Interrogative pronoun",
        ["X"] = "Indefinite pronoun", ["Q"] = "Correlative/interrogative pronoun", ["F"] = "Reflexive pronoun",
        ["S"] = "Possessive pronoun", ["ADV"] = "Adverb", ["CONJ"] = "Conjunction", ["PREP"] = "Preposition", ["PRT"] = "Particle",
        ["INJ"] = "Interjection", ["COND"] = "Conditional", ["HEB"] = "Hebrew word", ["ARAM"] = "Aramaic word", ["ADJ"] = "Adjective",
    };

    private static readonly Dictionary<char, string> GCase = new()
    {
        ['N'] = "nominative", ['G'] = "genitive", ['D'] = "dative", ['A'] = "accusative", ['V'] = "vocative",
    };

    private static readonly Dictionary<char, string> GNum = new()
    {
        ['S'] = "singular", ['P'] = "plural",
    };

    private static readonly Dictionary<char, string> GGen = new()
    {
        ['M'] = "masculine", ['F'] = "feminine", ['N'] = "neuter",
    };

    private static readonly Dictionary<char, string> GTense = new()
    {
        ['P'] = "present", ['I'] = "imperfect", ['F'] = "future", ['A'] = "aorist", ['R'] = "perfect", ['L'] = "pluperfect",
        ['X'] = "no tense",
    };

    private static readonly Dictionary<char, string> GVoice = new()
    {
        ['A'] = "active", ['M'] = "middle", ['P'] = "passive", ['E'] = "middle or passive", ['D'] = "middle deponent",
        ['O'] = "passive deponent", ['N'] = "middle or passive deponent", ['Q'] = "impersonal active", ['X'] = "no voice",
    };

    private static readonly Dictionary<char, string> GMood = new()
    {
        ['I'] = "indicative", ['S'] = "subjunctive", ['O'] = "optative", ['M'] = "imperative", ['N'] = "infinitive", ['P'] = "participle",
        ['R'] = "imperative participle",
    };

    private static readonly Dictionary<char, string> HPos = new()
    {
        ['A'] = "Adjective", ['C'] = "Conjunction", ['D'] = "Adverb", ['N'] = "Noun", ['P'] = "Pronoun", ['R'] = "Preposition",
        ['S'] = "Suffix", ['T'] = "Particle", ['V'] = "Verb",
    };

    private static readonly Dictionary<char, string> HStem = new()
    {
        ['q'] = "Qal", ['N'] = "Niphal", ['p'] = "Piel", ['P'] = "Pual", ['h'] = "Hiphil", ['H'] = "Hophal", ['t'] = "Hithpael",
        ['o'] = "Polel", ['O'] = "Polal", ['r'] = "Hithpolel", ['m'] = "Poel", ['M'] = "Poal", ['k'] = "Palel", ['K'] = "Pulal",
        ['Q'] = "Qal passive", ['l'] = "Pilpel", ['L'] = "Polpal", ['f'] = "Hithpalpel", ['D'] = "Nithpael", ['j'] = "Pealal",
        ['i'] = "Pilel", ['u'] = "Hothpaal", ['c'] = "Tiphil", ['v'] = "Hishtaphel", ['w'] = "Nithpalel", ['y'] = "Nithpoel",
        ['z'] = "Hithpoel",
    };

    private static readonly Dictionary<char, string> HConj = new()
    {
        ['p'] = "perfect", ['q'] = "sequential perfect", ['i'] = "imperfect", ['w'] = "sequential imperfect", ['h'] = "cohortative",
        ['j'] = "jussive", ['v'] = "imperative", ['r'] = "participle active", ['s'] = "participle passive", ['a'] = "infinitive absolute",
        ['c'] = "infinitive construct",
    };

    private static readonly Dictionary<char, string> HGen = new()
    {
        ['m'] = "masculine", ['f'] = "feminine", ['b'] = "both genders", ['c'] = "common",
    };

    private static readonly Dictionary<char, string> HNum = new()
    {
        ['s'] = "singular", ['p'] = "plural", ['d'] = "dual",
    };

    private static readonly Dictionary<char, string> HState = new()
    {
        ['a'] = "absolute", ['c'] = "construct", ['d'] = "determined",
    };

    private static readonly Dictionary<char, string> HParticle = new()
    {
        ['a'] = "affirmation", ['d'] = "definite article", ['e'] = "exhortation", ['i'] = "interrogative", ['j'] = "interjection",
        ['m'] = "demonstrative", ['n'] = "negative", ['o'] = "direct object marker", ['r'] = "relative",
    };
}
