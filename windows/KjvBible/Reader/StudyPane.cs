using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;

namespace KjvBible.Reader;

/// <summary>Beside the text: the Hebrew or Greek, cross references, versions, places and notes of the picked verse.</summary>
public sealed partial class StudyPane : UserControl
{
    private static readonly (string Key, string Name)[] Views =
        [("words", "Words"), ("refs", "References"), ("compare", "Compare"), ("places", "Places"), ("notes", "Notes")];

    private readonly TextBlock _title = Ui.Text("", "Subtitle");
    private readonly SelectorBar _tabs = new();
    private readonly ContentControl _body = new()
    {
        HorizontalContentAlignment = HorizontalAlignment.Stretch, VerticalContentAlignment = VerticalAlignment.Stretch, IsTabStop = false,
    };
    private int _loading;

    public int VerseId { get; private set; }
    public IReadOnlyList<int> Verses { get; private set; } = [];

    /// <summary>A link to another passage was clicked.</summary>
    public event Action<int>? Navigate;

    public StudyPane()
    {
        foreach (var (key, name) in Views) _tabs.Items.Add(new SelectorBarItem { Text = name, Tag = key });
        _tabs.SelectedItem = _tabs.Items[0];
        _tabs.SelectionChanged += (_, _) => Refresh();
        _title.Margin = new Thickness(16, 14, 16, 0);
        _tabs.Margin = new Thickness(4, 0, 4, 0);
        Content = new Border
        {
            Style = Ui.Style("Pane"), BorderThickness = new Thickness(1, 0, 0, 0), Child = Ui.Rows("Auto,Auto,*", _title, _tabs, _body),
        };
    }

    private string View => (string)((_tabs.SelectedItem ?? _tabs.Items[0]).Tag);

    public void Open(string view) => _tabs.SelectedItem = _tabs.Items.First(i => (string)i.Tag == view);

    public void Show(IReadOnlyList<int> verses, int fallback)
    {
        Verses = verses.Count > 0 ? verses : [fallback];
        var first = Verses[0];
        _title.Text = App.Bible.SetLabel(Verses);
        if (first == VerseId && View != "notes") return;
        VerseId = first;
        Refresh();
    }

    public void Refresh() => Ui.Run(async () =>
    {
        if (VerseId == 0) return;
        var mine = ++_loading;
        var content = View switch
        {
            "refs" => await References(),
            "compare" => await Compare(),
            "places" => await Places(),
            "notes" => Notes(),
            _ => await Words(),
        };
        if (mine != _loading) return;
        _body.Content = content;
        Ui.FadeIn(content);
    });

    private static ScrollViewer Scroll(params UIElement?[] children) => new()
    {
        Content = new Border { Child = Ui.Column(8, children), Padding = new Thickness(16, 12, 16, 32) },
    };

    // ------------------------------------------------------------ Words

    private async Task<UIElement> Words()
    {
        var words = await App.Bible.Words(VerseId);
        var hebrew = Ref.Book(VerseId) <= 39;
        var rows = words.Select(w => (UIElement)WordRow(w, hebrew)).ToList();
        rows.Insert(0, Ui.Text(hebrew ? "Hebrew, word by word" : "Greek (Textus Receptus), word by word", "Caption"));
        return Scroll([.. rows]);
    }

