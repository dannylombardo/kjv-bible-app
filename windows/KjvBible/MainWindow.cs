using KjvBible.Core;
using KjvBible.Pages;
using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI;
using Microsoft.UI.Input;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.Graphics;
using Windows.System;

namespace KjvBible;

/// <summary>The app window: search in the title bar, navigation on the left, Mica behind everything.</summary>
public sealed partial class MainWindow : Window
{
    private readonly Grid _root = new();
    private readonly TitleBar _titleBar;
    private readonly NavigationView _nav = new()
    {
        IsBackButtonVisible = NavigationViewBackButtonVisible.Collapsed, IsPaneToggleButtonVisible = false,
        IsSettingsVisible = true, OpenPaneLength = 232, AlwaysShowHeader = false, IsTitleBarAutoPaddingEnabled = false,
    };
    private readonly ContentControl _host = new()
    {
        HorizontalContentAlignment = HorizontalAlignment.Stretch, VerticalContentAlignment = VerticalAlignment.Stretch, IsTabStop = false,
    };
    private readonly AutoSuggestBox _search = new()
    {
        PlaceholderText = "Search, or go to a verse (Ctrl+E)", QueryIcon = new FontIcon { Glyph = Glyph.Search }, Width = 460, VerticalAlignment = VerticalAlignment.Center,
    };
    private readonly InfoBar _toast = new()
    {
        IsClosable = false, Severity = InfoBarSeverity.Success, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Bottom,
        Margin = new Thickness(0, 0, 0, 24),
    };
    private readonly DispatcherTimer _toastTimer = new() { Interval = TimeSpan.FromSeconds(2.5) };

    private readonly Dictionary<Type, AppPage> _pages = [];
    private readonly Stack<Route> _back = new();
    private readonly Stack<Route> _forward = new();
    private Route? _current;
    private RectInt32 _bounds;

    public Route? CurrentRoute => _current;
    internal FrameworkElement Root => _root;

    public MainWindow()
    {
        Title = "KJV Bible";
        SystemBackdrop = new MicaBackdrop();
        AppWindow.SetIcon(AppFolders.Asset("icon.ico"));
        ExtendsContentIntoTitleBar = true;
        _titleBar = new TitleBar
        {
            Title = "KJV Bible", IsBackButtonVisible = true, IsBackButtonEnabled = false, IsPaneToggleButtonVisible = true, Content = _search,
            IconSource = new ImageIconSource { ImageSource = new Microsoft.UI.Xaml.Media.Imaging.BitmapImage(new Uri(AppFolders.Asset("icon.png"))) },
        };
        _titleBar.BackRequested += (_, _) => GoBack();
        _titleBar.PaneToggleRequested += (_, _) => _nav.IsPaneOpen = !_nav.IsPaneOpen;

        BuildNavigation();
        BuildSearch();
        _toastTimer.Tick += (_, _) =>
        {
            _toastTimer.Stop();
            _toast.IsOpen = false;
        };

        _root.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        _root.RowDefinitions.Add(new RowDefinition());
        Grid.SetRow(_nav, 1);
        Grid.SetRow(_toast, 1);
        _root.Children.Add(_titleBar);
        _root.Children.Add(_nav);
        _root.Children.Add(_toast);
        Content = _root;
        SetTitleBar(_titleBar);

        AddShortcuts();
        ApplyTheme();
        App.Settings.Changed += ApplyTheme;
        RestoreBounds();
        AppWindow.Changed += (_, e) => { if ((e.DidSizeChange || e.DidPositionChange) && Presenter?.State == OverlappedPresenterState.Restored) _bounds = Bounds(); };
        AppWindow.Closing += (_, _) => SaveState();
    }

    private OverlappedPresenter? Presenter => AppWindow.Presenter as OverlappedPresenter;

    private new RectInt32 Bounds() => new(AppWindow.Position.X, AppWindow.Position.Y, AppWindow.Size.Width, AppWindow.Size.Height);

    // ------------------------------------------------------------ Navigation

