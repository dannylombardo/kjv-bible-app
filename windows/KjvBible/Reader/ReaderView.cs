using KjvBible.Core;
using KjvBible.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Windows.Foundation;
using Windows.System;

namespace KjvBible.Reader;

/// <summary>A chapter with its toolbar and study pane. Lives in a reader tab, or in a window of its own.</summary>
public sealed partial class ReaderView : UserControl
{
    private readonly ChapterView _page = new();
    private readonly StudyPane _study = new();
    private readonly Grid _split = new();
    private readonly ColumnDefinition _studyColumn = new();
    private readonly TextBlock _where = new() { Style = Ui.Style("Strong") };
    private readonly AppBarButton _listen = Command(Glyph.Listen, "Listen");
    private readonly AppBarButton _highlight = Command(Glyph.Highlight, "Highlight");
    private readonly AppBarToggleButton _bookmark = Toggle(Glyph.Bookmark, "Bookmark");
    private readonly AppBarToggleButton _paragraphs = Toggle(Glyph.Paragraph, "Paragraphs");
    private readonly AppBarToggleButton _strongs = Toggle(Glyph.Numbers, "Strong's numbers");
    private readonly AppBarToggleButton _pane = Toggle(Glyph.Pane, "Study pane");

    public event Action<ReaderView>? TitleChanged;

    public ChapterRef Chapter => _page.Chapter;
    public string Title => App.Bible.Label(Chapter);
    public int Position => _page.TopVerse();
    internal ChapterView Page => _page;
    internal StudyPane Study => _study;

