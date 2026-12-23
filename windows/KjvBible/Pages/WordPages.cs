using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;

namespace KjvBible.Pages;

/// <summary>Verses that use a word, with the book counts beside them. Shared by the concordance and Strong's pages.</summary>
internal sealed partial class VerseResults : UserControl
{
    private readonly ListView _list;
    private readonly BookCounts _books = new();
    private List<Hit> _hits = [];

    public VerseResults(FrameworkElement header)
    {
        _list = Ui.List<Hit>(h => Ui.Column(2, Ui.Text(App.Bible.Label(h.Verse.Id), "Accent"), Ui.Emphasized(h.Verse.Text, h.Words)),
            h => App.Window.Go(new ReadRoute(h.Verse.Id)), h => $"{App.Bible.Label(h.Verse.Id)}. {h.Verse.Text}");
        _list.Header = Ui.Margin(header, 12, 20, 12, 12);
        _list.Padding = new Thickness(12, 0, 12, 24);
        _books.Picked += b => _list.ItemsSource = b == null ? _hits : _hits.Where(h => h.Verse.Book == b).ToList();
        Content = Ui.Columns("*,Auto", _list, _books);
        SizeChanged += (_, _) => _books.Width = ActualWidth > 720 ? 250 : 0;
    }

    public void Show(List<Hit> hits)
    {
        _hits = hits;
        _list.ItemsSource = hits;
        _books.Show(hits.Select(h => h.Verse));
    }
}

/// <summary>Every English word in the KJV, how often it is used, and the Hebrew and Greek behind it.</summary>
public sealed partial class ConcordancePage : AppPage
{
    private readonly ListView _words;
    private readonly ContentControl _detail = Host();
    private readonly AutoSuggestBox _box;
    private string _word = "";

    public ConcordancePage()
    {
        _words = Ui.List<VocabWord>(w => Ui.Columns("*,Auto", Ui.Text(w.Word), Ui.Text(w.Count.ToString("N0"), "Secondary")),
            w => Go(new ConcordanceRoute(w.Word)), w => $"{w.Word}, {w.Count} times");
        _box = Ui.SearchBox("Find a word", t => Ui.Run(async () => _words.ItemsSource = await App.Bible.Vocabulary(t)));
        _box.QuerySubmitted += (_, _) => { if (_box.Text.Trim().Length > 0) Go(new ConcordanceRoute(_box.Text.Trim().ToLowerInvariant())); };
        _detail.Content = Hint(Glyph.List, "Concordance", "Pick a word to see every verse that uses it. The KJV has 12,491 different words.");
        Content = MasterDetail("Concordance", _box, _words, _detail);
        Ui.Run(async () => _words.ItemsSource = await App.Bible.Vocabulary(""));
    }

    public override void Show(Route route) => Ui.Run(async () =>
    {
        var word = ((ConcordanceRoute)route).Word.Trim().ToLowerInvariant();
        if (word.Length == 0 || word == _word) return;
        _word = word;
        var info = await App.Bible.VocabularyWord(word);
        var verses = await App.Bible.WordVerses(word);
        var strongs = await App.Bible.StrongsForWord(word);
        var chips = new List<UIElement>();
        foreach (var (strong, count) in strongs.Take(12))
        {
            var e = await App.Bible.Lexicon(strong);
            var original = Ui.Text(e?.Lemma ?? "", "Original", 1);
            var b = Ui.CardButton($"{strong} {e?.Gloss}", Ui.Column(2, Ui.Row(8, original, Ui.StrongBadge(strong)), Ui.Text($"{e?.Gloss} · {count}×", "Caption", 1)),
                () => Go(new StrongsRoute(strong)));
            b.Padding = new Thickness(12, 8, 12, 8);
            b.MaxWidth = 240;
            chips.Add(b);
        }
        if (_word != word) return;
        var results = new VerseResults(Ui.Column(8,
            Ui.Text(word, "Title"),
            Ui.Text(info == null ? "Not in the KJV" : $"{info.Count:N0} times in {info.Verses:N0} verses", "Secondary"),
            Ui.Link("Look it up in Webster's 1828", () => Go(new DictionaryRoute(word))),
            chips.Count > 0 ? Ui.Text("The Hebrew and Greek behind it", "Section") : null,
            chips.Count > 0 ? Ui.Wrap(8, chips) : null,
            Ui.Text("Verses", "Section")));
        results.Show(verses.Select(v => new Hit(v, [word])).ToList());
        _detail.Content = results;
        Ui.FadeIn(results);
    });
}

/// <summary>The Hebrew and Greek lexicon, and every KJV verse that uses each word.</summary>
public sealed partial class StrongsPage : AppPage
{
    private static readonly string[] Starters = ["H0430", "H3068", "H7965", "H2617", "H1285", "G0026", "G5485", "G4102", "G3056", "G4151", "G3340", "G0386"];

    private readonly ListView _entries;
    private readonly ContentControl _detail = Host();
    private string _strong = "";

    public StrongsPage()
    {
        _entries = Ui.List<LexEntry>(e =>
        {
            var lemma = Ui.Text(e.Lemma, "Original", 1);
            lemma.FontSize = 18;
            return Ui.Columns("*,Auto", Ui.Column(0, Ui.Text(e.Gloss, "Body", 1), Ui.Row(8, lemma, Ui.Margin(Ui.Text(e.Translit, "Caption"), 0, 5, 0, 0))), Ui.StrongBadge(e.Strong));
        }, e => Go(new StrongsRoute(e.Strong)), e => $"{e.Strong}, {e.Translit}, {e.Gloss}");
        var box = Ui.SearchBox("grace, agape, H7965…", Search);
        _detail.Content = Hint(Glyph.Translate, "Hebrew and Greek", "Search by English meaning, by sound, or by Strong's number.");
        Content = MasterDetail("Hebrew and Greek", box, _entries, _detail);
        Search("");
    }