    private void BuildNavigation()
    {
        void Item(string text, string glyph, Type route) => _nav.MenuItems.Add(new NavigationViewItem { Content = text, Icon = Ui.Icon(glyph), Tag = route });
        void Header(string text) => _nav.MenuItems.Add(new NavigationViewItemHeader { Content = text });
        Item("Home", Glyph.Home, typeof(HomeRoute));
        Item("Read", Glyph.Read, typeof(ReadRoute));
        Header("Study");
        Item("Concordance", Glyph.List, typeof(ConcordanceRoute));
        Item("Hebrew and Greek", Glyph.Translate, typeof(StrongsRoute));
        Item("Webster's 1828", Glyph.Dictionary, typeof(DictionaryRoute));
        Item("Compare versions", Glyph.Compare, typeof(CompareRoute));
        Item("Defending the KJV", Glyph.Shield, typeof(DefenseRoute));
        Header("Explore");
        Item("Atlas and journeys", Glyph.Globe, typeof(AtlasRoute));
        Item("Timeline", Glyph.Timeline, typeof(TimelineRoute));
        Item("Ask", Glyph.Ask, typeof(AskRoute));
        Header("Yours");
        Item("Saved verses", Glyph.Bookmark, typeof(SavedRoute));
        Item("Notes", Glyph.Note, typeof(NotesRoute));
        Item("Reading plans", Glyph.Calendar, typeof(PlansRoute));
        _nav.Content = _host;
        _nav.Loaded += (_, _) => SelectCurrent(); // it refuses a selection before it is on screen
        _nav.ItemInvoked += (_, e) =>
        {
            if (e.IsSettingsInvoked) Go(new SettingsRoute());
            else if (e.InvokedItemContainer?.Tag is Type t && Start(t) is { } route) Go(route);
        };
    }

    private static Route? Start(Type route) =>
        route == typeof(ReadRoute) ? new ReadRoute(0)
        : route == typeof(CompareRoute) ? new CompareRoute(App.Settings.LastVerse)
        : route == typeof(AskRoute) ? new AskRoute()
        : route == typeof(AtlasRoute) ? new AtlasRoute()
        : (Route?)Activator.CreateInstance(route, route.GetConstructors()[0].GetParameters().Select(p => p.DefaultValue).ToArray());

    private static AppPage Create(Route route) => route switch
    {
        ReadRoute => new ReadPage(),
        SearchRoute => new SearchPage(),
        ConcordanceRoute => new ConcordancePage(),
        StrongsRoute => new StrongsPage(),
        DictionaryRoute => new DictionaryPage(),
        CompareRoute => new ComparePage(),
        DefenseRoute => new DefensePage(),
        SavedRoute => new SavedPage(),
        NotesRoute => new NotesPage(),
        PlansRoute => new PlansPage(),
        TimelineRoute => new TimelinePage(),
        AtlasRoute => new AtlasPage(),
        AskRoute => new AskPage(),
        SettingsRoute => new SettingsPage(),
        _ => new HomePage(),
    };

    public void Go(Route route)
    {
        if (_current != null && _current != route)
        {
            _back.Push(_current is ReadRoute && Reader is { } r ? new ReadRoute(r.CurrentVerse) : _current);
            _forward.Clear();
        }
        Display(route);
    }

    public void GoBack() => Travel(_back, _forward);
    public void GoForward() => Travel(_forward, _back);

    private void Travel(Stack<Route> from, Stack<Route> to)
    {
        if (from.Count == 0 || _current == null) return;
        to.Push(_current is ReadRoute && Reader is { } r ? new ReadRoute(r.CurrentVerse) : _current);
        Display(from.Pop());
    }

    private void Display(Route route)
    {
        _current = route;
        if (!_pages.TryGetValue(route.GetType(), out var page)) _pages[route.GetType()] = page = Create(route);
        if (!ReferenceEquals(_host.Content, page))
        {
            _host.Content = page;
            Ui.FadeIn(page);
        }
        // Some controls ignore changes made before they are on screen, so a page is filled once it is.
        if (page.IsLoaded) page.Show(route);
        else
        {
            void Shown(object sender, RoutedEventArgs e)
            {
                page.Loaded -= Shown;
                if (_current == route) page.Show(route);
            }
            page.Loaded += Shown;
        }
        _titleBar.IsBackButtonEnabled = _back.Count > 0;
        if (_nav.IsLoaded) SelectCurrent();
    }

    private void SelectCurrent() => _nav.SelectedItem = _current is SettingsRoute ? _nav.SettingsItem
        : _nav.MenuItems.OfType<NavigationViewItem>().FirstOrDefault(i => (Type)i.Tag == _current?.GetType());

