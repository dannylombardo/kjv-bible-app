using System.Runtime.InteropServices;
using System.Runtime.InteropServices.WindowsRuntime;
using KjvBible.Core;
using KjvBible.Pages;
using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Windows.Graphics.Imaging;
using Windows.Storage.Streams;

namespace KjvBible;

/// <summary>
/// Opens every page the way a user would, takes pictures and checks what is on screen, for the build on GitHub.
/// Runs only when KJV_SELFTEST names a folder for the pictures; KJV_DATA keeps it away from real bookmarks.
/// </summary>
internal static class SelfTest
{
    private static string _folder = "";
    private static readonly List<string> Failures = [];

    public static void RunIfAsked()
    {
        if (Environment.GetEnvironmentVariable("KJV_SELFTEST") is not { Length: > 0 } folder || Environment.GetEnvironmentVariable("KJV_DATA") == null) return;
        _folder = Directory.CreateDirectory(folder).FullName;
        Resources();
        SilentRecording(); // before anything asks for the narrator, which looks for its recordings once
        Ui.Run(async () =>
        {
            try
            {
                await Pages();
            }
            catch (Exception e)
            {
                Failures.Add(e.ToString());
            }
            if (File.Exists(AppFolders.LogFile)) Failures.Add("The app logged problems:\n" + File.ReadAllText(AppFolders.LogFile));
            Say(Failures.Count == 0 ? "PASSED" : "FAILED\n" + string.Join("\n\n", Failures));
            App.Settings.Save();
            Environment.Exit(Failures.Count == 0 ? 0 : 1);
        });
    }

    private static void Say(string text) => File.AppendAllText(Path.Combine(_folder, "report.txt"), text + "\n");

    private static void Check(string what, bool ok)
    {
        Say($"{(ok ? "ok  " : "FAIL")} {what}");
        if (!ok) Failures.Add(what);
    }

    private static async Task Open(string picture, Route route, Func<Task>? then = null, int wait = 1200)
    {
        App.Window.Go(route);
        await Task.Delay(wait);
        if (then != null)
        {
            await then();
            await Task.Delay(900);
        }
        Lists(App.Window.Root, picture);
        await Picture(picture);
    }

    /// <summary>Every list with items must show rows.</summary>
    private static void Lists(DependencyObject from, string page)
    {
        if (from is RowList list && list.ActualHeight > 50)
        {
            var (items, rows, filled) = list.Describe();
            Check($"{page}: list of {items}, {filled} of {rows} rows filled, {list.FirstRow}", items == 0 || filled > 0);
        }
        for (var i = 0; i < Microsoft.UI.Xaml.Media.VisualTreeHelper.GetChildrenCount(from); i++) Lists(Microsoft.UI.Xaml.Media.VisualTreeHelper.GetChild(from, i), page);
    }

    /// <summary>A style that is missing or broken shows up here by name, not as a crash on some page.</summary>
    private static void Resources()
    {
        string[] keys = ["BodyTextBlockStyle", "TextFillColorSecondaryBrush", "AccentButtonStyle", "Body", "Strong", "Title", "Subtitle", "Secondary", "Caption", "Accent",
            "Critical", "Section", "Original", "Card", "AccentCard", "ChangedCard", "Badge", "CriticalBadge", "Pane", "Divider", "Popup", "AccentIcon",
            "CardButton", "QuietButton", "Link", "Row", "TextOnAccentFillColorPrimaryBrush", "SystemAccentColorLight2"];
        foreach (var key in keys)
        {
            try
            {
                _ = Application.Current.Resources[key];
            }
            catch (Exception e)
            {
                Check($"Resource {key}: {e.Message}", false);
            }
        }
        Say($"     {Application.Current.Resources.MergedDictionaries.Count} dictionaries, {string.Join(", ", Application.Current.Resources.MergedDictionaries.Select(d => $"{d.Source} {d.Count}"))}");
    }

