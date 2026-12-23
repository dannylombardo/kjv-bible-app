using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

/// <summary>Notes list beside an editor that saves as you type.</summary>
public sealed partial class NotesPage : AppPage
{
    private readonly ListView _list;
    private readonly ContentControl _detail = Host();
    private readonly DispatcherTimer _save = new() { Interval = TimeSpan.FromMilliseconds(700) };
    private readonly TextBox _title = new() { PlaceholderText = "Title", FontSize = 20 };
    private readonly TextBox _body = new()
    {
        PlaceholderText = "Write your note", AcceptsReturn = true, TextWrapping = TextWrapping.Wrap, VerticalAlignment = VerticalAlignment.Stretch,
        IsSpellCheckEnabled = true,
    };
    private string _query = "";
    private (long Id, int Verse, int End) _open;
    private bool _dirty;

    public NotesPage()
    {
        _list = Ui.List<Note>(n => Ui.Column(2,
            Ui.Text(n.Title.Length > 0 ? n.Title : FirstLine(n.Body), "Strong", 1),
            Ui.Text(n.Body, "Secondary", 2),
            Ui.Text((n.VerseId > 0 ? App.Bible.RangeLabel(n.VerseId, n.VerseEnd) + " · " : "") + When(n.Updated), "Caption")), n => Go(new NotesRoute(n.Id)), n => n.Title);
        AutomationProperties.SetName(_title, "Title");
        AutomationProperties.SetName(_body, "Note");
        _save.Tick += (_, _) => SaveNow();
        _title.TextChanged += (_, _) => Typed();
        _body.TextChanged += (_, _) => Typed();
        var box = Ui.SearchBox("Search notes", t =>
        {
            _query = t.Trim();
            Refresh();
        });
        Content = MasterDetail("Notes", box, _list, _detail, Ui.Button("New note", Glyph.Add, () => Go(new NotesRoute(-App.User.NewNoteId()))));
        Unloaded += (_, _) => SaveNow();
    }

    private static string FirstLine(string s) => s.Split('\n', '\r')[0];

    private static string When(long time)
    {
        var t = DateTimeOffset.FromUnixTimeMilliseconds(time).LocalDateTime;
        return t.Date == DateTime.Today ? t.ToString("t") : t.ToString("d");
    }

    private void Typed()
    {
        if (_title.FocusState == FocusState.Unfocused && _body.FocusState == FocusState.Unfocused) return;
        _dirty = true;
        _save.Stop();
        _save.Start();
    }

    public void SaveNow()
    {
        _save.Stop();
        if (!_dirty || _open.Id == 0) return;
        _dirty = false;
        App.User.SaveNote(_open.Id, _open.Verse, _open.End, _title.Text, _body.Text.Replace("\r\n", "\n").Replace('\r', '\n'));
        Refresh();
    }

    private void Refresh() => _list.ItemsSource = App.User.Notes.Where(n => _query.Length == 0 ||
        $"{n.Title}\n{n.Body}\n{(n.VerseId > 0 ? App.Bible.Label(n.VerseId) : "")}".Contains(_query, StringComparison.CurrentCultureIgnoreCase)).ToList();

    public override void Show(Route route)
    {
        SaveNow();
        Refresh();
        var r = (NotesRoute)route;
        var note = App.User.Notes.FirstOrDefault(n => n.Id == Math.Abs(r.Note));
        // Writing on a verse that has a note opens that note.
        if (note == null && r.VerseId > 0) note = App.User.Notes.FirstOrDefault(n => n.VerseId == r.VerseId && n.VerseEnd == r.VerseEnd);
        if (note == null && r is { Note: 0, VerseId: 0 }) note = App.User.Notes.FirstOrDefault();
        if (note != null) _open = (note.Id, note.VerseId, note.VerseEnd);
        else if (r.Note != 0 || r.VerseId > 0) _open = (r.Note != 0 ? Math.Abs(r.Note) : App.User.NewNoteId(), r.VerseId, r.VerseEnd);
        else
        {
            _open = default;
            _detail.Content = Hint(Glyph.Note, "No notes yet", "Press “New note”, or right-click a verse in the reader and choose “Add a note”.");
            return;
        }
        _title.Text = note?.Title ?? "";
        _body.Text = note?.Body ?? "";
        _dirty = false;
        Editor(focus: note == null);
    }

    private void Editor(bool focus) => Ui.Run(async () =>
    {
        var open = _open;
        var verses = open.Verse > 0 ? await App.Bible.Range(open.Verse, Math.Max(open.Verse, open.End)) : [];
        if (open != _open) return;
        if (_title.Parent is Panel old) old.Children.Clear();
        var passage = verses.Count == 0 ? null : Ui.CardButton("Read the passage", Ui.Column(2, Ui.Text(App.Bible.RangeLabel(open.Verse, open.End), "Accent"),
            Ui.Text(string.Join(' ', verses.Select(v => v.Text)), "Body", 4)), () => Read(open.Verse));
        var delete = Ui.IconButton(Glyph.Delete, "Delete this note", () => Ui.Run(Delete));
        var grid = Ui.Rows("Auto,Auto,*", passage, _title, _body);
        grid.RowSpacing = 12;
        delete.VerticalAlignment = VerticalAlignment.Top;
        _detail.Content = Ui.Margin(Ui.Columns("*,Auto", grid, delete), 24, 20, 12, 24);
        if (focus)
        {
            _title.UpdateLayout();
            _title.Focus(FocusState.Programmatic);
        }
    });

    private async Task Delete()
    {
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot, Title = "Delete this note?", Content = "This can't be undone.", PrimaryButtonText = "Delete", CloseButtonText = "Cancel",
            DefaultButton = ContentDialogButton.Close, RequestedTheme = ActualTheme,
        };
        if (await dialog.ShowAsync() != ContentDialogResult.Primary) return;
        _dirty = false;
        App.User.DeleteNote(_open.Id);
        Show(new NotesRoute());
    }
}