    public T? Page<T>() where T : AppPage => _pages.Values.OfType<T>().FirstOrDefault();

    private ReadPage? Reader => Page<ReadPage>();

    /// <summary>Opens what a command line, jump list item or link asks for; with nothing asked, the home page.</summary>
    public void Open(string[] args)
    {
        var route = args.Where(a => !a.StartsWith("--")).Select(Route.Parse).FirstOrDefault(r => r != null);
        if (route != null) Go(route);
        else if (_current == null) Go(new HomeRoute());
    }

    public void BringToFront()
    {
        if (Presenter?.State == OverlappedPresenterState.Minimized) Presenter.Restore();
        Activate();
        AppWindow.MoveInZOrderAtTop();
    }

    // ------------------------------------------------------------ Search

    private sealed record Suggestion(string Text, string Glyph, Route Route)
    {
        public override string ToString() => Text;
    }

    private void BuildSearch()
    {
        AutomationProperties.SetName(_search, "Search the Bible or go to a verse");
        _search.UpdateTextOnSelect = false;
        _search.TextChanged += (_, e) =>
        {
            if (e.Reason == AutoSuggestionBoxTextChangeReason.UserInput) _search.ItemsSource = Suggest(_search.Text.Trim());
        };
        _search.QuerySubmitted += (_, e) =>
        {
            var text = _search.Text.Trim();
            var route = (e.ChosenSuggestion as Suggestion)?.Route
                ?? (App.Bible.ParseReference(text) is { } id ? new ReadRoute(id) : text.Length > 0 ? new SearchRoute(text) : null);
            if (route == null) return;
            _search.Text = "";
            _search.ItemsSource = null;
            Go(route);
        };
    }

    private static List<Suggestion> Suggest(string text)
    {
        if (text.Length == 0) return [];
        var list = new List<Suggestion>();
        if (App.Bible.ParseReference(text) is { } id) list.Add(new($"Go to {App.Bible.Label(id)}", Glyph.Read, new ReadRoute(id)));
        else if (text.Length >= 2)
            list.AddRange(App.Bible.Books.Where(b => b.Name.Replace(" ", "").StartsWith(text.Replace(" ", ""), StringComparison.OrdinalIgnoreCase)).Take(4)
                .Select(b => new Suggestion($"Go to {b.Name}", Glyph.Read, new ReadRoute(Ref.Verse(b.Id, 1, 0)))));
        list.Add(new($"Search the Bible for “{text}”", Glyph.Search, new SearchRoute(text)));
        if (System.Text.RegularExpressions.Regex.IsMatch(text, @"^[HhGg]\d{1,4}$"))
            list.Add(new($"Strong's {text.ToUpperInvariant()}", Glyph.Translate, new StrongsRoute(text.ToUpperInvariant())));
        else if (!text.Contains(' ') && text.All(char.IsLetter))
        {
            list.Add(new($"“{text}” in the concordance", Glyph.List, new ConcordanceRoute(text)));
            list.Add(new($"“{text}” in Webster's 1828", Glyph.Dictionary, new DictionaryRoute(text)));
        }
        return list;
    }

    // ------------------------------------------------------------ Keyboard and mouse

