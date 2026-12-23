using System.Text.RegularExpressions;
using Microsoft.Data.Sqlite;

namespace KjvBible.Core;

/// <summary>Read-only access to the bundled Bible database: KJV, interlinear words, lexicon, places, timeline.</summary>
public sealed partial class BibleStore
{
    private const char TagSep = '\u001f';
    private const char ItalicMark = '\u001e';
    private const char RedMark = '\u001d';

    private readonly string _connection;
    private readonly Dictionary<int, int> _chapterIndex = [];

    public IReadOnlyList<Book> Books { get; }
    public IReadOnlyList<ChapterRef> Chapters { get; }

    public BibleStore(string path)
    {
        _connection = new SqliteConnectionStringBuilder { DataSource = path, Mode = SqliteOpenMode.ReadOnly, Pooling = true }.ToString();
        Books = Query("SELECT id,name,short_name,testament,chapters FROM books ORDER BY id",
            r => new Book(r.GetInt32(0), r.GetString(1), r.GetString(2), r.GetInt32(3), r.GetInt32(4)));
        var chapters = new List<ChapterRef>(1189);
        foreach (var b in Books)
            for (var c = 1; c <= b.Chapters; c++)
            {
                _chapterIndex[b.Id * 1000 + c] = chapters.Count;
                chapters.Add(new ChapterRef(b.Id, c));
            }
        Chapters = chapters;
    }

    // ------------------------------------------------------------ References

    public Book? Book(int id) => id >= 1 && id <= Books.Count ? Books[id - 1] : null;

    public int IndexOf(ChapterRef c) => _chapterIndex.GetValueOrDefault(c.Book * 1000 + c.Chapter);

    public string Label(ChapterRef c) => $"{Book(c.Book)?.Name ?? "?"} {c.Chapter}";

    public string Label(int verseId)
    {
        var n = Ref.Number(verseId);
        var chapter = Label(Ref.ChapterOf(verseId));
        return n == 0 ? chapter : $"{chapter}:{n}";
    }

    public string ShortLabel(int verseId) =>
        $"{Book(Ref.Book(verseId))?.ShortName ?? "?"} {Ref.Chapter(verseId)}:{Ref.Number(verseId)}";

    /// <summary>"Romans 8:28–30", "John 7:53–8:11".</summary>
    public string RangeLabel(int start, int end)
    {
        if (end <= start) return Label(start);
        if (Ref.ChapterOf(start) == Ref.ChapterOf(end)) return $"{Label(start)}–{Ref.Number(end)}";
        return Ref.Book(start) == Ref.Book(end)
            ? $"{Label(start)}–{Ref.Chapter(end)}:{Ref.Number(end)}"
            : $"{Label(start)} – {Label(end)}";
    }

    /// <summary>Labels a set of verses compactly: "John 3:16–18, 21".</summary>
    public string SetLabel(IEnumerable<int> ids)
    {
        var sorted = ids.Distinct().Order().ToList();
        if (sorted.Count == 0) return "";
        var parts = new List<string>();
        for (var i = 0; i < sorted.Count;)
        {
            var j = i;
            while (j + 1 < sorted.Count && sorted[j + 1] == sorted[j] + 1) j++;
            var sameChapter = i > 0 && Ref.ChapterOf(sorted[i]) == Ref.ChapterOf(sorted[i - 1]);
            var head = sameChapter ? Ref.Number(sorted[i]).ToString() : Label(sorted[i]);
            parts.Add(j == i ? head : $"{head}–{Ref.Number(sorted[j])}");
            i = j + 1;
        }
        return string.Join(", ", parts);
    }

    [GeneratedRegex(@"^\s*([1-3]?\s*[a-zA-Z][a-zA-Z .]*?)\s*(\d+)(?:\s*[:. ]\s*(\d+))?(?:\s*[-–]\s*\d+)?\s*$")]
    private static partial Regex ReferenceRegex();

    /// <summary>Parses "John 3:16", "1 cor 13", "ps 23:1", "gen 1 3". Returns a verse id (verse 0 for a whole chapter).</summary>
    public int? ParseReference(string raw)
    {
        var m = ReferenceRegex().Match(raw);
        if (!m.Success || FindBook(m.Groups[1].Value) is not { } book) return null;
        if (!int.TryParse(m.Groups[2].Value, out var chapter) || chapter < 1 || chapter > book.Chapters) return null;
        var verse = int.TryParse(m.Groups[3].Value, out var v) && v < 1000 ? v : 0;
        return Ref.Verse(book.Id, chapter, verse);
    }

