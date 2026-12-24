using KjvBible.Core;
using Xunit;

namespace KjvBible.Tests;

/// <summary>Unpacks the Bible database the apps share, once for all tests.</summary>
public sealed class BibleFixture
{
    public BibleStore Bible { get; }

    public BibleFixture()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (!File.Exists(Path.Combine(dir.FullName, "app/src/main/assets/bible.dat"))) dir = dir.Parent!;
        var path = Path.Combine(Path.GetTempPath(), "kjv-tests-bible.db");
        using (var gz = new System.IO.Compression.GZipStream(
            File.OpenRead(Path.Combine(dir.FullName, "app/src/main/assets/bible.dat")), System.IO.Compression.CompressionMode.Decompress))
        using (var file = File.Create(path)) gz.CopyTo(file);
        Bible = new BibleStore(path);
    }
}

[CollectionDefinition("Bible")]
public sealed class BibleCollection : ICollectionFixture<BibleFixture>;

[Collection("Bible")]
public sealed class BibleTests(BibleFixture fixture)
{
    private readonly BibleStore _bible = fixture.Bible;

    [Theory]
    [InlineData("John 3:16", 43003016)]
    [InlineData("jn 3 16", 43003016)]
    [InlineData("1 cor 13", 46013000)]
    [InlineData("ps 23:1", 19023001)]
    [InlineData("Song of Solomon 2:1", 22002001)]
    [InlineData("Romans 8:28-30", 45008028)]
    [InlineData("John 99", null)]
    [InlineData("grace", null)]
    public void ParsesReferences(string text, int? expected) => Assert.Equal(expected, _bible.ParseReference(text));

    [Fact]
    public async Task ReadsChapterWithMarkup()
    {
        var john3 = new ChapterRef(43, 3);
        var verses = await _bible.Chapter(john3);
        Assert.Equal(36, verses.Count);
        Assert.StartsWith("For God so loved the world", verses[15].Text);
        var tokens = (await _bible.Markup(john3))[16];
        Assert.Equal(verses[15].Text, string.Join(' ', tokens.Select(t => t.Word)));
        Assert.All(tokens, t => Assert.True(t.Red));
    }

    [Fact]
    public async Task SearchesWordsAndPhrases()
    {
        Assert.Contains(await _bible.Search("\"born again\""), v => v.Id == 43003003);
        Assert.All(await _bible.Search("grace", testament: 1), v => Assert.True(v.Book >= 40));
        Assert.Empty(await _bible.Search("  '' "));
    }

    [Fact]
    public async Task StudiesWords()
    {
        Assert.Equal("ἀγάπη".Normalize(), (await _bible.Lexicon("G0026"))!.Lemma.Normalize());
        Assert.Contains(await _bible.Renderings("G0026"), r => r.English == "charity");
        Assert.Contains(await _bible.StrongsHits("G0026"), h => h.Verse.Id == 46013013);
        Assert.Single(await _bible.SearchLexicon("h430"));
        Assert.Equal("abase", await _bible.WebsterHeadword("abaseth"));
        Assert.NotEmpty(await _bible.CrossRefs(43003016));
        Assert.Contains("Verb · aorist · active · indicative", Morph.Describe("V-AAI-3S"));
        Assert.Contains("Qal", Morph.Describe("HVqp3ms"));
        Assert.StartsWith("Adjective · nominative", Morph.Describe("A-NSM"));
    }

    [Fact]
    public async Task ComparesVersions()
    {
        var alt = await _bible.AltVerses(1, [51001014, 44008037]);
        Assert.Contains("blood", alt[51001014].Dropped);
        Assert.True(alt[44008037].Missing);
        var kjv = (await _bible.Verse(51001014))!.Text;
        Assert.Contains(WordDiff.Compare(kjv, alt[51001014].Text, alt[51001014].Dropped), s => s is { Text: "blood", Marked: true });
        Assert.Equal(kjv, string.Concat(WordDiff.Compare(kjv, alt[51001014].Text).Select(s => s.Text)));
        foreach (var d in DefenseContent.Topics.SelectMany(t => t.Verses)) Assert.NotNull(await _bible.Verse(d.Id));
    }

