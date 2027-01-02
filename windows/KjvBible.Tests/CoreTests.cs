using System.Formats.Tar;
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

/// <summary>The downloaded recordings.</summary>
public sealed class AudioTests
{
    [Fact]
    public void ReadsTheListOfAVoice()
    {
        var folder = Directory.CreateTempSubdirectory("kjv-audio").FullName;
        try
        {
            Directory.CreateDirectory(Path.Combine(folder, "heart"));
            File.WriteAllText(Path.Combine(folder, "heart", "index.json"), """{"chapters":{"43-3":{"seconds":12.5,"verses":[1.5,4,9.25]},"43-4":{"seconds":3,"verses":[1]}}}""");
            var library = new AudioLibrary(folder);
            var chapters = library.Chapters(Voice.Get("heart"));
            Assert.Equal(2, chapters.Count);
            var john = chapters[new ChapterRef(43, 3)];
            Assert.Equal((12.5, 9.25), (john.Seconds, john.StartOf(3)));
            Assert.Equal(Path.Combine(folder, "heart", "43-003.webm"), library.File(Voice.Get("heart"), john));
            Assert.Empty(library.Chapters(Voice.Get("george")));
        }
        finally
        {
            Directory.Delete(folder, recursive: true);
        }
    }

    [Fact]
    public void UnpacksAVoice()
    {
        var root = Directory.CreateTempSubdirectory("kjv-audio").FullName;
        try
        {
            var library = new AudioLibrary(root);
            var voice = Voice.Get("michael");
            var chapter = new byte[70_000];
            new Random(1).NextBytes(chapter);
            var list = """{"chapters":{"43-3":{"seconds":12.5,"verses":[1.5,4]}}}"""u8.ToArray();

            byte[] Tar(params (string Name, byte[] Data)[] files)
            {
                var data = new MemoryStream();
                using (var writer = new TarWriter(data, TarEntryFormat.Ustar, leaveOpen: true))
                    foreach (var (name, bytes) in files) writer.WriteEntry(new UstarTarEntry(TarEntryType.RegularFile, name) { DataStream = new MemoryStream(bytes) });
                return data.ToArray();
            }

            var whole = Tar(("43-003.webm", chapter), ("index.json", list));
            File.WriteAllBytes(library.Tar(voice), whole);
            library.Unpack(voice);
            Assert.True(library.Has(voice));
            Assert.Equal(chapter, File.ReadAllBytes(library.File(voice, library.Chapters(voice)[new ChapterRef(43, 3)])));
            Assert.Equal(["michael"], Directory.GetFileSystemEntries(root).Select(Path.GetFileName));
            library.Delete(voice);
            Assert.False(library.Has(voice));

            // Damaged files are thrown away.
            foreach (var bad in new[] { [], whole[..300], whole[..40_000], whole[..71_000], Tar(("43-003.webm", chapter)), Tar(("../index.json", list)), new byte[5000].Select(_ => (byte)'<').ToArray() })
            {
                File.WriteAllBytes(library.Tar(voice), bad);
                Assert.Throws<InvalidDataException>(() => library.Unpack(voice));
                Assert.Empty(Directory.GetFileSystemEntries(root));
            }
        }
        finally
        {
            Directory.Delete(root, recursive: true);
        }
    }

    [Fact]
    public void KnowsTheVerse()
    {
        var c = new ChapterAudio(new ChapterRef(43, 3), 12.5, [1.5, 4, 9.25]);
        Assert.Equal([1, 1, 2, 3], new[] { 0, 3.9, 4, 12 }.Select(c.VerseAt));
        Assert.Equal([0, 4, 9.25], new[] { 1, 2, 3 }.Select(c.StartOf));
    }
}

public class TransferTests
{
    /// <summary>Serves one file in pieces, hanging up after each; with no pieces left, it can't be reached.</summary>
    private sealed class Poor(byte[] data, params int[] pieces) : HttpMessageHandler
    {
        private int _next;
        public List<long?> Asked { get; } = [];

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken stop)
        {
            var from = request.Headers.Range?.Ranges.Single().From;
            Asked.Add(from);
            if (_next >= pieces.Length) throw new HttpRequestException("No such host is known.");
            var start = (int)(from ?? 0);
            var content = new StreamContent(new Cut(data[start..Math.Min(data.Length, start + pieces[_next++])], data.Length - start));
            content.Headers.ContentLength = data.Length - start;
            return Task.FromResult(new HttpResponseMessage(from == null ? System.Net.HttpStatusCode.OK : System.Net.HttpStatusCode.PartialContent) { Content = content });
        }
    }

    /// <summary>Fails the way a dropped connection does once it has given what it has.</summary>
    private sealed class Cut(byte[] data, int promised) : MemoryStream(data)
    {
        public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken stop = default) =>
            Position == Length && Length < promised ? throw new IOException("The response ended prematurely.") : base.ReadAsync(buffer, stop);
    }

    private static readonly TimeSpan[] NoWaits = [TimeSpan.Zero, TimeSpan.Zero];
    private static readonly byte[] Data = [.. Enumerable.Range(0, 5000).Select(i => (byte)(i * 7))];
    private readonly string _file = Path.Combine(Directory.CreateTempSubdirectory("kjv-transfer").FullName, "voice.tar");

    private Task Fetch(HttpMessageHandler server) => Transfer.Fetch(new HttpClient(server), "http://test/voice.tar", _file, 0, (_, _) => { }, default, NoWaits);

    [Fact]
    public async Task CarriesOnWhenTheConnectionDrops()
    {
        // More drops than tries in a row, each after some of the file came.
        var server = new Poor(Data, 1000, 1000, 1000, 1000, 1000);
        await Fetch(server);
        Assert.Equal(Data, File.ReadAllBytes(_file));
        Assert.Equal([null, 1000, 2000, 3000, 4000], server.Asked);
        Assert.False(File.Exists(_file + ".part"));
    }

    [Fact]
    public async Task GivesUpInTheEndAndCarriesOnNextTime()
    {
        var server = new Poor(Data, 1000);
        await Assert.ThrowsAsync<HttpRequestException>(() => Fetch(server));
        Assert.Equal([null, 1000, 1000], server.Asked);
        server = new Poor(Data, 5000);
        await Fetch(server);
        Assert.Equal([1000], server.Asked);
        Assert.Equal(Data, File.ReadAllBytes(_file));
    }
}