    private static readonly Dictionary<string, int> Abbreviations = new()
    {
        ["gn"] = 1, ["jn"] = 43, ["jhn"] = 43, ["mt"] = 40, ["mk"] = 41, ["mrk"] = 41, ["lk"] = 42, ["rm"] = 45, ["php"] = 50, ["phm"] = 57,
        ["jas"] = 59, ["jm"] = 59, ["dt"] = 5, ["jdg"] = 7, ["pr"] = 20, ["prv"] = 20, ["sos"] = 22, ["canticles"] = 22, ["psalm"] = 19, ["pss"] = 19,
        ["1jn"] = 62, ["2jn"] = 63, ["3jn"] = 64, ["1jhn"] = 62, ["2jhn"] = 63, ["3jhn"] = 64, ["1pt"] = 60, ["2pt"] = 61, ["ezk"] = 26, ["phil"] = 50,
    };

    public Book? FindBook(string raw)
    {
        var name = Squash(raw);
        if (name.Length == 0) return null;
        return Books.FirstOrDefault(b => Squash(b.Name) == name || Squash(b.ShortName) == name)
            ?? (Abbreviations.TryGetValue(name, out var id) ? Book(id) : null)
            ?? (name.Length >= 2 ? Books.FirstOrDefault(b => Squash(b.Name).StartsWith(name, StringComparison.Ordinal)) : null);
    }

    private static string Squash(string s) => s.Replace(".", "").Replace(" ", "").ToLowerInvariant();

    // ------------------------------------------------------------ Text

    public Task<List<Verse>> Chapter(ChapterRef c) => Run(
        "SELECT book,chapter,verse,text FROM verses WHERE book=$0 AND chapter=$1 ORDER BY verse", ToVerse, c.Book, c.Chapter);

    public Task<List<Verse>> Verses(IEnumerable<int> ids)
    {
        var list = ids.Distinct().Order().ToList();
        return Task.Run(() => list.Chunk(500).SelectMany(chunk => Query(
            $"SELECT book,chapter,verse,text FROM verses WHERE id IN ({string.Join(',', chunk)}) ORDER BY id", ToVerse)).ToList());
    }

    public async Task<Verse?> Verse(int id) => (await Verses([id])).FirstOrDefault();

    /// <summary>Every verse from start to end, which may cross chapters.</summary>
    public Task<List<Verse>> Range(int start, int end) => Run(
        "SELECT book,chapter,verse,text FROM verses WHERE id BETWEEN $0 AND $1 ORDER BY id", ToVerse, start, end);

    /// <summary>Bookmarked verses in the given order. A whole-chapter bookmark (verse 0) shows its first verse's text.</summary>
    public async Task<List<Verse>> BookmarkVerses(IReadOnlyList<int> ids)
    {
        var found = (await Verses(ids.Select(i => Ref.Number(i) == 0 ? i + 1 : i))).ToDictionary(v => v.Id);
        var result = new List<Verse>(ids.Count);
        foreach (var id in ids)
        {
            if (Ref.Number(id) == 0) { if (found.TryGetValue(id + 1, out var first)) result.Add(first with { Number = 0 }); }
            else if (found.TryGetValue(id, out var v)) result.Add(v);
        }
        return result;
    }

    public async Task<Dictionary<int, List<Token>>> Markup(ChapterRef c)
    {
        var lo = Ref.Verse(c.Book, c.Chapter, 0);
        var rows = await Run("SELECT id,tokens FROM markup WHERE id BETWEEN $0 AND $1", r => (r.GetInt32(0), r.GetString(1)), lo, lo + 999);
        return rows.ToDictionary(r => Ref.Number(r.Item1), r => ParseTokens(r.Item2));
    }

