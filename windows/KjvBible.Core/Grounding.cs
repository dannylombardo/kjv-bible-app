using System.Text;
using System.Text.RegularExpressions;

namespace KjvBible.Core;

/// <summary>What the study assistant looked up before answering. Shown under the answer as sources.</summary>
public sealed record Grounding(List<Verse> Verses, List<Place> Places, List<string> Strongs, List<string> Words, string Context);

/// <summary>Finds the KJV verses, places, dictionary and lexicon entries a question is about.</summary>
public sealed class Grounder(BibleStore bible)
{
    public const string SystemPrompt = """
        You are a Bible study helper inside a King James Bible app. The user believes the King James Version is the preserved word of God in English, and you answer from that conviction.
        Rules:
        - Use only the King James Version. Quote it word for word from the verses given to you, and give the reference in brackets, like (John 3:16).
        - Prefer the verses given to you. If you cite another verse, give only its reference unless you are sure of the exact KJV words.
        - Answer plainly and warmly in under 200 words. Use short paragraphs or a short list.
        - When modern versions change a verse, explain what the KJV says and what was changed.
        - When a Webster's 1828 definition is given, use it to explain what the English word meant in the KJV.
        - If you do not know, say so. Never invent verses.
        """;

    private static readonly HashSet<string> Stop = [.. (
        "the and that what who why how does did for with about this from was were are bible verse verses say says said mean means tell " +
        "explain where when which his her their there you your can will shall into unto have has had not but all any kjv king james " +
        "please show give find book").Split(' ')];

    private readonly Regex _references = new(@"\b(" + string.Join('|', bible.Books.SelectMany(b => new[] { b.Name, b.ShortName }).Distinct()
        .OrderByDescending(n => n.Length).Select(n => Regex.Escape(n).Replace(@"\ ", @"\s*"))) +
        @")\.?\s+(\d{1,3})(?::(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?)?", RegexOptions.IgnoreCase);

    /// <summary>Every reference written in the text, with where it is, so answers can link to it.</summary>
    public List<(int Index, int Length, int VerseId, int End)> References(string text)
    {
        var found = new List<(int, int, int, int)>();
        foreach (Match m in _references.Matches(text))
        {
            if (bible.ParseReference($"{m.Groups[1].Value} {m.Groups[2].Value}") is not { } chapter) continue;
            var start = int.TryParse(m.Groups[3].Value, out var s) ? s : 0;
            var end = int.TryParse(m.Groups[4].Value, out var e) && e >= start ? e : start;
            found.Add((m.Index, m.Length, chapter + start, chapter + end));
        }
        return found;
    }

    public async Task<Grounding> Ground(string question, int focusVerse)
    {
        var ids = new List<int>();
        if (focusVerse > 0) ids.Add(focusVerse);
        foreach (var (_, _, start, end) in References(question))
            ids.AddRange(Ref.Number(start) == 0 ? Enumerable.Range(start + 1, 6) : Enumerable.Range(start, Math.Min(end - start, 9) + 1));
        ids = ids.Distinct().Take(12).ToList();
        var direct = await bible.Verses(ids);
        var related = direct.Count >= 8 ? [] : await RelatedVerses(question, 8 - Math.Min(direct.Count, 4));
        var verses = direct.Concat(related.Where(v => !ids.Contains(v.Id))).Take(12).ToList();
        var lower = question.ToLowerInvariant();
        var places = (await bible.Places())
            .Where(p => p.Name.Length > 2 && Regex.IsMatch(lower, $@"\b{Regex.Escape(p.Name.ToLowerInvariant())}\b"))
            .OrderByDescending(p => p.Name.Length).Take(4).ToList();
        var strongs = Regex.Matches(question, @"\b([HhGg])\s?(\d{1,4})\b")
            .Select(m => m.Groups[1].Value.ToUpperInvariant() + m.Groups[2].Value.PadLeft(4, '0')).Distinct().Take(3).ToList();
        var words = await DictionaryWords(lower);
        return new Grounding(verses, places, strongs, words, await Context(question, focusVerse, verses, places, strongs, words));
    }

