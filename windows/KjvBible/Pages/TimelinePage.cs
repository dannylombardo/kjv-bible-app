using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;

namespace KjvBible.Pages;

/// <summary>Creation to eternity: the chart, and the same events, kings and books as lists.</summary>
public sealed partial class TimelinePage : AppPage
{
    private readonly SelectorBar _views = new();
    private readonly ContentControl _body = Host();
    private readonly Border _details = new() { Width = 340, Visibility = Visibility.Collapsed, BorderThickness = new Thickness(1, 0, 0, 0), Style = Ui.Style("Pane") };
    private readonly Task<List<TimelineItem>> _load = App.Bible.Timeline();
    private readonly Dictionary<int, UIElement> _built = [];
    private List<TimelineItem> _all = [];
    private TimelineChart? _chart;

    public TimelinePage()
    {
        foreach (var name in new[] { "Chart", "Events", "Kings and prophets", "Books" }) _views.Items.Add(new SelectorBarItem { Text = name });
        _views.SelectionChanged += (_, _) => Ui.Run(ShowView);
        var top = Ui.Margin(Ui.Column(2, Ui.Text("Timeline", "Subtitle"), Ui.Text("Dates after Ussher, as printed in older KJV Bibles", "Caption"), _views), 16, 16, 16, 0);
        Content = Ui.Columns("*,Auto", Ui.Rows("Auto,*", top, _body), _details);
    }

    public override void Show(Route route) => Ui.Run(async () =>
    {
        _all = await _load;
        _views.SelectedItem ??= _views.Items[0];
        await ShowView();
        var id = ((TimelineRoute)route).Item;
        if (id > 0 && _all.FirstOrDefault(i => i.Id == id) is { } item)
        {
            _views.SelectedItem = _views.Items[0];
            _chart!.FocusOn(item);
            await ShowDetails(item);
        }
    });

    private async Task ShowView()
    {
        await _load;
        var index = Math.Max(0, _views.Items.IndexOf(_views.SelectedItem));
        if (!_built.TryGetValue(index, out var view))
            _built[index] = view = index switch { 0 => Chart(), 1 => Events(), 2 => Kings(), _ => Books() };
        if (!ReferenceEquals(_body.Content, view)) _body.Content = view;
    }

    internal void SelectView(int index) => _views.SelectedItem = _views.Items[index];

    // ------------------------------------------------------------ Chart

    private UIElement Chart()
    {
        var chart = _chart = new TimelineChart(_all);
        var eras = _all.Where(i => i.Kind == "era").ToList();
        var jump = new ComboBox { MinWidth = 230, ItemsSource = eras.Select(e => e.Title).ToList() };
        Ui.Named(jump, "Go to an era");
        var span = Ui.Text("", "Secondary", 1);
        span.VerticalAlignment = VerticalAlignment.Center;
        var years = "";
        var moving = false;
        chart.Moved += (text, era) =>
        {
            years = text;
            span.Text = text;
            moving = true;
            jump.SelectedIndex = era == null ? -1 : eras.IndexOf(era);
            moving = false;
        };
        chart.Hovered += item => span.Text = item == null ? years : $"{item.Title} · {Years.Span(item.Start, item.End)}";
        jump.SelectionChanged += (_, _) => { if (!moving && jump.SelectedIndex >= 0) chart.ShowItem(eras[jump.SelectedIndex]); };
        chart.Picked += item => Ui.Run(() => ShowDetails(item));

        var tools = Ui.Margin(Ui.Columns("Auto,Auto,Auto,*,Auto,Auto", jump, Ui.Margin(Ui.Button("Bible history", null, chart.ShowHistory), 8, 0, 0, 0),
            Ui.Margin(Ui.Button("Everything", null, chart.ShowAll), 8, 0, 16, 0), span,
            Ui.IconButton(Glyph.ZoomOut, "Zoom out (Ctrl+wheel)", () => chart.Zoom(1 / 2.0)), Ui.IconButton(Glyph.ZoomIn, "Zoom in (Ctrl+wheel)", () => chart.Zoom(2))), 16, 8, 16, 8);
        return Ui.Rows("Auto,*", tools, chart);
    }

    // ------------------------------------------------------------ Details

    private async Task ShowDetails(TimelineItem item)
    {
        _chart?.Mark(item);
        var verse = item.Verse > 0 && Ref.Number(item.Verse) > 0 ? await App.Bible.Verse(item.Verse) : null;
        var length = Years.Length(item);
        var close = Ui.IconButton(Glyph.Clear, "Close", () =>
        {
            _details.Visibility = Visibility.Collapsed;
            _chart?.Mark(null);
        });
        var body = Ui.Column(8,
            Ui.Columns("*,Auto", Ui.Margin(Ui.Text(Years.Kind(item.Kind), "Accent"), 0, 6, 0, 0), close),
            Ui.Text(item.Title, "Subtitle"),
            Ui.Text(Years.Span(item.Start, item.End) + (length.Length > 0 && item.Kind != "book" ? $" · {length}" : ""), "Secondary"),
            Verdict(item),
            item.Kind == "book"
                ? Ui.Column(4, Fact("Written", Years.Span(item.WrittenStart, item.WrittenEnd)), Fact("Takes place", Years.Span(item.Start, item.End)), Fact("Writer", item.Note),
                    Ui.Text("Traditional dates. Book dates are approximate.", "Caption"))
                : item.Note.Trim().Length > 0 ? Ui.Selectable(item.Note) : null,
            verse == null ? null : Ui.CardButton($"Read {App.Bible.Label(verse.Id)}", Ui.Column(4, Ui.Text(App.Bible.Label(verse.Id), "Accent"), Ui.Text(verse.Text, "Body", 8)), () => Read(verse.Id)),
            Ui.Wrap(8, Buttons(item)));
        _details.Child = new ScrollViewer { Content = Ui.Margin(body, 20, 12, 16, 24) };
        _details.Visibility = Visibility.Visible;
    }