    public static List<Token> ParseTokens(string raw)
    {
        var tokens = new List<Token>();
        foreach (var part in raw.Split(' ', StringSplitOptions.RemoveEmptyEntries))
        {
            var t = part;
            var red = t[0] == RedMark;
            if (red) t = t[1..];
            var italic = t.Length > 0 && t[0] == ItalicMark;
            if (italic) t = t[1..];
            var i = t.IndexOf(TagSep);
            tokens.Add(i < 0 ? new Token(t, [], italic, red) : new Token(t[..i], t[(i + 1)..].Split(','), italic, red));
        }
        return tokens;
    }

    private Dictionary<ChapterRef, int>? _sizes;

    /// <summary>Verse count of every chapter, for balancing reading plans.</summary>
    public async Task<Dictionary<ChapterRef, int>> ChapterSizes() => _sizes ??= (await Run(
        "SELECT book,chapter,COUNT(*) FROM verses GROUP BY book,chapter",
        r => (new ChapterRef(r.GetInt32(0), r.GetInt32(1)), r.GetInt32(2)))).ToDictionary(x => x.Item1, x => x.Item2);

    // ------------------------------------------------------------ Search

    /// <summary>Full-text search. Words match as prefixes; text in quotes matches as a phrase.</summary>
    public async Task<List<Verse>> Search(string raw, int? testament = null, int limit = 1000)
    {
        if (BuildFtsQuery(raw) is not { } match) return [];
        var filter = testament switch { 0 => " AND v.book<=39", 1 => " AND v.book>=40", _ => "" };
        return await Run("SELECT v.book,v.chapter,v.verse,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid " +
            $"WHERE verses_fts MATCH $0{filter} ORDER BY v.id LIMIT {limit}", ToVerse, match);
    }

    public static string? BuildFtsQuery(string raw)
    {
        var parts = new List<string>();
        foreach (Match m in Regex.Matches(raw, "[\"“”]([^\"“”]+)[\"“”]|([^\\s\"“”]+)"))
        {
            if (m.Groups[1].Value.Trim().Length > 0)
            {
                var words = Regex.Split(m.Groups[1].Value, @"[^\p{L}\p{N}']+").Where(w => w.Length > 0).ToList();
                if (words.Count > 0) parts.Add('"' + string.Join(' ', words) + '"');
            }
            else
            {
                var w = Regex.Replace(m.Groups[2].Value, @"[^\p{L}\p{N}']", "");
                if (w.Trim('\'').Length > 0) parts.Add(w + "*");
            }
        }
        return parts.Count == 0 ? null : string.Join(' ', parts);
    }

    /// <summary>The words a search should highlight in its results.</summary>
    public static List<string> SearchTerms(string raw) =>
        Regex.Matches(raw, @"[\p{L}\p{N}']+").Select(m => m.Value.ToLowerInvariant()).Distinct().ToList();

    // ------------------------------------------------------------ Hebrew and Greek

    public Task<List<Word>> Words(int verseId) => Run(
        "SELECT pos,original,translit,gloss,strong,morph FROM words WHERE book=$0 AND chapter=$1 AND verse=$2 ORDER BY pos",
        r => new Word(r.GetInt32(0), r.GetString(1), r.GetString(2), r.GetString(3), r.GetString(4), r.GetString(5)),
        Ref.Book(verseId), Ref.Chapter(verseId), Ref.Number(verseId));

    private const string LexColumns = "strong,lemma,translit,morph,gloss,definition";
    private static LexEntry ToLex(SqliteDataReader r) =>
        new(r.GetString(0), r.GetString(1), r.GetString(2), r.GetString(3), r.GetString(4), r.GetString(5));

    public async Task<LexEntry?> Lexicon(string strong)
    {
        foreach (var key in new[] { strong, BaseStrong(strong) }.Distinct())
        {
            var hit = await Run($"SELECT {LexColumns} FROM lexicon WHERE strong=$0", ToLex, key);
            if (hit.Count > 0) return hit[0];
        }
        return null;
    }

    public async Task<List<LexEntry>> SearchLexicon(string raw, int limit = 150)
    {
        var q = raw.Trim();
        if (q.Length == 0) return [];
        var num = Regex.Match(q, @"^([HhGg])\s*0*(\d{1,4})$");
        if (num.Success) return await Lexicon(num.Groups[1].Value.ToUpperInvariant() + num.Groups[2].Value.PadLeft(4, '0')) is { } e ? [e] : [];
        return await Run($"SELECT {LexColumns} FROM lexicon WHERE length(strong)=5 AND (gloss LIKE $0 OR translit LIKE $0 OR lemma LIKE $0) " +
            $"ORDER BY (gloss LIKE $1) DESC, length(gloss) LIMIT {limit}", ToLex, $"%{q}%", $"{q}%");
    }