    [Fact]
    public async Task LoadsAtlasAndTimeline()
    {
        Assert.Contains(await _bible.PlacesIn(40002001), p => p.Name.StartsWith("Bethlehem"));
        Assert.True((await _bible.Timeline()).Count > 500);
        var journeys = await _bible.Journeys();
        Assert.Equal(19, journeys.Count);
        Assert.NotEmpty(await _bible.JourneyStops(journeys[0].Id));
        Assert.Equal("975–958 BC", Years.Span(-974, -957));
        Assert.NotNull(await _bible.VerseOfTheDay(new DateOnly(2026, 12, 23)));
    }

    [Fact]
    public void LabelsVerses()
    {
        Assert.Equal("John 3:16–18, 21", _bible.SetLabel([43003021, 43003017, 43003016, 43003018]));
        Assert.Equal("John 7:53–8:11", _bible.RangeLabel(43007053, 43008011));
    }

    [Fact]
    public async Task BuildsPlansThatCoverEveryChapterOnce()
    {
        var sizes = await _bible.ChapterSizes();
        var year = PlanBuilder.Build("year", _bible.Chapters, c => sizes[c]);
        Assert.Equal(365, year.Count);
        Assert.Equal(_bible.Chapters, year.SelectMany(d => d));
        Assert.Equal(year.SelectMany(d => d), PlanCodec.Decode(PlanCodec.Encode(year)).SelectMany(d => d));
        Assert.Equal("Genesis 1–3", PlanBuilder.Label([new(1, 1), new(1, 2), new(1, 3)], b => _bible.Book(b)!.Name));
    }
}

public sealed class UserTests
{
    [Fact]
    public void KeepsUserDataAcrossRestarts()
    {
        var path = Path.Combine(Directory.CreateTempSubdirectory().FullName, "user.db");
        var today = new DateOnly(2026, 12, 23);
        var user = new UserStore(path);
        user.ToggleBookmarks([43003016, 43003000]);
        user.SetHighlight([43003016, 43003017], 2);
        user.SetHighlight([43003017], null);
        user.SaveNote(5, 43003016, 43003018, " Title ", "Body\n");
        var plan = user.AddPlan("Test", "", today.AddDays(-3), [[new(1, 1)], [new(1, 2)], [new(1, 3)], [new(1, 4)], [new(1, 5)]]);
        user.SetDayDone(plan.Id, 0, true);

        var again = new UserStore(path);
        Assert.Equal(2, again.Bookmarks.Count);
        Assert.Equal(2, again.Highlights[43003016].Color);
        Assert.False(again.Highlights.ContainsKey(43003017));
        Assert.Equal("Title", again.Notes.Single().Title);
        Assert.True(again.NotesByVerse().ContainsKey(43003018));
        Assert.Equal(2, again.Plans.Single().Behind(today));
        again.CatchUp(plan.Id, today);
        Assert.Equal(0, again.Plans.Single().Behind(today));
        again.SaveNote(5, 43003016, 43003018, "", "");
        Assert.Empty(again.Notes);
    }
}

[Collection("Bible")]
public sealed class GroundingTests(BibleFixture fixture)
{
    private readonly Grounder _grounder = new(fixture.Bible);

    [Fact]
    public async Task LooksUpWhatAQuestionIsAbout()
    {
        var g = await _grounder.Ground("What does G26 agape mean in 1 Corinthians 13:4-5?", 0);
        Assert.Equal([46013004, 46013005], g.Verses.Where(v => v.Id is 46013004 or 46013005).Select(v => v.Id));
        Assert.Equal(["G0026"], g.Strongs);
        Assert.Contains((await _grounder.Ground("Where is Bethlehem?", 0)).Places, p => p.Name.StartsWith("Bethlehem"));
        Assert.Contains("conversation", (await _grounder.Ground("What does \"conversation\" mean in the KJV?", 0)).Words);
        Assert.Contains("leave this verse out", (await _grounder.Ground("Do modern versions change this verse?", 44008037)).Context);
    }