    private IEnumerable<UIElement> Buttons(TimelineItem item)
    {
        if (item.Verse > 0) yield return Ui.Button("Read", Glyph.Read, () => Read(item.Verse), accent: true);
        if (item.Place > 0) yield return Ui.Button("Show on the map", Glyph.Pin, () => Go(new AtlasRoute(Place: item.Place)));
        if (_views.SelectedItem != _views.Items[0])
            yield return Ui.Button("Show on the chart", Glyph.Timeline, () =>
            {
                _views.SelectedItem = _views.Items[0];
                Ui.Run(async () =>
                {
                    await ShowView();
                    _chart!.FocusOn(item);
                });
            });
    }

    private static Grid Fact(string label, string value) => Ui.Columns("96,*", Ui.Text(label, "Secondary"), Ui.Text(value));

    private static StackPanel? Verdict(TimelineItem item) => item.Tag is not ("right" or "evil") ? null
        : Ui.Row(8, new Ellipse { Width = 10, Height = 10, Margin = new Thickness(0, 2, 0, 0), Fill = new SolidColorBrush(item.Tag == "right" ? TimelineChart.Right : TimelineChart.Evil) },
            Ui.Text(item.Tag == "right" ? "Did right in the sight of the LORD" : "Did evil in the sight of the LORD"));

    // ------------------------------------------------------------ Lists

    private static string Caption(TimelineItem i) => string.Join(" · ",
        new[] { i.Verse > 0 ? App.Bible.Label(i.Verse) : "", Years.Length(i) }.Where(s => s.Length > 0));

    private ListView ItemList(Func<TimelineItem, UIElement> row)
    {
        var list = Ui.List(row, i => Ui.Run(() => ShowDetails(i)), i => $"{i.Title}, {Years.Span(i.Start, i.End)}");
        list.Padding = new Thickness(8, 0, 8, 24);
        return list;
    }

    private UIElement Events()
    {
        var eras = _all.Where(i => i.Kind == "era").ToList();
        var events = _all.Where(i => i.Kind is "event" or "person").ToList();
        var list = ItemList(i => i.Kind == "era"
            ? Ui.Margin(Ui.Text($"{i.Title} · {Years.Span(i.Start, i.End)}", "Accent"), 0, 12, 0, 0)
            : Ui.Columns("90,*", Ui.Text(Years.Label(i.Start), "Secondary"), Ui.Column(0, Ui.Text(i.Kind == "person" ? $"Life of {i.Title}" : i.Title), Ui.Text(Caption(i), "Caption"))));
        void Fill(string text)
        {
            var q = text.Trim();
            var shown = events.Where(e => q.Length == 0 || e.Title.Contains(q, StringComparison.OrdinalIgnoreCase) || e.Note.Contains(q, StringComparison.OrdinalIgnoreCase));
            list.ItemsSource = shown.GroupBy(e => eras.Last(era => era.Start <= e.Start + 1e-6)).SelectMany(g => g.Prepend(g.Key)).ToList();
        }
        Fill("");
        var box = Ui.SearchBox($"Search {events.Count} events", Fill);
        box.MaxWidth = 420;
        box.HorizontalAlignment = HorizontalAlignment.Left;
        box.MinWidth = 320;
        return Ui.Rows("Auto,*", Ui.Margin(box, 16, 8, 16, 8), list);
    }

    private static FrameworkElement Choices(string name, string[] labels, Action<int> pick)
    {
        var bar = new SelectorBar();
        foreach (var l in labels) bar.Items.Add(new SelectorBarItem { Text = l });
        AutomationProperties.SetName(bar, name);
        bar.SelectionChanged += (s, _) => pick(s.Items.IndexOf(s.SelectedItem));
        bar.SelectedItem = bar.Items[0];
        return Ui.Margin(bar, 8, 4, 16, 4);
    }

    private UIElement Kings()
    {
        var list = ItemList(k => Ui.Columns("170,150,*,Auto", Ui.Text(k.Title, "Strong"), Ui.Text(Years.Span(k.Start, k.End), "Secondary"),
            (FrameworkElement?)Verdict(k) ?? Ui.Text(""), Ui.Text(Years.Kind(k.Kind), "Caption")));
        string[][] kinds = [["united", "judah", "israel", "prophet"], ["united", "judah"], ["united", "israel"], ["prophet"]];
        return Ui.Rows("Auto,*", Choices("Show", ["All", "Judah", "Israel", "Prophets"],
            n => list.ItemsSource = _all.Where(i => kinds[Math.Max(n, 0)].Contains(i.Kind)).OrderBy(i => i.Start).ToList()), list);
    }

    private UIElement Books()
    {
        var books = _all.Where(i => i.Kind == "book").ToList();
        var list = ItemList(b => Ui.Columns("170,190,210,*", Ui.Text(b.Title, "Strong"), Ui.Text($"Written {Years.Span(b.WrittenStart, b.WrittenEnd)}"),
            Ui.Text($"Takes place {Years.Span(b.Start, b.End)}", "Secondary"), Ui.Text(b.Note, "Caption")));
        return Ui.Rows("Auto,*", Choices("Order", ["When written", "When it happened", "Bible order"], n => list.ItemsSource = (n switch
        {
            1 => books.OrderBy(b => b.Start).ThenBy(b => int.Parse(b.Tag)),
            2 => books.OrderBy(b => int.Parse(b.Tag)),
            _ => books.OrderBy(b => b.WrittenStart).ThenBy(b => int.Parse(b.Tag)),
        }).ToList()), list);
    }
}