    /// <summary>"H7225G" to "H7225".</summary>
    public static string BaseStrong(string s)
    {
        var m = Regex.Match(s, @"^([HG])(\d+)");
        return m.Success ? m.Groups[1].Value + (m.Groups[2].Value.Length >= 4 ? m.Groups[2].Value[..4] : m.Groups[2].Value.PadLeft(4, '0')) : s;
    }

    /// <summary>"H0430" to "H430", as printed concordances write it.</summary>
    public static string ShowStrong(string s) => s.Length < 2 ? s : s[0] + s[1..].TrimStart('0');

    // ------------------------------------------------------------ Concordance

    public Task<List<VocabWord>> Vocabulary(string prefix, int limit = 400)
    {
        var p = prefix.Trim().ToLowerInvariant();
        return Run($"SELECT word,count,verses FROM vocab WHERE word >= $0 AND word < $1 ORDER BY word LIMIT {limit}",
            r => new VocabWord(r.GetString(0), r.GetInt32(1), r.GetInt32(2)), p, p + "\uffff");
    }

    public async Task<VocabWord?> VocabularyWord(string word) => (await Run(
        "SELECT word,count,verses FROM vocab WHERE word=$0",
        r => new VocabWord(r.GetString(0), r.GetInt32(1), r.GetInt32(2)), word.ToLowerInvariant())).FirstOrDefault();

    /// <summary>Every verse containing an exact English word.</summary>
    public async Task<List<Verse>> WordVerses(string word)
    {
        var w = Regex.Replace(word.ToLowerInvariant(), "[^a-z']", "");
        if (w.Length == 0) return [];
        var exact = new Regex($@"\b{Regex.Escape(w)}\b", RegexOptions.IgnoreCase);
        var found = await Run("SELECT v.book,v.chapter,v.verse,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid " +
            "WHERE verses_fts MATCH $0 ORDER BY v.id", ToVerse, $"\"{w}\"");
        return found.Where(v => exact.IsMatch(v.Text)).ToList();
    }

    /// <summary>Strong's numbers behind an English word, most frequent first.</summary>
    public Task<List<(string Strong, int Count)>> StrongsForWord(string word) => Run(
        "SELECT strong,count(*) n FROM kjv_strongs WHERE english=$0 COLLATE NOCASE GROUP BY strong ORDER BY n DESC LIMIT 30",
        r => (r.GetString(0), r.GetInt32(1)), word);

    /// <summary>How the KJV translated a Strong's number.</summary>
    public Task<List<Rendering>> Renderings(string strong) => Run(
        "SELECT lower(english) e,count(*) n FROM kjv_strongs WHERE strong=$0 AND english<>'' GROUP BY e ORDER BY n DESC",
        r => new Rendering(r.GetString(0), r.GetInt32(1)), BaseStrong(strong));

    /// <summary>Every KJV verse where a Strong's number occurs, with the English words used.</summary>
    public async Task<List<Hit>> StrongsHits(string strong)
    {
        var rows = await Run("SELECT v.book,v.chapter,v.verse,v.text,k.english FROM kjv_strongs k JOIN verses v ON v.id=k.verse_id " +
            "WHERE k.strong=$0 ORDER BY k.verse_id", r => (ToVerse(r), r.GetString(4).ToLowerInvariant()), BaseStrong(strong));
        return rows.GroupBy(r => r.Item1.Id).Select(g => new Hit(g.First().Item1, g.Select(x => x.Item2).ToHashSet())).ToList();
    }

    public Task<List<CrossRef>> CrossRefs(int verseId, int limit = 200) => Run(
        "SELECT x.to_start,x.to_end,x.votes,coalesce(v.text,'') FROM xrefs x LEFT JOIN verses v ON v.id=x.to_start " +
        $"WHERE x.from_id=$0 ORDER BY x.votes DESC LIMIT {limit}",
        r => new CrossRef(r.GetInt32(0), r.GetInt32(1), r.GetInt32(2), r.GetString(3)), verseId);