    private void Search(string text) => Ui.Run(async () =>
    {
        if (text.Trim().Length > 0)
        {
            _entries.ItemsSource = await App.Bible.SearchLexicon(text);
            return;
        }
        var list = new List<LexEntry>();
        foreach (var s in Starters) if (await App.Bible.Lexicon(s) is { } e) list.Add(e);
        _entries.ItemsSource = list;
    });

    public override void Show(Route route) => Ui.Run(async () =>
    {
        var asked = ((StrongsRoute)route).Strong;
        if (asked.Length == 0) return;
        var strong = BibleStore.BaseStrong(asked.ToUpperInvariant());
        if (strong == _strong) return;
        _strong = strong;
        var entry = await App.Bible.Lexicon(asked) ?? await App.Bible.Lexicon(strong);
        var renderings = await App.Bible.Renderings(strong);
        var hits = await App.Bible.StrongsHits(strong);
        if (_strong != strong) return;

        VerseResults results = null!;
        // Picking a translation shows only its verses; picking it again shows them all.
        var words = new List<ToggleButton>();
        foreach (var r in renderings.Take(24))
        {
            var b = new ToggleButton { Content = $"{r.English}  {r.Count}", Padding = new Thickness(10, 3, 10, 4) };
            b.Click += (_, _) =>
            {
                foreach (var other in words) if (other != b) other.IsChecked = false;
                results.Show(b.IsChecked == true ? hits.Where(h => h.Words.Contains(r.English)).ToList() : hits);
            };
            words.Add(b);
        }
        var filter = Ui.Wrap(6, words);
        var lemma = Ui.Selectable(entry?.Lemma ?? strong, "Original");
        lemma.FontSize = 40;
        results = new VerseResults(Ui.Column(8,
            Ui.Row(12, lemma, Ui.StrongBadge(strong), Ui.Badge(strong[0] == 'H' ? "Hebrew" : "Greek")),
            Ui.Text(entry?.Translit ?? "", "Secondary"),
            Ui.Text(entry?.Gloss ?? "", "Subtitle"),
            entry == null ? null : Ui.Html(entry.Definition),
            renderings.Count > 0 ? Ui.Text($"In the KJV ({renderings.Sum(r => r.Count):N0} times)", "Section") : null,
            renderings.Count > 0 ? filter : null,
            Ui.Text($"{hits.Count:N0} verses", "Section")));
        results.Show(hits);
        _detail.Content = results;
        Ui.FadeIn(results);
    });
}

/// <summary>Webster's 1828 American Dictionary: what English words meant close to the KJV's time.</summary>
public sealed partial class DictionaryPage : AppPage
{
    private readonly ListView _heads;
    private readonly ContentControl _detail = Host();
    private string _word = "";

    public DictionaryPage()
    {
        _heads = Ui.List<WebsterHit>(h => Ui.Column(0, Ui.Text(h.Word, "Strong"), Ui.Text(h.Definition, "Caption", 2)), h => Go(new DictionaryRoute(h.Word)), h => h.Word);
        var box = Ui.SearchBox("A word, or words in a definition", Search);
        _detail.Content = Hint(Glyph.Dictionary, "Webster's 1828 Dictionary", "Look up what a word meant in 1828: charity, conversation, quicken, let, prevent.");
        Content = MasterDetail("Webster's 1828", box, _heads, _detail);
        Search("a");
    }

    private void Search(string text) => Ui.Run(async () => _heads.ItemsSource = await App.Bible.SearchWebster(text.Trim().Length == 0 ? "a" : text));

    public override void Show(Route route) => Ui.Run(async () =>
    {
        var asked = ((DictionaryRoute)route).Word;
        if (asked.Length == 0 || asked == _word) return;
        _word = asked;
        var head = await App.Bible.WebsterHeadword(asked);
        if (head == null)
        {
            _detail.Content = Hint(Glyph.Dictionary, asked, "This word isn't in Webster's 1828 dictionary.");
            return;
        }
        var senses = await App.Bible.Webster(head);
        var inKjv = await App.Bible.VocabularyWord(asked) ?? await App.Bible.VocabularyWord(head);
        var parts = new List<UIElement?> { Ui.Text(head, "Title") };
        foreach (var group in senses.GroupBy(s => s.Pos))
        {
            parts.Add(Ui.Text(group.Key, "Accent"));
            if (group.First().Etymology is { Length: > 0 } etymology) parts.Add(Ui.Text(etymology, "Caption"));
            parts.AddRange(group.Select(s => Ui.Columns("28,*", Ui.Text($"{s.Sense}.", "Secondary"), Ui.Selectable(s.Definition))));
        }
        if (inKjv != null) parts.Add(Ui.Margin(Ui.Button($"“{inKjv.Word}” in the KJV: {inKjv.Verses:N0} verses", Glyph.List, () => Go(new ConcordanceRoute(inKjv.Word))), 0, 12, 0, 0));
        _detail.Content = Ui.Page(Ui.Column(8, [.. parts]), 760);
        _heads.ItemsSource = await App.Bible.SearchWebster(head);
    });
}
