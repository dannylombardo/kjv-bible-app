using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

/// <summary>Results as a list on the left and, on the right, where in the Bible they are.</summary>
public sealed partial class SearchPage : AppPage
{
    private readonly AutoSuggestBox _box;
    private readonly RadioButtons _where = new() { MaxColumns = 3, ItemsSource = new[] { "Whole Bible", "Old Testament", "New Testament" }, SelectedIndex = 0 };
    private readonly TextBlock _count = Ui.Text("", "Secondary");
    private readonly ListView _list;
    private readonly BookCounts _books = new();
    private List<Verse> _results = [];
    private int _loading;

    public SearchPage()
    {
        _box = Ui.SearchBox("Words, or a “phrase in quotes”", _ => Search());
        _list = Ui.List<Verse>(v => Ui.Column(2, Ui.Text(App.Bible.Label(v.Id), "Accent"), Ui.Emphasized(v.Text, Emphasis(), prefixes: true)),
            v => Read(v.Id), v => $"{App.Bible.Label(v.Id)}. {v.Text}");
        _where.SelectionChanged += (_, _) => Search();
        _books.Picked += Filter;
        var top = Ui.Margin(Ui.Column(8, Ui.Text("Search", "Title"), _box, _where, _count), 24, 20, 24, 8);
        Content = Ui.Columns("*,300", Ui.Rows("Auto,*", top, Ui.Margin(_list, 12, 0, 12, 0)), new Border
        {
            Style = Ui.Style("Pane"), BorderThickness = new Thickness(1, 0, 0, 0), Child = _books,
        });
    }

    /// <summary>The words to embolden: what was searched for, less the little words every verse has.</summary>
    private List<string> Emphasis()
    {
        var terms = BibleStore.SearchTerms(_box.Text);
        var telling = terms.Where(t => t is not ("a" or "an" or "and" or "be" or "for" or "in" or "is" or "it" or "of" or "that" or "the" or "to" or "unto" or "with")).ToList();
        return telling.Count > 0 ? telling : terms;
    }

    public override void Show(Route route)
    {
        var query = ((SearchRoute)route).Query;
        if (query.Length > 0 && query != _box.Text)
        {
            _box.Text = query;
            Search();
        }
        else if (query.Length == 0) _box.Loaded += (_, _) => _box.Focus(FocusState.Programmatic);
    }

    private void Search() => Ui.Run(async () =>
    {
        var mine = ++_loading;
        var found = await App.Bible.Search(_box.Text, _where.SelectedIndex switch { 1 => 0, 2 => 1, _ => null }, 5000);
        if (mine != _loading) return;
        _results = found;
        _count.Text = _box.Text.Trim().Length == 0 ? "" : found.Count == 0 ? "No verses found. Try fewer words, or part of a word." : $"{found.Count:N0} verses";
        _books.Show(found);
        Filter(null);
    });

    private void Filter(int? book) => _list.ItemsSource = book == null ? _results : _results.Where(v => v.Book == book).ToList();
}

/// <summary>How many results each book has, as bars that filter the list.</summary>
public sealed partial class BookCounts : UserControl
{
    private int? _picked;
    private List<(int Book, int Count)> _counts = [];

    /// <summary>A book was picked, or null for all of them.</summary>
    public event Action<int?>? Picked;

    public void Show(IEnumerable<Verse> verses)
    {
        _picked = null;
        _counts = verses.GroupBy(v => v.Book).Select(g => (g.Key, g.Count())).OrderBy(x => x.Key).ToList();
        Build();
    }

    private void Build()
    {
        if (_counts.Count == 0)
        {
            Content = null;
            return;
        }
        var most = _counts.Max(c => c.Count);
        var rows = _counts.Select(c =>
        {
            var name = App.Bible.Book(c.Book)!.Name;
            var bar = new ProgressBar { Maximum = most, Value = c.Count, IsHitTestVisible = false, Margin = new Thickness(0, 3, 0, 0) };
            var b = new Button
            {
                Style = Ui.Style("QuietButton"), HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Stretch,
                Content = Ui.Column(0, Ui.Columns("*,Auto", Ui.Text(name, _picked == c.Book ? "Accent" : "Body"), Ui.Text(c.Count.ToString("N0"), "Secondary")), bar),
            };
            Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(b, $"{name}, {c.Count}");
            b.Click += (_, _) =>
            {
                _picked = _picked == c.Book ? null : c.Book;
                Build();
                Picked?.Invoke(_picked);
            };
            return (UIElement)b;
        });
        var heading = Ui.Margin(Ui.Columns("*,Auto", Ui.Text("By book", "Strong"), _picked == null ? null : Ui.Link("Show all", () =>
        {
            _picked = null;
            Build();
            Picked?.Invoke(null);
        })), 10, 0, 10, 4);
        Content = new ScrollViewer { Content = Ui.Margin(Ui.Column(0, [heading, .. rows]), 8, 20, 12, 24) };
    }
}