    /// <summary>A silent John 3 with a verse every 8 seconds, in place of the app's own recordings.</summary>
    private static void SilentRecording()
    {
        var root = Path.Combine(AppFolders.Local, "silence");
        var folder = Directory.CreateDirectory(Path.Combine(root, "heart")).FullName;
        File.Copy(Path.Combine(AppContext.BaseDirectory, "Assets", "silence.webm"), Path.Combine(folder, "43-003.webm"), overwrite: true);
        var verses = string.Join(',', Enumerable.Range(0, 36).Select(i => i * 8 + 2));
        File.WriteAllText(Path.Combine(folder, "index.json"), "{\"chapters\":{\"43-3\":{\"seconds\":298,\"verses\":[" + verses + "]}}}");
        var other = Directory.CreateDirectory(Path.Combine(root, "george")).FullName;
        File.WriteAllText(Path.Combine(other, "index.json"), """{"chapters":{"43-1":{"seconds":1,"verses":[0]}}}""");
        Environment.SetEnvironmentVariable("KJV_VOICES", root);
    }

    /// <summary>Without a voice, Listen offers them. With KJV_SELFTEST_VOICE, one is really downloaded and read with.</summary>
    private static async Task Voices()
    {
        var n = App.Narrator;
        foreach (var file in n.Voices) n.Delete(file);
        n.Play(new ChapterRef(43, 3), 16);
        await Task.Delay(1200);
        Check($"Listen asks for a voice first: {n.Problem}", n.State == Reading.Failed && n.Problem.StartsWith("Download a voice"));
        var panels = Microsoft.UI.Xaml.Media.VisualTreeHelper.GetOpenPopupsForXamlRoot(App.Window.Root.XamlRoot);
        Check("The voices to download are shown", panels.Count > 0);
        await Picture("voices");
        if (Environment.GetEnvironmentVariable("KJV_SELFTEST_VOICE") != null)
        {
            var michael = n.Voices[1];
            await Ai.ModelStore.Download(michael);
            Check("Michael is downloaded", michael.Ready && !File.Exists(michael.File));
            Check("The request for a voice is gone", n.State == Reading.Off);
            n.Play(new ChapterRef(43, 3), 16);
            await Task.Delay(4000);
            Check($"Michael reads John 3:16 ({n.State} {n.Problem} at {n.At:0.0})", n.State == Reading.Playing && n.Voice == michael.Voice && n.Verse >= 16);
            n.Delete(michael);
        }
        foreach (var p in panels) p.IsOpen = false;
        n.Stop();
    }