    private void AddShortcuts()
    {
        _root.KeyboardAcceleratorPlacementMode = KeyboardAcceleratorPlacementMode.Hidden;
        void Key(VirtualKey key, VirtualKeyModifiers modifiers, Action action)
        {
            var a = new KeyboardAccelerator { Key = key, Modifiers = modifiers };
            a.Invoked += (_, e) =>
            {
                e.Handled = true;
                action();
            };
            _root.KeyboardAccelerators.Add(a);
        }
        const VirtualKeyModifiers ctrl = VirtualKeyModifiers.Control, alt = VirtualKeyModifiers.Menu, shift = VirtualKeyModifiers.Shift;
        void Reading(VirtualKey key, VirtualKeyModifiers modifiers, Action<ReadPage> action) => Key(key, modifiers, () =>
        {
            if (_current is not ReadRoute) Go(new ReadRoute(0));
            if (Reader is { } r) action(r);
        });
        Key(VirtualKey.E, ctrl, FocusSearch);
        Key(VirtualKey.F, ctrl, FocusSearch);
        Key(VirtualKey.G, ctrl, FocusSearch);
        Key(VirtualKey.Left, alt, GoBack);
        Key(VirtualKey.Right, alt, GoForward);
        Key(VirtualKey.F11, VirtualKeyModifiers.None, ToggleFullScreen);
        Key((VirtualKey)188, ctrl, () => Go(new SettingsRoute()));
        Reading(VirtualKey.T, ctrl, r => r.NewTab());
        Reading(VirtualKey.W, ctrl, r => r.CloseTab());
        Reading(VirtualKey.Tab, ctrl, r => r.NextTab(1));
        Reading(VirtualKey.Tab, ctrl | shift, r => r.NextTab(-1));
        Reading(VirtualKey.D, ctrl, r => r.Active.ToggleBookmark());
        Reading(VirtualKey.N, ctrl, r => r.Active.AddNote());
        Reading(VirtualKey.C, ctrl | shift, r => r.Active.CopyVerses());
        Reading(VirtualKey.L, ctrl, r => r.Active.Listen());
        Reading(VirtualKey.F9, VirtualKeyModifiers.None, r => r.Active.ToggleStudyPane());
        foreach (var plus in new[] { VirtualKey.Add, (VirtualKey)187 }) Key(plus, ctrl, () => ReaderView.Zoom(1));
        foreach (var minus in new[] { VirtualKey.Subtract, (VirtualKey)189 }) Key(minus, ctrl, () => ReaderView.Zoom(-1));
        Key(VirtualKey.Number0, ctrl, () => ReaderView.Zoom(0));

        _root.AddHandler(UIElement.PointerPressedEvent, new PointerEventHandler((_, e) =>
        {
            var p = e.GetCurrentPoint(_root).Properties;
            if (p.IsXButton1Pressed) GoBack();
            else if (p.IsXButton2Pressed) GoForward();
        }), true);
    }

    private void FocusSearch() => _search.Focus(FocusState.Keyboard);

    private void ToggleFullScreen() => AppWindow.SetPresenter(
        AppWindow.Presenter.Kind == AppWindowPresenterKind.FullScreen ? AppWindowPresenterKind.Overlapped : AppWindowPresenterKind.FullScreen);

    // ------------------------------------------------------------ Window

    private void ApplyTheme()
    {
        _root.RequestedTheme = App.Settings.ElementTheme;
        AppWindow.TitleBar.PreferredTheme = App.Settings.Theme switch
        {
            "light" => TitleBarTheme.Light, "dark" => TitleBarTheme.Dark, _ => TitleBarTheme.UseDefaultAppMode,
        };
    }

    public void Toast(string message)
    {
        _toast.Message = message;
        _toast.IsOpen = true;
        _toastTimer.Stop();
        _toastTimer.Start();
    }

    private void RestoreBounds()
    {
        if (Presenter is { } p)
        {
            p.PreferredMinimumWidth = 560;
            p.PreferredMinimumHeight = 480;
        }
        if (App.Settings.WindowBounds is [var x, var y, var w, var h] && w > 300 && h > 300)
        {
            var saved = new RectInt32(x, y, w, h);
            var area = DisplayArea.GetFromRect(saved, DisplayAreaFallback.Nearest).WorkArea;
            saved.Width = Math.Min(w, area.Width);
            saved.Height = Math.Min(h, area.Height);
            saved.X = Math.Clamp(x, area.X, area.X + area.Width - saved.Width);
            saved.Y = Math.Clamp(y, area.Y, area.Y + area.Height - saved.Height);
            AppWindow.MoveAndResize(saved);
        }
        else
        {
            var area = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
            var size = new SizeInt32((int)(area.Width * 0.78), (int)(area.Height * 0.86));
            AppWindow.MoveAndResize(new RectInt32(area.X + (area.Width - size.Width) / 2, area.Y + (area.Height - size.Height) / 2, size.Width, size.Height));
        }
        _bounds = Bounds();
        if (App.Settings.Maximized) Presenter?.Maximize();
    }

    private void SaveState()
    {
        Page<NotesPage>()?.SaveNow();
        Reader?.Remember();
        App.Settings.WindowBounds = [_bounds.X, _bounds.Y, _bounds.Width, _bounds.Height];
        App.Settings.Maximized = Presenter?.State == OverlappedPresenterState.Maximized;
        App.Settings.Save();
    }
}