    public ReaderView()
    {
        _split.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star), MinWidth = 320 });
        _split.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        _split.ColumnDefinitions.Add(_studyColumn);
        var grip = new Splitter(delta => ResizeStudy(-delta), () => App.Settings.Save());
        Grid.SetColumn(grip, 1);
        Grid.SetColumn(_study, 2);
        _split.Children.Add(_page);
        _split.Children.Add(grip);
        _split.Children.Add(_study);
        Content = Ui.Rows("Auto,*,Auto", Toolbar(), _split, new ListenBar(ShowReading));

        _page.SelectionChanged += OnSelection;
        _page.ChapterStep += Step;
        _page.NoteOpened += v => App.Window.Go(new NotesRoute(App.User.NotesByVerse().GetValueOrDefault(v)));
        _page.MenuRequested += OpenMenu;
        _study.Navigate += id => Go(id);
        SizeChanged += (_, _) => LayoutStudy();
        PointerWheelChanged += (_, e) =>
        {
            if (!e.KeyModifiers.HasFlag(VirtualKeyModifiers.Control)) return;
            e.Handled = true;
            Zoom(e.GetCurrentPoint(this).Properties.MouseWheelDelta > 0 ? 1 : -1);
        };
        Loaded += (_, _) =>
        {
            App.Settings.Changed += OnSettings;
            App.User.Changed += OnUserData;
            App.Narrator.Changed += OnReading;
            OnSettings();
            OnReading();
        };
        Unloaded += (_, _) =>
        {
            App.Settings.Changed -= OnSettings;
            App.User.Changed -= OnUserData;
            App.Narrator.Changed -= OnReading;
        };
    }

    // ------------------------------------------------------------ Toolbar

    private static AppBarButton Command(string glyph, string name) => Ui.Named(new AppBarButton { Icon = Ui.Icon(glyph), Label = name }, name);
    private static AppBarToggleButton Toggle(string glyph, string name) => Ui.Named(new AppBarToggleButton { Icon = Ui.Icon(glyph), Label = name }, name);

    private static AppBarButton Command(string glyph, string name, Action click)
    {
        var b = Command(glyph, name);
        b.Click += (_, _) => click();
        return b;
    }

    private Grid Toolbar()
    {
        var picker = new DropDownButton { Content = _where, Style = null, Flyout = BookPicker.Create(() => Chapter, id => Go(id)) };
        Ui.Named(picker, "Choose a passage");
        var left = Ui.Row(4, Ui.IconButton(Glyph.Previous, "Previous chapter (Left arrow)", () => Step(-1)), picker,
            Ui.IconButton(Glyph.Next, "Next chapter (Right arrow)", () => Step(1)));
        left.VerticalAlignment = VerticalAlignment.Center;
        left.Margin = new Thickness(12, 0, 0, 0);

        _listen.Click += (_, _) => Listen();
        _highlight.Flyout = HighlightMenu();
        _bookmark.Click += (_, _) => ToggleBookmark();
        _paragraphs.Click += (_, _) => App.Settings.Update(s => s.Paragraphs = !s.Paragraphs);
        _strongs.Click += (_, _) => App.Settings.Update(s => s.StrongsNumbers = !s.StrongsNumbers);
        _pane.Click += (_, _) => ToggleStudyPane();
        var style = Command(Glyph.Font, "Text and page style");
        style.Flyout = new Flyout { Content = new StylePanel { Width = 320 }, Placement = FlyoutPlacementMode.BottomEdgeAlignedRight };

        var bar = new CommandBar
        {
            DefaultLabelPosition = CommandBarDefaultLabelPosition.Collapsed, HorizontalAlignment = HorizontalAlignment.Right,
            Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent),
        };
        foreach (var c in new ICommandBarElement[]
        {
            _listen, _highlight, _bookmark, Command(Glyph.Note, "Add a note", AddNote), Command(Glyph.Copy, "Copy verses", CopyVerses), new AppBarSeparator(),
            Command(Glyph.Globe, "Map of this chapter", () => App.Window.Go(new AtlasRoute(Ref.Verse(Chapter.Book, Chapter.Chapter, 0)))),
            _strongs, _paragraphs, style, new AppBarSeparator(), _pane,
        }) bar.PrimaryCommands.Add(c);
        bar.SecondaryCommands.Add(Command(Glyph.NewWindow, "Open in a new window", () => new ReaderWindow(Position).Activate()));
        bar.SecondaryCommands.Add(Command(Glyph.Compare, "Compare versions", () => App.Window.Go(new CompareRoute(Focus))));
        bar.SecondaryCommands.Add(Command(Glyph.Share, "Share", () => ShareText.Show(this, Label, Quote())));
        return Ui.Columns("Auto,*", left, bar);
    }

    private MenuFlyout HighlightMenu()
    {
        var menu = new MenuFlyout();
        for (var i = 0; i < HighlightColors.All.Length; i++) menu.Items.Add(HighlightItem(i));
        menu.Items.Add(new MenuFlyoutSeparator());
        menu.Items.Add(Item("Remove highlight", Glyph.Clear, () => App.User.SetHighlight(Targets, null)));
        return menu;
    }

    private MenuFlyoutItem HighlightItem(int color)
    {
        var item = new MenuFlyoutItem { Text = HighlightColors.All[color].Name, Icon = Ui.Swatch(HighlightColors.Get(color)) };
        item.Click += (_, _) => App.User.SetHighlight(Targets, color);
        return item;
    }

    private static MenuFlyoutItem Item(string text, string glyph, Action click)
    {
        var item = new MenuFlyoutItem { Text = text, Icon = Ui.Icon(glyph) };
        item.Click += (_, _) => click();
        return item;
    }

    // ------------------------------------------------------------ Right-click menu

    private void OpenMenu(FrameworkElement on, Point at, Token? token)
    {
        var menu = new MenuFlyout();
        if (_page.SelectedText.Length > 0) menu.Items.Add(Item("Copy selected text", Glyph.Copy, () => Ui.Copy(_page.SelectedText)));
        menu.Items.Add(Item($"Copy {Label}", Glyph.Copy, CopyVerses));
        var colors = new MenuFlyoutSubItem { Text = "Highlight", Icon = Ui.Icon(Glyph.Highlight) };
        for (var i = 0; i < HighlightColors.All.Length; i++) colors.Items.Add(HighlightItem(i));
        if (Targets.Any(App.User.Highlights.ContainsKey)) colors.Items.Add(Item("Remove highlight", Glyph.Clear, () => App.User.SetHighlight(Targets, null)));
        menu.Items.Add(colors);
        menu.Items.Add(Item(Targets.All(App.User.Bookmarks.ContainsKey) ? "Remove bookmark" : "Bookmark", Glyph.Bookmark, ToggleBookmark));
        menu.Items.Add(Item("Add a note", Glyph.Note, AddNote));
        menu.Items.Add(Item("Share", Glyph.Share, () => ShareText.Show(this, Label, Quote())));
        menu.Items.Add(Item("Listen from here", Glyph.Listen, () => App.Narrator.Play(Chapter, Ref.Number(Focus))));
        menu.Items.Add(new MenuFlyoutSeparator());

        var word = token == null ? "" : new string(token.Word.Where(c => char.IsLetter(c) || c is '\'' or '-').ToArray());
        if (word.Length > 0)
        {
            var strong = token!.Strongs.FirstOrDefault();
            if (strong != null) menu.Items.Add(Item($"“{word}” in the {(strong[0] == 'H' ? "Hebrew" : "Greek")}", Glyph.Translate, () => App.Window.Go(new StrongsRoute(strong))));
            menu.Items.Add(Item($"Find “{word}” in the KJV", Glyph.Search, () => App.Window.Go(new ConcordanceRoute(word))));
            menu.Items.Add(Item($"Define “{word}” (Webster's 1828)", Glyph.Dictionary, () => App.Window.Go(new DictionaryRoute(word))));
            menu.Items.Add(new MenuFlyoutSeparator());
        }
        menu.Items.Add(Item("Compare versions", Glyph.Compare, () => ShowStudy("compare")));
        menu.Items.Add(Item("Cross references", Glyph.Link, () => ShowStudy("refs")));
        menu.Items.Add(Item("Ask about this verse", Glyph.Ask, () => App.Window.Go(new AskRoute(Focus))));
        menu.ShowAt(on, new FlyoutShowOptions { Position = at });
    }

    private void ShowStudy(string view)
    {
        if (!App.Settings.StudyPane) ToggleStudyPane();
        _study.Open(view);
    }

    // ------------------------------------------------------------ Actions on the picked verses

    /// <summary>The verse the study tools are about.</summary>
    private new int Focus => _page.Selection.Count > 0 ? _page.Selection.Min : _study.VerseId;

    private IReadOnlyCollection<int> Targets => _page.Selection.Count > 0 ? _page.Selection : [Focus];

    private string Label => App.Bible.SetLabel(Targets);

    private string? _quote;

    /// <summary>The picked verses' words and reference, ready to paste.</summary>
    private string Quote() => _quote ?? "";

    private async Task LoadQuote()
    {
        var verses = await App.Bible.Verses(Targets);
        var text = verses.Count == 1 ? verses[0].Text : string.Join(' ', verses.Select(v => $"{v.Number} {v.Text}"));
        _quote = $"“{text}”\n{App.Bible.SetLabel(verses.Select(v => v.Id))} (KJV)";
    }

    public void CopyVerses()
    {
        var selected = _page.SelectedText;
        Ui.Copy(selected.Length > 0 ? selected : Quote());
        App.Window.Toast(selected.Length > 0 ? "Copied" : $"Copied {Label}");
    }

    public void ToggleBookmark() => App.User.ToggleBookmarks(_page.Selection.Count > 0
        ? _page.Selection.ToList() : [Ref.Verse(Chapter.Book, Chapter.Chapter, 0)]);

    public void AddNote()
    {
        var ids = Targets.Order().ToList();
        App.Window.Go(new NotesRoute(0, ids[0], ids.Count > 1 ? ids[^1] : 0));
    }

    private void OnSelection()
    {
        _study.Show([.. _page.Selection], Ref.Verse(Chapter.Book, Chapter.Chapter, 1));
        UpdateBookmark();
        Ui.Run(LoadQuote);
    }

    private void UpdateBookmark()
    {
        var picked = _page.Selection.Count > 0;
        _bookmark.IsChecked = picked ? _page.Selection.All(App.User.Bookmarks.ContainsKey)
            : App.User.Bookmarks.ContainsKey(Ref.Verse(Chapter.Book, Chapter.Chapter, 0));
        ToolTipService.SetToolTip(_bookmark, picked ? "Bookmark these verses (Ctrl+D)" : "Bookmark this chapter (Ctrl+D)");
    }

    // ------------------------------------------------------------ Moving around

    public void Go(int verseId) => Ui.Run(async () =>
    {
        await _page.Load(Ref.ChapterOf(verseId), Ref.Number(verseId) == 0 ? 0 : verseId);
        _where.Text = Title;
        if (_page.Selection.Count == 0) OnSelection();
        OnReading();
        TitleChanged?.Invoke(this);
    });

    // ------------------------------------------------------------ Listening

    /// <summary>Reads the open chapter aloud, or pauses it. A picked verse is where it starts.</summary>
    public void Listen()
    {
        if (App.Narrator.IsAt(Chapter)) App.Narrator.Toggle();
        else App.Narrator.Play(Chapter, _page.Selection.Count > 0 ? Ref.Number(_page.Selection.Min) : 0);
    }

    private void ShowReading()
    {
        var n = App.Narrator;
        if (n.State != Reading.Off) Go(Ref.Verse(n.Chapter.Book, n.Chapter.Chapter, n.Verse));
    }

    /// <summary>The chapter that was being read a moment ago.</summary>
    private ChapterRef? _read;

    private void OnReading()
    {
        var n = App.Narrator;
        ChapterRef? now = n.State == Reading.Off ? null : n.Chapter;
        var before = _read;
        _read = now;
        if (before is { } b && now is { } next && b != next && b == Chapter)
        {
            Go(Ref.Verse(next.Book, next.Chapter, 0)); // the page turns with the reading
            return;
        }
        var playing = n.IsAt(Chapter) && n.State == Reading.Playing;
        var name = playing ? "Pause the reading (Ctrl+L)" : "Listen (Ctrl+L)";
        if (_listen.Tag as string != name)
        {
            _listen.Tag = name;
            _listen.Icon = Ui.Icon(playing ? Glyph.Pause : Glyph.Listen);
            Ui.Named(_listen, name);
        }
        _page.ReadAlong(n.IsAt(Chapter) && n.Verse > 0 ? Ref.Verse(Chapter.Book, Chapter.Chapter, n.Verse) : 0);
    }

    public void Step(int by)
    {
        var i = App.Bible.IndexOf(Chapter) + by;
        if (i < 0 || i >= App.Bible.Chapters.Count) return;
        var c = App.Bible.Chapters[i];
        Go(Ref.Verse(c.Book, c.Chapter, 0));
        _page.FocusText();
    }

    public static void Zoom(int by) => App.Settings.Update(s => s.FontSize = by == 0 ? new Settings().FontSize : Math.Clamp(s.FontSize + by, 12, 44));

    public void FocusText() => _page.FocusText();

    public void ToggleStudyPane() => App.Settings.Update(s => s.StudyPane = !s.StudyPane);

    private void ResizeStudy(double by)
    {
        App.Settings.StudyPaneWidth = Math.Clamp(App.Settings.StudyPaneWidth + by, 300, Math.Max(300, ActualWidth - 360));
        LayoutStudy();
    }

    /// <summary>The study pane gives way when the window is too narrow for both.</summary>
    private void LayoutStudy()
    {
        var show = App.Settings.StudyPane && ActualWidth >= 760;
        _study.Visibility = show ? Visibility.Visible : Visibility.Collapsed;
        _studyColumn.Width = new GridLength(show ? Math.Min(App.Settings.StudyPaneWidth, ActualWidth - 360) : 0);
    }

    private void OnSettings()
    {
        _paragraphs.IsChecked = App.Settings.Paragraphs;
        _strongs.IsChecked = App.Settings.StrongsNumbers;
        _pane.IsChecked = App.Settings.StudyPane;
        LayoutStudy();
        _page.Render();
    }

    private void OnUserData()
    {
        _page.Render();
        UpdateBookmark();
        _study.Refresh();
    }
}
