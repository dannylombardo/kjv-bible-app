using KjvBible.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Documents;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Windows.ApplicationModel.DataTransfer;
using Windows.Foundation;
using Windows.UI;

namespace KjvBible;

/// <summary>Icons from Segoe Fluent Icons, the Windows icon font.</summary>
public static class Glyph
{
    public const string Home = "\uE80F", Read = "\uE736", Search = "\uE721", Library = "\uE8F1", Dictionary = "\uE82D", Translate = "\uE8C1",
        Compare = "\uE89A", Shield = "\uEA18", Bookmark = "\uE734", BookmarkFilled = "\uE735", Note = "\uE70B", Calendar = "\uE787", Timeline = "\uE81C",
        Globe = "\uE909", Pin = "\uE707", Route = "\uE7AD", Ask = "\uE8BD", Settings = "\uE713", Copy = "\uE8C8", Share = "\uE72D",
        Highlight = "\uE7E6", Previous = "\uE76B", Next = "\uE76C", Pane = "\uE90D", Font = "\uE8D2", Paragraph = "\uE8E4", Numbers = "\uE8C1",
        Add = "\uE710", Delete = "\uE74D", Check = "\uE73E", More = "\uE712", NewWindow = "\uE8A7", ZoomIn = "\uE8A3", ZoomOut = "\uE71F",
        Play = "\uE768", Pause = "\uE769", Listen = "\uE7F6", PreviousTrack = "\uE892", NextTrack = "\uE893", Refresh = "\uE72C", Stop = "\uE71A", Send = "\uE724", Download = "\uE896", Link = "\uE71B", Sun = "\uE706",
        List = "\uE8FD", Clear = "\uE894", FullScreen = "\uE740", Dot = "\uF136";
}

/// <summary>Short builders for the controls the pages are made of.</summary>
public static class Ui
{
    public static Style Style(string key) => (Style)Application.Current.Resources[key];

    public static TextBlock Text(string text, string style = "Body", int lines = 0)
    {
        var t = new TextBlock { Text = text, Style = Style(style), TextWrapping = TextWrapping.Wrap };
        if (lines > 0)
        {
            t.MaxLines = lines;
            t.TextTrimming = TextTrimming.CharacterEllipsis;
        }
        return t;
    }

    /// <summary>Text the user can select and copy.</summary>
    public static TextBlock Selectable(string text, string style = "Body")
    {
        var t = Text(text, style);
        t.IsTextSelectionEnabled = true;
        return t;
    }

    public static FontIcon Icon(string glyph, double size = 16) => new() { Glyph = glyph, FontSize = size };

    public static StackPanel Column(double spacing, params UIElement?[] children) => Stack(Orientation.Vertical, spacing, children);

    public static StackPanel Row(double spacing, params UIElement?[] children) => Stack(Orientation.Horizontal, spacing, children);

    private static StackPanel Stack(Orientation orientation, double spacing, UIElement?[] children)
    {
        var p = new StackPanel { Orientation = orientation, Spacing = spacing };
        foreach (var c in children) if (c != null) p.Children.Add(c);
        return p;
    }

    public static WrapPanel Wrap(double spacing, IEnumerable<UIElement> children)
    {
        var p = new WrapPanel { Spacing = spacing };
        foreach (var c in children) p.Children.Add(c);
        return p;
    }

    /// <summary>A grid of one row; widths as in XAML: "Auto", "*", "2*", "320".</summary>
    public static Grid Columns(string widths, params FrameworkElement?[] children)
    {
        var g = new Grid();
        foreach (var w in widths.Split(',')) g.ColumnDefinitions.Add(new ColumnDefinition { Width = Length(w) });
        for (var i = 0; i < children.Length; i++)
            if (children[i] is { } c)
            {
                Grid.SetColumn(c, i);
                g.Children.Add(c);
            }
        return g;
    }

    public static Grid Rows(string heights, params FrameworkElement?[] children)
    {
        var g = new Grid();
        foreach (var h in heights.Split(',')) g.RowDefinitions.Add(new RowDefinition { Height = Length(h) });
        for (var i = 0; i < children.Length; i++)
            if (children[i] is { } c)
            {
                Grid.SetRow(c, i);
                g.Children.Add(c);
            }
        return g;
    }