    private static Expander WordRow(Word w, bool hebrew)
    {
        var original = Ui.Text(w.Original, "Original");
        original.FontSize = 18 * App.Settings.OriginalScale;
        if (hebrew) original.FlowDirection = FlowDirection.RightToLeft;
        var gloss = Ui.Text(w.Gloss);
        gloss.TextAlignment = TextAlignment.Right;
        gloss.VerticalAlignment = VerticalAlignment.Center;
        var left = Ui.Column(0, original, App.Settings.Transliteration ? Ui.Text(w.Translit, "Caption") : null);
        left.HorizontalAlignment = HorizontalAlignment.Left;
        var e = new Expander
        {
            Header = Ui.Margin(Ui.Columns("*,*", left, gloss), 0, 6, 0, 6),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(e, $"{w.Original}, {w.Gloss}");
        e.Expanding += (_, _) => Ui.Run(async () =>
        {
            if (e.Content != null) return;
            var entry = await App.Bible.Lexicon(w.Strong);
            var used = await App.Bible.Renderings(w.Strong);
            e.Content = Ui.Column(8,
                Ui.Row(8, Ui.StrongBadge(BibleStore.BaseStrong(w.Strong)), Ui.Text(entry?.Lemma ?? "", "Strong")),
                w.Morph.Length > 0 ? Ui.Text(Morph.Describe(w.Morph), "Secondary") : null,
                entry == null ? null : Ui.Html(entry.Definition),
                used.Count > 0 ? Ui.Text("In the KJV: " + string.Join(", ", used.Take(8).Select(r => $"{r.English} ({r.Count})")), "Secondary") : null,
                Ui.Link("Every verse with this word", () => App.Window.Go(new StrongsRoute(w.Strong))));
        });
        return e;
    }

    // ------------------------------------------------------------ Cross references

    private async Task<UIElement> References()
    {
        var refs = await App.Bible.CrossRefs(VerseId);
        if (refs.Count == 0) return Empty("No cross references for this verse.");
        var list = Ui.List<CrossRef>(r => Ui.Column(2, Ui.Text(App.Bible.RangeLabel(r.Start, r.End), "Accent"), Ui.Text(r.Text, "Body", 4)),
            r => Navigate?.Invoke(r.Start), r => $"{App.Bible.RangeLabel(r.Start, r.End)}. {r.Text}");
        list.ItemsSource = refs;
        return Ui.Rows("Auto,*", Ui.Margin(Ui.Text($"{refs.Count} passages, most relevant first", "Caption"), 16, 10, 16, 4), list);
    }

    // ------------------------------------------------------------ Compare

    private async Task<UIElement> Compare()
    {
        var kjv = await App.Bible.Verse(VerseId);
        if (kjv == null) return Empty("");
        var blocks = new List<UIElement?>();
        foreach (var version in await App.Bible.Versions())
        {
            var alt = (await App.Bible.AltVerses(version.Id, [VerseId]))[VerseId];
            blocks.Add(Ui.Boxed(CompareText.Block(kjv.Text, alt, version, showKjv: true), alt.Changed ? "ChangedCard" : "Card"));
        }
        blocks.Add(Ui.Link("Compare the whole chapter", () => App.Window.Go(new CompareRoute(VerseId))));
        var topic = DefenseContent.Topics.FirstOrDefault(t => t.Verses.Any(v => VerseId >= v.Id && VerseId <= v.Last));
        if (topic != null)
        {
            var note = topic.Verses.First(v => VerseId >= v.Id && VerseId <= v.Last);
            blocks.Insert(0, Ui.Column(4, Ui.Text(note.Title, "Strong"), Ui.Text(note.Note, "Secondary")));
            blocks.Add(Ui.Link($"More in Defending the KJV: {topic.Title}", () => App.Window.Go(new DefenseRoute(topic.Key))));
        }
        return Scroll([.. blocks]);
    }

    // ------------------------------------------------------------ Places

    private async Task<UIElement> Places()
    {
        var here = await App.Bible.PlacesIn(VerseId);
        var chapter = (await App.Bible.PlacesIn(VerseId - Ref.Number(VerseId))).Where(p => here.All(h => h.Id != p.Id)).ToList();
        if (here.Count + chapter.Count == 0) return Empty("No mapped places in this chapter.");
        UIElement Card(Place p) => Ui.CardButton(p.Name, Ui.Column(2, Ui.Row(8, Ui.Icon(Glyph.Pin, 14), Ui.Text(p.Name, "Strong")),
            Ui.Text(p.Description, "Secondary", 3)), () => App.Window.Go(new AtlasRoute(Place: p.Id)));
        return Scroll([
            Ui.Button("Show this chapter on the map", Glyph.Globe, () => App.Window.Go(new AtlasRoute(VerseId - Ref.Number(VerseId)))),
            here.Count > 0 ? Ui.Text("In this verse", "Section") : null, .. here.Select(Card),
            chapter.Count > 0 ? Ui.Text("Elsewhere in the chapter", "Section") : null, .. chapter.Select(Card)]);
    }

    // ------------------------------------------------------------ Notes

    private UIElement Notes()
    {
        var chapter = Ref.ChapterOf(VerseId);
        var notes = App.User.Notes.Where(n => n.VerseId > 0 && Ref.ChapterOf(n.VerseId) == chapter).OrderBy(n => n.VerseId).ToList();
        var add = Ui.Button($"Add a note on {App.Bible.SetLabel(Verses)}", Glyph.Add,
            () => App.Window.Go(new NotesRoute(0, Verses[0], Verses.Count > 1 ? Verses[^1] : 0)));
        return Scroll([add, notes.Count == 0 ? Ui.Text("Notes on this chapter show here.", "Secondary") : null, .. notes.Select(n =>
            Ui.CardButton(n.Title, Ui.Column(2, Ui.Text(App.Bible.RangeLabel(n.VerseId, n.VerseEnd), "Accent"),
                n.Title.Length > 0 ? Ui.Text(n.Title, "Strong") : null, Ui.Text(n.Body, "Body", 6)), () => App.Window.Go(new NotesRoute(n.Id))))]);
    }

    private static UIElement Empty(string text) => Ui.Margin(Ui.Text(text, "Secondary"), 16, 16, 16, 16);
}