    private static async Task Pages()
    {
        var window = App.Window;
        await Task.Delay(2500);
        window.AppWindow.MoveAndResize(new(10, 10, 1400, 900));

        App.User.SetHighlight([43003016], 0);
        App.User.SetHighlight([19023001, 19023002], 2);
        App.User.SetHighlight([43003003], 1);
        App.User.ToggleBookmarks([45008028, 20003005]);
        App.User.SaveNote(App.User.NewNoteId(), 43003016, 43003016, "The gospel in one verse", "Loved, gave, believeth, have. Compare Romans 5:8.");
        var sizes = await App.Bible.ChapterSizes();
        App.User.AddPlan("New Testament in 90 days", "", DateOnly.FromDateTime(DateTime.Now),
            PlanBuilder.Spread(App.Bible.Chapters.Where(c => c.Book >= 40).ToList(), c => sizes[c], 90));

        await Open("home", new HomeRoute());
        await Open("read", new ReadRoute(43003016), () =>
        {
            var view = window.Page<ReadPage>()!.Active;
            var (verses, runs, probe) = view.Page.Describe();
            Say($"     John 3: {verses} verses, {runs} runs, {probe}");
            Check("John 3 has 36 verses", verses == 36);
            Check("A word under the pointer is found", probe.Split(' ')[0] == probe.Split(' ')[^1]);
            return Task.CompletedTask;
        }, 2500);
        await Open("read-word", new ReadRoute(43001001), () =>
        {
            window.Page<ReadPage>()!.Active.Page.TestWordCard();
            return Task.CompletedTask;
        }, 2000);
        Check("The word card opens", window.Page<ReadPage>()!.Active.Page.WordCardOpen);
        await Open("listen", new ReadRoute(43003000), () =>
        {
            App.Narrator.SetSpeed(1.5);
            App.Narrator.Play(new ChapterRef(43, 3), 16);
            return Task.CompletedTask;
        });
        await Task.Delay(2500);
        var (at, verse) = (App.Narrator.At, App.Narrator.Verse);
        Check($"Verse 16 is read aloud ({App.Narrator.State} {App.Narrator.Problem} at {at:0.0}, verse {verse})", App.Narrator.State == Reading.Playing && verse == 16 && at > 122.5);
        Check("The verse being read is marked", window.Page<ReadPage>()!.Active.Page.ReadingVerse == 43003016);
        await Picture("listen-along");
        await Task.Delay(2000);
        Check($"It reads at 1.5 times the speed ({App.Narrator.At - at:0.0} seconds went by)", App.Narrator.At - at is > 2.2 and < 9);
        App.Narrator.SetVoice(Voice.Get("george"));
        await Task.Delay(1500);
        Check($"A chapter that isn't recorded says so: {App.Narrator.Problem}", App.Narrator.Problem == "George hasn't recorded John 3 yet.");
        App.Narrator.Stop();
        App.Narrator.SetVoice(Voice.All[0]);
        App.Narrator.SetSpeed(1);
        await Voices();
        await Open("read-refs", new ReadRoute(1001001), () =>
        {
            var reader = window.Page<ReadPage>()!;
            reader.Active.Study.Open("refs");
            return Task.CompletedTask;
        }, 2000);
        await Open("read-compare", new ReadRoute(54003016), () =>
        {
            window.Page<ReadPage>()!.Active.Study.Open("compare");
            return Task.CompletedTask;
        }, 2000);
        await Open("search", new SearchRoute("blood of christ"));
        await Open("concordance", new ConcordanceRoute("charity"));
        await Open("strongs", new StrongsRoute("G0026"));
        await Open("dictionary", new DictionaryRoute("conversation"));
        await Open("compare", new CompareRoute(44008037));
        await Open("defense", new DefenseRoute());
        await Open("timeline", new TimelineRoute(), wait: 2000);
        var king = (await App.Bible.Timeline()).First(i => i.Title == "Hezekiah" && i.Kind == "judah");
        await Open("timeline-item", new TimelineRoute(king.Id), wait: 2500);
        await Open("timeline-books", new TimelineRoute(), () =>
        {
            window.Page<TimelinePage>()!.SelectView(3);
            return Task.CompletedTask;
        });
        await Open("atlas", new AtlasRoute(), async () =>
        {
            for (var i = 0; i < 60 && !window.Page<AtlasPage>()!.MapState.StartsWith("drawn"); i++) await Task.Delay(500);
            Say("     Map: " + window.Page<AtlasPage>()!.MapState);
            Check("The map draws", window.Page<AtlasPage>()!.MapState.StartsWith("drawn"));
        });
        var jerusalem = (await App.Bible.Places()).First(p => p.Name == "Jerusalem");
        await Open("atlas-place", new AtlasRoute(Place: jerusalem.Id), wait: 5000);
        var paul = (await App.Bible.Journeys()).First(j => j.Name.Contains("second"));
        await Open("atlas-journey", new AtlasRoute(Journey: paul.Id), wait: 5000);
        await Open("ask-setup", new AskRoute());
        await Open("ask-answer", new AskRoute(), () => window.Page<AskPage>()!.TestAnswer("What does the Bible say about the blood of Jesus?",
            "The KJV says we are **redeemed by the blood of Christ**:\n- \"In whom we have redemption through his blood\" (Colossians 1:14)\n- \"without shedding of blood is no remission\" (Hebrews 9:22)"));
        await Open("saved", new SavedRoute());
        await Open("notes", new NotesRoute());
        await Open("plans", new PlansRoute(App.User.Plans[0].Id));
        await Open("settings", new SettingsRoute());

        App.Settings.Update(s => s.Theme = "dark");
        await Open("dark-home", new HomeRoute());
        await Open("dark-read", new ReadRoute(19023001), wait: 2000);
        await Open("dark-timeline", new TimelineRoute(), () =>
        {
            window.Page<TimelinePage>()!.SelectView(0);
            return Task.CompletedTask;
        });
        await Open("dark-atlas", new AtlasRoute(), wait: 6000);

        App.Settings.Update(s => { s.Theme = "light"; s.Page = "sepia"; s.Font = "fell"; s.Paragraphs = true; s.StudyPane = false; });
        window.AppWindow.MoveAndResize(new(10, 10, 760, 820));
        await Open("narrow-read", new ReadRoute(1001001), wait: 2000);
        await Open("narrow-home", new HomeRoute());

        if (Environment.GetEnvironmentVariable("KJV_SELFTEST_MODEL") is { Length: > 0 }) await Ask();
    }