    private static GridLength Length(string s) => s == "Auto" ? GridLength.Auto
        : s.EndsWith('*') ? new GridLength(s.Length == 1 ? 1 : double.Parse(s[..^1]), GridUnitType.Star) : new GridLength(double.Parse(s));

    public static Border Boxed(UIElement child, string style = "Card") => new() { Child = child, Style = Style(style) };

    public static Border Badge(string text, bool critical = false) => new()
    {
        Style = Style(critical ? "CriticalBadge" : "Badge"),
        Child = new TextBlock { Text = text, Style = Style("Caption") },
        VerticalAlignment = VerticalAlignment.Center,
    };

    public static Border StrongBadge(string strong) => Badge(BibleStore.ShowStrong(strong));

    public static Button Button(string text, string? glyph, Action click, bool accent = false)
    {
        var b = new Button { Content = glyph == null ? text : Row(8, Icon(glyph, 14), new TextBlock { Text = text }) };
        if (accent) b.Style = Style("AccentButtonStyle");
        AutomationProperties.SetName(b, text);
        b.Click += (_, _) => click();
        return b;
    }

    /// <summary>An icon-only button with a tooltip.</summary>
    public static Button IconButton(string glyph, string name, Action click)
    {
        var b = new Button { Content = Icon(glyph), Style = Style("QuietButton") };
        Named(b, name);
        b.Click += (_, _) => click();
        return b;
    }

    public static HyperlinkButton Link(string text, Action click)
    {
        var b = new HyperlinkButton { Content = new TextBlock { Text = text, TextWrapping = TextWrapping.Wrap }, Style = Style("Link") };
        AutomationProperties.SetName(b, text);
        b.Click += (_, _) => click();
        return b;
    }

    public static Button CardButton(string name, UIElement content, Action click)
    {
        var b = new Button { Content = content, Style = Style("CardButton") };
        AutomationProperties.SetName(b, name);
        b.Click += (_, _) => click();
        return b;
    }

    public static T Named<T>(T element, string name) where T : FrameworkElement
    {
        AutomationProperties.SetName(element, name);
        ToolTipService.SetToolTip(element, name);
        return element;
    }

    public static T Margin<T>(T element, double left, double top, double right, double bottom) where T : FrameworkElement
    {
        element.Margin = new Thickness(left, top, right, bottom);
        return element;
    }

    public static ProgressRing Busy() => new() { IsActive = true, Width = 32, Height = 32, Margin = new Thickness(24) };

    /// <summary>A scrolling page body, centered and no wider than is comfortable to read.</summary>
    public static ScrollViewer Page(UIElement content, double width = 1000) => new()
    {
        HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
        Content = new Border { Child = content, MaxWidth = width, Padding = new Thickness(36, 24, 36, 48) },
    };

    /// <summary>A virtualized list whose rows are built in code.</summary>
    public static ListView List<T>(Func<T, UIElement> row, Action<T>? click = null, Func<T, string>? name = null)
    {
        var list = new RowList(item => item is T t ? row(t) : null, item => item is T t && name != null ? name(t) : null)
        {
            SelectionMode = ListViewSelectionMode.None,
            IsItemClickEnabled = click != null,
            ItemContainerStyle = Style("Row"),
            ItemContainerTransitions = [],
            Padding = new Thickness(0, 0, 0, 24),
        };
        if (click != null) list.ItemClick += (_, e) => { if (e.ClickedItem is T item) click(item); };
        return list;
    }