    // ------------------------------------------------------------ Places

    private static Place ToPlace(SqliteDataReader r) =>
        new(r.GetInt32(0), PlaceName(r.GetString(1)), r.GetDouble(2), r.GetDouble(3), r.GetString(4), r.GetString(5));

    /// <summary>The source writes "Olives_Mount"; people look for "Mount of Olives".</summary>
    public static string PlaceName(string raw)
    {
        var name = raw.Replace('_', ' ');
        if (raw == "Olives_Mount") return "Mount of Olives";
        if (raw.EndsWith("_Mount")) return "Mount " + name[..^6];
        if (raw.EndsWith("_Valley") && !name.Contains("s ") && !name.Contains('\'')) return "Valley of " + name[..^7];
        if (raw.EndsWith("_Lower") || raw.EndsWith("_Upper")) return $"{name[^5..]} {name[..^6]}";
        return name;
    }

    private List<Place>? _places;

    public async Task<List<Place>> Places() => _places ??=
        [.. (await Run("SELECT id,name,lat,lon,region,description FROM places", ToPlace)).OrderBy(p => p.Name, StringComparer.OrdinalIgnoreCase)];

    /// <summary>How many verses name each place.</summary>
    public async Task<Dictionary<int, int>> PlaceCounts() => (await Run(
        "SELECT place, COUNT(*) FROM place_refs GROUP BY place", r => (r.GetInt32(0), r.GetInt32(1)))).ToDictionary(p => p.Item1, p => p.Item2);

    /// <summary>Places mentioned in a verse, or in the whole chapter when the verse number is 0.</summary>
    public Task<List<Place>> PlacesIn(int verseId) => Run(
        "SELECT p.id,p.name,p.lat,p.lon,p.region,p.description FROM place_refs r JOIN places p ON p.id=r.place " +
        "WHERE r.book=$0 AND r.chapter=$1 AND ($2=0 OR r.verse=$2) GROUP BY p.id ORDER BY p.name",
        ToPlace, Ref.Book(verseId), Ref.Chapter(verseId), Ref.Number(verseId));

    public async Task<HashSet<int>> VersesWithPlaces(ChapterRef c) => (await Run(
        "SELECT DISTINCT verse FROM place_refs WHERE book=$0 AND chapter=$1", r => r.GetInt32(0), c.Book, c.Chapter)).ToHashSet();

    public Task<List<Verse>> PlaceVerses(int place, int limit = 400) => Run(
        "SELECT v.book,v.chapter,v.verse,v.text FROM place_refs r JOIN verses v ON v.book=r.book AND v.chapter=r.chapter AND v.verse=r.verse " +
        $"WHERE r.place=$0 GROUP BY v.id ORDER BY v.id LIMIT {limit}", ToVerse, place);

    // ------------------------------------------------------------ Versions

    public Task<List<VersionInfo>> Versions() => Run("SELECT id,code,name,about FROM versions ORDER BY id",
        r => new VersionInfo(r.GetInt32(0), r.GetString(1), r.GetString(2), r.GetString(3)));

    /// <summary>Another version's text for the given verses.</summary>
    public async Task<Dictionary<int, AltVerse>> AltVerses(int version, IReadOnlyCollection<int> ids)
    {
        if (ids.Count == 0) return [];
        var list = string.Join(',', ids);
        var diffs = (await Run($"SELECT id,words,missing FROM keydiff WHERE version=$0 AND id IN ({list})",
            r => (Id: r.GetInt32(0), Words: r.GetString(1), Missing: r.GetInt32(2) == 1), version)).ToDictionary(d => d.Id);
        var rows = (await Run($"SELECT id,text FROM alt WHERE version=$0 AND id IN ({list})",
            r => (Id: r.GetInt32(0), Text: r.GetString(1)), version)).ToDictionary(d => d.Id, d => d.Text);
        return ids.Distinct().ToDictionary(id => id, id =>
        {
            var text = rows.GetValueOrDefault(id, "");
            var has = diffs.TryGetValue(id, out var d);
            return new AltVerse(id, text, has ? d.Words.Split(',', StringSplitOptions.RemoveEmptyEntries) : [],
                (has && d.Missing) || string.IsNullOrWhiteSpace(text));
        });
    }