    /// <summary>Downloads the small model and asks it something, to see the whole assistant work.</summary>
    private static async Task Ask()
    {
        var model = Ai.AiModel.All[0];
        await Ai.ModelStore.Download(model);
        Check("The model downloads", model.Ready);
        using var assistant = new Ai.Assistant();
        var clock = System.Diagnostics.Stopwatch.StartNew();
        await assistant.Load(model);
        Say($"     Loaded in {clock.Elapsed.TotalSeconds:0} s");
        const string question = "What does John 3:16 say about eternal life?";
        var found = await App.Grounder.Ground(question, 0);
        clock.Restart();
        var answer = "";
        var first = 0.0;
        await foreach (var text in assistant.Ask(question, found.Context, [], CancellationToken.None))
        {
            if (first == 0) first = clock.Elapsed.TotalSeconds;
            answer = text;
        }
        Say($"     First words after {first:0} s, done after {clock.Elapsed.TotalSeconds:0} s:\n{answer}");
        Check("The model answers", answer.Length > 40);
    }

    // ------------------------------------------------------------ Pictures

    [StructLayout(LayoutKind.Sequential)]
    private struct Info
    {
        public int Size, Width, Height;
        public short Planes, Bits;
        public int Compression, ImageSize, X, Y, Used, Important;
    }

    [DllImport("user32.dll")] private static extern nint GetDC(nint window);
    [DllImport("user32.dll")] private static extern int ReleaseDC(nint window, nint dc);
    [DllImport("gdi32.dll")] private static extern nint CreateCompatibleDC(nint dc);
    [DllImport("gdi32.dll")] private static extern nint CreateDIBSection(nint dc, ref Info info, uint usage, out nint bits, nint section, uint offset);
    [DllImport("gdi32.dll")] private static extern nint SelectObject(nint dc, nint item);
    [DllImport("gdi32.dll")] private static extern bool BitBlt(nint to, int x, int y, int w, int h, nint from, int fromX, int fromY, uint operation);
    [DllImport("gdi32.dll")] private static extern bool DeleteObject(nint item);
    [DllImport("gdi32.dll")] private static extern bool DeleteDC(nint dc);

    /// <summary>Copies the window from the screen, so the title bar, Mica and the map are in the picture.</summary>
    private static async Task Picture(string name)
    {
        var (at, size) = (App.Window.AppWindow.Position, App.Window.AppWindow.Size);
        var info = new Info { Size = 40, Width = size.Width, Height = -size.Height, Planes = 1, Bits = 32 };
        var screen = GetDC(0);
        var memory = CreateCompatibleDC(screen);
        var bitmap = CreateDIBSection(screen, ref info, 0, out var bits, 0, 0);
        var old = SelectObject(memory, bitmap);
        BitBlt(memory, 0, 0, size.Width, size.Height, screen, at.X, at.Y, 0x40CC0020);
        var pixels = new byte[size.Width * size.Height * 4];
        Marshal.Copy(bits, pixels, 0, pixels.Length);
        SelectObject(memory, old);
        DeleteObject(bitmap);
        DeleteDC(memory);
        _ = ReleaseDC(0, screen);

        using var stream = new InMemoryRandomAccessStream();
        var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.JpegEncoderId, stream, new BitmapPropertySet
        {
            ["ImageQuality"] = new BitmapTypedValue(0.8f, Windows.Foundation.PropertyType.Single),
        });
        encoder.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Ignore, (uint)size.Width, (uint)size.Height, 96, 96, pixels);
        await encoder.FlushAsync();
        stream.Seek(0);
        var data = new byte[stream.Size];
        await stream.ReadAsync(data.AsBuffer(), (uint)data.Length, InputStreamOptions.None);
        await File.WriteAllBytesAsync(Path.Combine(_folder, name + ".jpg"), data);
        Say("     Picture " + name);
    }
}