    public static AutoSuggestBox SearchBox(string placeholder, Action<string> changed, int delay = 180)
    {
        var box = new AutoSuggestBox { PlaceholderText = placeholder, QueryIcon = new FontIcon { Glyph = Glyph.Search } };
        AutomationProperties.SetName(box, placeholder);
        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(delay) };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            changed(box.Text);
        };
        box.TextChanged += (_, e) =>
        {
            timer.Stop();
            if (e.Reason != AutoSuggestionBoxTextChangeReason.ProgrammaticChange) timer.Start();
        };
        box.QuerySubmitted += (_, _) =>
        {
            timer.Stop();
            changed(box.Text);
        };
        return box;
    }

    /// <summary>Text with the given words in bold.</summary>
    public static TextBlock Emphasized(string text, IReadOnlyCollection<string> words, bool prefixes = false, int lines = 0)
    {
        var t = Text("", "Body", lines);
        if (words.Count == 0)
        {
            t.Text = text;
            return t;
        }
        var pattern = $@"\b(?:{string.Join('|', words.OrderByDescending(w => w.Length).Select(System.Text.RegularExpressions.Regex.Escape))}){(prefixes ? @"[\w']*" : @"\b")}";
        var last = 0;
        foreach (System.Text.RegularExpressions.Match m in System.Text.RegularExpressions.Regex.Matches(text, pattern, System.Text.RegularExpressions.RegexOptions.IgnoreCase))
        {
            t.Inlines.Add(new Run { Text = text[last..m.Index] });
            t.Inlines.Add(new Run { Text = m.Value, FontWeight = FontWeights.Bold });
            last = m.Index + m.Length;
        }
        t.Inlines.Add(new Run { Text = text[last..] });
        return t;
    }

    /// <summary>Lexicon definitions carry simple HTML: bold, italic and line breaks.</summary>
    public static TextBlock Html(string html, string style = "Body")
    {
        var t = Selectable("", style);
        bool bold = false, italic = false;
        foreach (var part in System.Text.RegularExpressions.Regex.Split(html.Replace("__", "\u2003"), "(<[^>]*>)"))
        {
            if (part.StartsWith('<') && part.EndsWith('>'))
            {
                switch (part.Trim('<', '>', ' ').ToLowerInvariant())
                {
                    case "b" or "strong": bold = true; break;
                    case "/b" or "/strong": bold = false; break;
                    case "i" or "em": italic = true; break;
                    case "/i" or "/em": italic = false; break;
                    case "br" or "br/" or "br /": t.Inlines.Add(new LineBreak()); break;
                }
            }
            else if (part.Length > 0)
            {
                t.Inlines.Add(new Run
                {
                    Text = System.Net.WebUtility.HtmlDecode(part),
                    FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal,
                    FontStyle = italic ? Windows.UI.Text.FontStyle.Italic : Windows.UI.Text.FontStyle.Normal,
                });
            }
        }
        return t;
    }

    /// <summary>The red of the theme the window shows, for runs of text, which can't follow the theme by themselves.</summary>
    public static Brush Critical => new SolidColorBrush(App.Window.Root.ActualTheme == ElementTheme.Dark
        ? Color.FromArgb(255, 0xFF, 0x99, 0xA4) : Color.FromArgb(255, 0xC4, 0x2B, 0x1C));

    public static Brush Resource(string key) => (Brush)Application.Current.Resources[key];

    public static SolidColorBrush Brush(Color c) => new(c);

    public static FontIcon Swatch(Color color) => new() { Glyph = "\uE91F", Foreground = new SolidColorBrush(color) };

    /// <summary>Content appears with the small upward fade Windows apps use.</summary>
    public static void FadeIn(UIElement element)
    {
        if (!new Windows.UI.ViewManagement.UISettings().AnimationsEnabled) return;
        var transform = new TranslateTransform();
        element.RenderTransform = transform;
        var ease = new CubicEase { EasingMode = EasingMode.EaseOut };
        var fade = new DoubleAnimation { From = 0, To = 1, Duration = TimeSpan.FromMilliseconds(200) };
        var rise = new DoubleAnimation { From = 18, To = 0, Duration = TimeSpan.FromMilliseconds(300), EasingFunction = ease };
        Storyboard.SetTarget(fade, element);
        Storyboard.SetTargetProperty(fade, "Opacity");
        Storyboard.SetTarget(rise, transform);
        Storyboard.SetTargetProperty(rise, "Y");
        var s = new Storyboard();
        s.Children.Add(fade);
        s.Children.Add(rise);
        s.Begin();
    }

    public static void Copy(string text)
    {
        var data = new DataPackage();
        data.SetText(text);
        Clipboard.SetContent(data);
        Clipboard.Flush();
    }

    /// <summary>Runs work from an event handler and logs what goes wrong instead of losing it.</summary>
    public static async void Run(Func<Task> work)
    {
        try
        {
            await work();
        }
        catch (Exception e)
        {
            Platform.AppFolders.Log("Page", e);
        }
    }
}