    /// <summary>Verses sharing the question's rarest words, best first, returned in Bible order.</summary>
    private async Task<List<Verse>> RelatedVerses(string question, int limit)
    {
        var weights = new Dictionary<string, double>();
        foreach (var w in Regex.Matches(question.ToLowerInvariant(), "[a-z]{3,}").Select(m => m.Value).Distinct().Where(w => !Stop.Contains(w)))
            if (await bible.VocabularyWord(w) is { } v && Math.Log(31102.0 / (v.Verses + 1)) is > 1 and var weight) weights[w] = weight;
        var scores = new Dictionary<int, (Verse Verse, double Score)>();
        foreach (var (w, weight) in weights.OrderByDescending(w => w.Value).Take(6))
            foreach (var v in await bible.WordVerses(w))
                scores[v.Id] = (v, scores.GetValueOrDefault(v.Id).Score + weight);
        return scores.Values.OrderByDescending(s => s.Score).ThenBy(s => s.Verse.Id).Take(limit).Select(s => s.Verse).OrderBy(v => v.Id).ToList();
    }

    /// <summary>Words to look up in Webster's 1828: ones the question asks about, or uncommon KJV words in it.</summary>
    private async Task<List<string>> DictionaryWords(string q)
    {
        var found = new List<string>();
        async Task Add(string w)
        {
            if (found.Count < 2 && !Stop.Contains(w) && w != "word" && await bible.WebsterHeadword(w) is { } head && !found.Contains(head)) found.Add(head);
        }
        foreach (Match m in Regex.Matches(q, "[\"“‘']([a-z-]{3,})[\"”’']")) await Add(m.Groups[1].Value);
        if (Regex.IsMatch(q, @"\bmean|defin"))
        {
            foreach (Match m in Regex.Matches(q, @"(?:define|definition of|meaning of|word|does|did)\s+([a-z-]{3,})")) await Add(m.Groups[1].Value);
            foreach (Match m in Regex.Matches(q, @"([a-z-]{3,})\s+mean")) await Add(m.Groups[1].Value);
        }
        if (found.Count == 0)
            foreach (var w in Regex.Matches(q, "[a-z]{4,}").Select(m => m.Value).Distinct())
                if (await bible.VocabularyWord(w) is { Verses: <= 250 }) await Add(w);
        return found;
    }

    private static string Clip(string s, int max) => s.Length <= max ? s : s[..max];

    private async Task<string> Context(string question, int focusVerse, List<Verse> verses, List<Place> places, List<string> strongs, List<string> words)
    {
        var b = new StringBuilder();
        if (verses.Count > 0)
        {
            b.AppendLine("KJV verses:");
            foreach (var v in verses) b.AppendLine($"{bible.Label(v.Id)}: {v.Text}");
        }
        var asksVersions = Regex.IsMatch(question, @"\b(niv|esv|nasb|nkjv|csb|rsv|asv|bsb|nlt|versions?|translation|modern|changed?|removed?|missing|omit)",
            RegexOptions.IgnoreCase);
        var notes = DefenseContent.Topics.SelectMany(t => t.Verses).Where(d => verses.Any(v => v.Id == d.Id)).ToList();
        if (asksVersions || notes.Count > 0 || focusVerse > 0)
        {
            var alt = await bible.AltVerses(1, verses.Take(6).Select(v => v.Id).ToList());
            var lines = alt.Values.Where(a => a.Changed).Select(a => a.Missing
                    ? $"{bible.Label(a.Id)}: modern versions (NIV, ESV, BSB) leave this verse out."
                    : $"{bible.Label(a.Id)}: the BSB/NIV-type text reads \"{a.Text}\" and does not have: {string.Join(", ", a.Dropped)}.")
                .Concat(notes.Select(n => $"{bible.Label(n.Id)}: {n.Note}")).ToList();
            if (lines.Count > 0) b.AppendLine().AppendLine("How modern versions differ:").AppendLine(string.Join('\n', lines));
        }
        if (places.Count > 0)
        {
            b.AppendLine().AppendLine("Places:");
            foreach (var p in places) b.AppendLine($"{p.Name}: {Clip(p.Description, 300)}");
        }
        foreach (var w in words)
        {
            b.AppendLine().AppendLine($"Webster's 1828 dictionary, \"{w}\":");
            foreach (var s in (await bible.Webster(w)).Take(4)) b.AppendLine($"{s.Sense}. {Clip(s.Definition, 260)}");
        }
        foreach (var s in strongs)
            if (await bible.Lexicon(s) is { } e) b.AppendLine($"Strong's {s} {e.Lemma} ({e.Translit}): {e.Gloss}. {Clip(e.Definition, 300)}");
        return b.ToString().Trim();
    }
}
