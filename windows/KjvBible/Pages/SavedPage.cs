using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace KjvBible.Pages;

/// <summary>Bookmarks and highlights.</summary>
public sealed partial class SavedPage : AppPage
{
    private readonly SelectorBar _tabs = new();
    private readonly ComboBox _order = new() { ItemsSource = new[] { "Newest first", "Bible order" }, SelectedIndex = 0 };
    private readonly ComboBox _color = new() { SelectedIndex = 0 };
    private readonly ContentControl _host = Host();

    public SavedPage()
    {
        _tabs.Items.Add(new SelectorBarItem { Text = "Highlights" });
        _tabs.Items.Add(new SelectorBarItem { Text = "Bookmarks" });
        _tabs.SelectedItem = _tabs.Items[0];
        _color.Items.Add("All colors");
        foreach (var (name, _) in HighlightColors.All) _color.Items.Add(name);
        _color.SelectedIndex = 0;
        _tabs.SelectionChanged += (_, _) => Load();
        _order.SelectionChanged += (_, _) => Load();
        _color.SelectionChanged += (_, _) => Load();
        var options = Ui.Row(8, _color, _order);
        options.VerticalAlignment = VerticalAlignment.Center;
        Content = Ui.Rows("Auto,*", Ui.Margin(Ui.Column(4, Ui.Text("Saved verses", "Title"), Ui.Columns("*,Auto", _tabs, options)), 24, 20, 24, 4), _host);
        App.User.Changed += () => { if (IsLoaded) Load(); };
    }

    public override void Show(Route route) => Load();

    private bool Highlights => _tabs.SelectedItem == _tabs.Items[0];

    private void Load() => Ui.Run(async () =>
    {
        _color.Visibility = Highlights ? Visibility.Visible : Visibility.Collapsed;
        var saved = Highlights
            ? App.User.Highlights.Where(h => _color.SelectedIndex <= 0 || h.Value.Color == _color.SelectedIndex - 1).Select(h => (Id: h.Key, h.Value.Created))
            : App.User.Bookmarks.Select(b => (Id: b.Key, Created: b.Value));
        var ids = (_order.SelectedIndex == 0 ? saved.OrderByDescending(s => s.Created).ThenBy(s => s.Id) : saved.OrderBy(s => s.Id)).Select(s => s.Id).ToList();
        if (ids.Count == 0)
        {
            _host.Content = Highlights
                ? Hint(Glyph.Highlight, "No highlights yet", "In the reader, right-click a verse and pick a highlight color.")
                : Hint(Glyph.Bookmark, "No bookmarks yet", "In the reader, press Ctrl+D to bookmark the chapter or the verses you picked.");
            return;
        }
        var verses = await App.Bible.BookmarkVerses(ids);
        var list = Ui.List<Verse>(Row, v => Read(v.Id), v => $"{App.Bible.Label(v.Id)}. {v.Text}");
        list.ItemsSource = verses;
        _host.Content = Ui.Margin(list, 12, 0, 12, 0);
    });

    private UIElement Row(Verse v)
    {
        var color = Highlights && App.User.Highlights.TryGetValue(v.Id, out var h) ? new SolidColorBrush(HighlightColors.Get(h.Color)) : null;
        var remove = Ui.IconButton(Glyph.Delete, "Remove", () =>
        {
            if (Highlights) App.User.SetHighlight([v.Id], null);
            else App.User.ToggleBookmarks([v.Id]);
        });
        return Ui.Columns("Auto,*,Auto", new Border { Width = 4, CornerRadius = new CornerRadius(2), Background = color, Margin = new Thickness(0, 2, 12, 2) },
            Ui.Column(2, Ui.Text(App.Bible.Label(v.Id), "Accent"), Ui.Text(v.Text, "Body", 3)), remove);
    }
}