    /// <summary>Verses where a version leaves out a KJV key word ("" = whole verses left out).</summary>
    public Task<List<int>> Changes(int version, string word) => word.Length == 0
        ? Run("SELECT id FROM keydiff WHERE version=$0 AND missing=1 ORDER BY id", r => r.GetInt32(0), version)
        : Run("SELECT id FROM keydiff WHERE version=$0 AND (','||words||',') LIKE $1 ORDER BY id", r => r.GetInt32(0), version, $"%,{word},%");

    public async Task<Dictionary<string, int>> ChangeCounts(int version)
    {
        var counts = new Dictionary<string, int>();
        foreach (var (words, missing) in await Run("SELECT words,missing FROM keydiff WHERE version=$0", r => (r.GetString(0), r.GetInt32(1)), version))
        {
            if (missing == 1) counts[""] = counts.GetValueOrDefault("") + 1;
            foreach (var w in words.Split(',', StringSplitOptions.RemoveEmptyEntries)) counts[w] = counts.GetValueOrDefault(w) + 1;
        }
        return counts;
    }

    // ------------------------------------------------------------ Webster's 1828

    private static readonly (string Suffix, string Replacement)[] Endings =
    [
        ("eth", ""), ("eth", "e"), ("est", ""), ("est", "e"), ("ed", ""), ("ed", "e"), ("ies", "y"), ("es", ""), ("s", ""), ("ing", ""), ("ing", "e"),
    ];

    /// <summary>The Webster's headword for a word as it appears in the KJV (abaseth to abase).</summary>
    public async Task<string?> WebsterHeadword(string raw)
    {
        var w = new string(raw.ToLowerInvariant().Where(c => char.IsLetter(c) || c == '-').ToArray());
        if (w.Length == 0) return null;
        var candidates = new List<string> { w };
        candidates.AddRange(await Run("SELECT root FROM webster_form WHERE form=$0", r => r.GetString(0), w));
        candidates.AddRange(Endings.Where(e => w.EndsWith(e.Suffix) && w.Length > e.Suffix.Length + 2).Select(e => w[..^e.Suffix.Length] + e.Replacement));
        foreach (var c in candidates.Distinct())
            if ((await Run("SELECT 1 FROM webster WHERE word=$0 LIMIT 1", r => 1, c)).Count > 0) return c;
        return null;
    }

    public Task<List<WebsterSense>> Webster(string word) => Run("SELECT word,pos,etym,sense,def FROM webster WHERE word=$0 ORDER BY id",
        r => new WebsterSense(r.GetString(0), r.GetString(1), r.GetString(2), r.GetInt32(3), r.GetString(4)), word.ToLowerInvariant());

    /// <summary>Headwords starting with the text or, when none do, headwords whose definitions contain it.</summary>
    public async Task<List<WebsterHit>> SearchWebster(string raw, int limit = 200)
    {
        var q = raw.Trim().ToLowerInvariant();
        if (q.Length == 0) return [];
        if (!q.Contains(' '))
        {
            var heads = await Run($"SELECT word,def FROM webster WHERE word >= $0 AND word < $1 AND sense=1 ORDER BY word LIMIT {limit}",
                r => new WebsterHit(r.GetString(0), r.GetString(1)), q, q + "\uffff");
            if (heads.Count > 0) return heads;
        }
        var match = string.Join(' ', Regex.Matches(q, @"[\p{L}\p{N}]{2,}").Select(m => m.Value));
        if (match.Length == 0) return [];
        return (await Run($"SELECT w.word,w.def FROM webster_fts f JOIN webster w ON w.id=f.docid WHERE webster_fts MATCH $0 LIMIT {limit}",
            r => new WebsterHit(r.GetString(0), r.GetString(1)), match)).DistinctBy(h => h.Word).ToList();
    }

    // ------------------------------------------------------------ Timeline and journeys

    private List<TimelineItem>? _timeline;
    private List<Journey>? _journeys;