    [Fact]
    public void FindsReferencesInText()
    {
        var r = Assert.Single(_grounder.References("He says so (Romans 8:28-30)."));
        Assert.Equal((45008028, 45008030), (r.VerseId, r.End));
    }

    [Theory]
    [InlineData("Olives_Mount", "Mount of Olives")]
    [InlineData("Moriah_Mount", "Mount Moriah")]
    [InlineData("Elah_Valley", "Valley of Elah")]
    [InlineData("King's_Valley", "King's Valley")]
    [InlineData("Red_Sea", "Red Sea")]
    [InlineData("Beth-horon_Lower", "Lower Beth-horon")]
    [InlineData("Jerusalem", "Jerusalem")]
    public void PlaceNamesReadNaturally(string raw, string name) => Assert.Equal(name, BibleStore.PlaceName(raw));
}

/// <summary>Chapters of the audio Bible, from a small web server.</summary>
public sealed class AudioTests : IDisposable
{
    private readonly System.Net.HttpListener _server = new();
    private readonly string _home;
    private readonly string _folder = Directory.CreateTempSubdirectory("kjv-audio").FullName;
    private readonly List<string> _asked = [];
    private readonly Dictionary<string, byte[]> _files = new()
    {
        ["/audio-heart-nt/index.json"] = """{"voice":"af_heart","chapters":{"43-3":{"bytes":5,"seconds":12.5,"verses":[1.5,4,9.25]},"43-4":{"bytes":9,"seconds":3,"verses":[1]}}}"""u8.ToArray(),
        ["/audio-heart-nt/43-003.mp3"] = [1, 2, 3, 4, 5],
        ["/audio-heart-nt/43-004.mp3"] = [1, 2],
    };

    public AudioTests()
    {
        var free = new System.Net.Sockets.TcpListener(System.Net.IPAddress.Loopback, 0);
        free.Start();
        _home = $"http://127.0.0.1:{((System.Net.IPEndPoint)free.LocalEndpoint).Port}";
        free.Stop();
        _server.Prefixes.Add(_home + "/");
        _server.Start();
        _ = Task.Run(async () =>
        {
            while (_server.IsListening)
            {
                var c = await _server.GetContextAsync();
                var path = c.Request.Url!.AbsolutePath;
                lock (_asked) _asked.Add(path);
                if (_files.TryGetValue(path, out var body)) await c.Response.OutputStream.WriteAsync(body);
                else c.Response.StatusCode = 404;
                c.Response.Close();
            }
        });
    }

    public void Dispose()
    {
        _server.Close();
        Directory.Delete(_folder, recursive: true);
    }

    [Fact]
    public async Task DownloadsOnceAndPlaysOffline()
    {
        var heart = Voice.Get("heart");
        var library = new AudioLibrary(_folder, _home);
        var (chapters, reached) = await library.Chapters(heart);
        Assert.True(reached);
        var john = chapters[new ChapterRef(43, 3)];
        Assert.Equal(5, new FileInfo(await library.Fetch(heart, john)).Length);
        await library.Fetch(heart, john);
        Assert.Single(_asked, "/audio-heart-nt/43-003.mp3");
        await Assert.ThrowsAsync<IOException>(() => library.Fetch(heart, chapters[new ChapterRef(43, 4)]));

        var offline = new AudioLibrary(_folder, "http://127.0.0.1:1");
        (chapters, reached) = await offline.Chapters(heart);
        Assert.False(reached);
        Assert.Equal(5, new FileInfo(await offline.Fetch(heart, chapters[new ChapterRef(43, 3)])).Length);
        (chapters, reached) = await offline.Chapters(Voice.Get("george"));
        Assert.Empty(chapters);
    }

    [Fact]
    public void KnowsTheVerse()
    {
        var c = new ChapterAudio(new ChapterRef(43, 3), 5, 12.5, [1.5, 4, 9.25]);
        Assert.Equal([1, 1, 2, 3], new[] { 0, 3.9, 4, 12 }.Select(c.VerseAt));
        Assert.Equal([0, 4, 9.25], new[] { 1, 2, 3 }.Select(c.StartOf));
    }
}