/// <summary>A list that asks for each row's content as the row comes into view.</summary>
public sealed partial class RowList : ListView
{
    private const string Shell = """
        <DataTemplate xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation">
            <ContentControl HorizontalContentAlignment="Stretch" IsTabStop="False" />
        </DataTemplate>
        """;

    public RowList(Func<object, UIElement?> row, Func<object, string?> name)
    {
        ItemTemplate = (DataTemplate)Microsoft.UI.Xaml.Markup.XamlReader.Load(Shell);
        ContainerContentChanging += (_, e) =>
        {
            if (e.ItemContainer.ContentTemplateRoot is not ContentControl shell) return;
            shell.Content = e.InRecycleQueue ? null : row(e.Item);
            if (!e.InRecycleQueue) AutomationProperties.SetName(e.ItemContainer, name(e.Item) ?? "");
            e.Handled = true;
        };
    }

    /// <summary>For the self test: rows on screen, and how many of them show something.</summary>
    internal string? FirstRow => Items.Count == 0 ? null : $"{Items[0]?.GetType()}, {(ContainerFromIndex(0) as ListViewItem)?.ContentTemplateRoot}";

    internal (int Items, int Rows, int Filled) Describe()
    {
        var rows = Enumerable.Range(0, Items.Count).Take(200).Select(ContainerFromIndex).OfType<ListViewItem>().ToList();
        return (Items.Count, rows.Count, rows.Count(r => r.ContentTemplateRoot is ContentControl { Content: UIElement } && r.ActualHeight > 10));
    }
}

/// <summary>Lays children out left to right, wrapping onto new lines.</summary>
public sealed partial class WrapPanel : Panel
{
    public double Spacing { get; set; }

    protected override Size MeasureOverride(Size available) => Layout(available.Width, measure: available);

    protected override Size ArrangeOverride(Size final)
    {
        Layout(final.Width, measure: null);
        return final;
    }

    private Size Layout(double width, Size? measure)
    {
        double x = 0, y = 0, line = 0, widest = 0;
        foreach (var child in Children)
        {
            if (measure is { } m) child.Measure(new Size(m.Width, double.PositiveInfinity));
            var size = child.DesiredSize;
            if (x > 0 && x + size.Width > width + 0.5)
            {
                x = 0;
                y += line + Spacing;
                line = 0;
            }
            if (measure == null) child.Arrange(new Rect(x, y, size.Width, size.Height));
            x += size.Width + Spacing;
            widest = Math.Max(widest, x - Spacing);
            line = Math.Max(line, size.Height);
        }
        return new Size(widest, y + line);
    }
}

/// <summary>A grid of equal cards that fits as many columns as the width allows.</summary>
public sealed partial class CardGrid : Panel
{
    public double MinCardWidth { get; set; } = 220;
    public double Spacing { get; set; } = 12;

    public CardGrid(double minWidth, IEnumerable<UIElement> children)
    {
        MinCardWidth = minWidth;
        foreach (var c in children) Children.Add(c);
    }

    private int ColumnCount(double width) => Math.Max(1, (int)((width + Spacing) / (MinCardWidth + Spacing)));

    protected override Size MeasureOverride(Size available)
    {
        var columns = ColumnCount(available.Width);
        var w = (available.Width - (columns - 1) * Spacing) / columns;
        double height = 0, line = 0;
        for (var i = 0; i < Children.Count; i++)
        {
            Children[i].Measure(new Size(w, double.PositiveInfinity));
            line = Math.Max(line, Children[i].DesiredSize.Height);
            if ((i + 1) % columns == 0 || i == Children.Count - 1)
            {
                height += line + (height > 0 ? Spacing : 0);
                line = 0;
            }
        }
        return new Size(available.Width, height);
    }

    protected override Size ArrangeOverride(Size final)
    {
        var columns = ColumnCount(final.Width);
        var w = (final.Width - (columns - 1) * Spacing) / columns;
        double y = 0;
        for (var row = 0; row * columns < Children.Count; row++)
        {
            var cells = Children.Skip(row * columns).Take(columns).ToList();
            var h = cells.Max(c => c.DesiredSize.Height);
            for (var i = 0; i < cells.Count; i++) cells[i].Arrange(new Rect(i * (w + Spacing), y, w, h));
            y += h + Spacing;
        }
        return final;
    }
}