    /// <summary>Every timeline item, oldest first.</summary>
    public async Task<List<TimelineItem>> Timeline() => _timeline ??= await Run(
        "SELECT id,kind,title,start,end,verse,place,note,tag,w_start,w_end FROM tl_item ORDER BY start, id",
        r => new TimelineItem(r.GetInt32(0), r.GetString(1), r.GetString(2), r.GetDouble(3), r.GetDouble(4), r.GetInt32(5), r.GetInt32(6),
            r.GetString(7), r.GetString(8), r.GetDouble(9), r.GetDouble(10)));

    /// <summary>Timeline events told in this chapter, in the order they happened.</summary>
    public async Task<List<TimelineItem>> TimelineFor(ChapterRef c)
    {
        var lo = Ref.Verse(c.Book, c.Chapter, 0);
        var ids = (await Run("SELECT DISTINCT item FROM tl_verse WHERE verse BETWEEN $0 AND $1", r => r.GetInt32(0), lo, lo + 999)).ToHashSet();
        return (await Timeline()).Where(t => ids.Contains(t.Id)).ToList();
    }

    public async Task<List<Journey>> Journeys() => _journeys ??= await Run(
        "SELECT id,name,about,color,start,end,verse FROM journey ORDER BY start, id",
        r => new Journey(r.GetInt32(0), r.GetString(1), r.GetString(2), r.GetString(3), r.GetDouble(4), r.GetDouble(5), r.GetInt32(6)));

    public Task<List<JourneyStop>> JourneyStops(int journey) => Run(
        "SELECT seq,name,lat,lon,verse,place,note FROM journey_stop WHERE journey=$0 ORDER BY seq",
        r => new JourneyStop(r.GetInt32(0), r.GetString(1), r.GetDouble(2), r.GetDouble(3), r.GetInt32(4), r.GetInt32(5), r.GetString(6)), journey);

    public async Task<List<Journey>> JourneysFor(ChapterRef c)
    {
        var lo = Ref.Verse(c.Book, c.Chapter, 0);
        var ids = (await Run("SELECT DISTINCT journey FROM journey_stop WHERE verse BETWEEN $0 AND $1", r => r.GetInt32(0), lo, lo + 999)).ToHashSet();
        return (await Journeys()).Where(j => ids.Contains(j.Id)).ToList();
    }

    // ------------------------------------------------------------ Daily verse

    public Task<Verse?> VerseOfTheDay(DateOnly date)
    {
        var epochDay = date.DayNumber - new DateOnly(1970, 1, 1).DayNumber;
        var n = DailyVerses.Length;
        return Verse(DailyVerses[(epochDay % n + n) % n]);
    }

    private static readonly int[] DailyVerses =
    [
        43003016, 19023001, 20003005, 23040031, 45008028, 50004013, 24029011, 6001009, 19046001, 40011028, 45012002, 49002008,
        58011001, 19119105, 46013013, 48005022, 43014006, 62001009, 19027001, 23041010, 40006033, 45005008, 47005017, 55001007,
        19037004, 25003022, 43016033, 59001005, 50004006, 19091001, 40005016, 45010009, 19034008, 20018010, 43001001, 58004016,
        19118024, 23026003, 51003023, 60005007, 44001008, 5031006, 19139014, 40028019, 45015013, 43015013, 33006008, 19121001,
        49006010, 66021004, 19103001, 41010027, 52005018, 20016003, 42001037, 19016011, 18019025, 43011025, 54006012, 19051010,
    ];

    // ------------------------------------------------------------ Plumbing

    private static Verse ToVerse(SqliteDataReader r) => new(r.GetInt32(0), r.GetInt32(1), r.GetInt32(2), r.GetString(3));

    private Task<List<T>> Run<T>(string sql, Func<SqliteDataReader, T> map, params object[] args) => Task.Run(() => Query(sql, map, args));

    private List<T> Query<T>(string sql, Func<SqliteDataReader, T> map, params object[] args)
    {
        using var db = new SqliteConnection(_connection);
        db.Open();
        using var cmd = db.CreateCommand();
        cmd.CommandText = sql;
        for (var i = 0; i < args.Length; i++) cmd.Parameters.AddWithValue("$" + i, args[i]);
        using var r = cmd.ExecuteReader();
        var rows = new List<T>();
        while (r.Read()) rows.Add(map(r));
        return rows;
    }
}
