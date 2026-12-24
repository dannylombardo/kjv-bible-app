using System.Text;
using KjvBible.Core;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Documents;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;
using Windows.System;
using Windows.UI;

namespace KjvBible.Reader;

/// <summary>
/// One chapter as a page of text. The whole chapter is one text control, so dragging selects across verses like in
/// any Windows document, while a click picks verses (Ctrl and Shift extend) for highlighting, notes and study.
/// </summary>
public sealed partial class ChapterView : UserControl
{
    /// <summary>A stretch of a verse's text on screen, with the words in it.</summary>
    private sealed record Piece(Run Run, int VerseId, int FirstToken, int[] Starts);

    private enum MarkKind { Note, Place }

    private readonly ScrollViewer _scroll = new() { HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Hidden, IsTabStop = true, UseSystemFocusVisuals = false };
    /// <summary>The scroll viewer's own bar fades away. This one stays, because its length tells how long the chapter is.</summary>
    private readonly ScrollBar _bar = new()
    {
        Orientation = Orientation.Vertical, IndicatorMode = ScrollingIndicatorMode.MouseIndicator, HorizontalAlignment = HorizontalAlignment.Right, SmallChange = 48,
    };
    private readonly RichTextBlock _text = new()
    {
        IsTextSelectionEnabled = true, TextWrapping = TextWrapping.Wrap,
        TextReadingOrder = TextReadingOrder.UseFlowDirection, // or a verse that opens with a Hebrew letter, as in Psalm 119, runs right to left
    };
    private readonly StackPanel _header = new() { HorizontalAlignment = HorizontalAlignment.Center, Spacing = 2 };
    private readonly Grid _footer = new() { Margin = new Thickness(0, 36, 0, 0) };
    private readonly StackPanel _column = new();
    private readonly Popup _card = new() { IsHitTestVisible = false };
    private readonly Microsoft.UI.Dispatching.DispatcherQueueTimer _hover;
    private readonly Microsoft.UI.Dispatching.DispatcherQueueTimer _flash;

    private readonly List<Piece> _pieces = [];
    private readonly List<(Run Run, int Start)> _runs = [];
    private readonly List<(Run Run, int VerseId, MarkKind Kind)> _marks = [];
    /// <summary>Where each verse's text starts and ends, counted in characters, for the text highlighters.</summary>
    private readonly Dictionary<int, (int Start, int Length)> _ranges = [];

    private List<Verse> _verses = [];
    private Dictionary<int, List<Token>> _tokens = [];
    private HashSet<int> _places = [];
    private int _loading;
    private int _anchor;
    private int _flashVerse;
    private int _reading;
    private Point _pressed;
    private Point _pointer;

    public ChapterRef Chapter { get; private set; }

    /// <summary>The picked verses, in order.</summary>
    public SortedSet<int> Selection { get; } = [];

    public event Action? SelectionChanged;
    public event Action<int>? ChapterStep;
    public event Action<int>? NoteOpened;
    /// <summary>Raised for a right-click: where, and the word under the pointer if there is one.</summary>
    public event Action<FrameworkElement, Point, Token?>? MenuRequested;

    public ChapterView()
    {
        _column.Children.Add(_header);
        _column.Children.Add(_text);
        _column.Children.Add(_footer);
        _scroll.Content = new Border { Child = _column, Padding = new Thickness(32, 24, 32, 72) };
        Content = new Grid { Children = { _scroll, _bar, _card } };
        AutomationProperties.SetName(_text, "Chapter text");

        _hover = DispatcherQueue.CreateTimer();
        _hover.Interval = TimeSpan.FromMilliseconds(550);
        _hover.IsRepeating = false;
        _hover.Tick += (_, _) => Ui.Run(ShowWordCard);
        _flash = DispatcherQueue.CreateTimer();
        _flash.Interval = TimeSpan.FromMilliseconds(1800);
        _flash.IsRepeating = false;
        _flash.Tick += (_, _) =>
        {
            _flashVerse = 0;
            Paint();
        };

        // The text control handles the pointer itself for text selection, so listen to handled events too.
        _text.AddHandler(PointerPressedEvent, new PointerEventHandler((_, e) => _pressed = e.GetCurrentPoint(_text).Position), true);
        _text.AddHandler(PointerReleasedEvent, new PointerEventHandler(OnReleased), true);
        _text.PointerMoved += (_, e) =>
        {
            var p = e.GetCurrentPoint(_text).Position;
            if (Math.Abs(p.X - _pointer.X) + Math.Abs(p.Y - _pointer.Y) < 3) return;
            _pointer = p;
            HideWordCard();
            if (App.Settings.WordCards && e.Pointer.PointerDeviceType == PointerDeviceType.Mouse) _hover.Start();
        };
        _text.PointerExited += (_, _) => HideWordCard();
        _scroll.ViewChanging += (_, _) => HideWordCard();
        _scroll.ViewChanged += (_, _) => UpdateBar();
        _scroll.SizeChanged += (_, _) => UpdateBar();
        ((FrameworkElement)_scroll.Content).SizeChanged += (_, _) => UpdateBar();
        _bar.Scroll += (_, e) => _scroll.ChangeView(null, e.NewValue, null, disableAnimation: true);
        _text.ContextFlyout = null;
        _text.SelectionFlyout = null;
        _text.ContextMenuOpening += (_, e) =>
        {
            e.Handled = true;
            var at = _text.TransformToVisual(_text).TransformPoint(_pointer);
            OpenMenu(at);
        };
        _text.RightTapped += (_, e) =>
        {
            e.Handled = true;
            OpenMenu(e.GetPosition(_text));
        };
        // The text control would copy its layout characters too, so Ctrl+C is answered before it gets there.
        _text.PreviewKeyDown += (_, e) =>
        {
            if (e.Key != VirtualKey.C || !Down(VirtualKey.Control) || Down(VirtualKey.Shift) || SelectedText.Length == 0) return;
            e.Handled = true;
            Ui.Copy(SelectedText);
        };
        KeyDown += OnKey;
        ActualThemeChanged += (_, _) => Render();
        Unloaded += (_, _) => HideWordCard();
    }

    /// <summary>The handle is as much of the bar as the window shows of the chapter.</summary>
    private void UpdateBar()
    {
        if (_bar.ViewportSize != _scroll.ViewportHeight)
        {
            _bar.ViewportSize = _bar.LargeChange = _scroll.ViewportHeight;
            _bar.Maximum = 0; // the bar sizes its handle again only when its range changes
        }
        // With nothing to scroll the bar would hide its handle, instead of letting it fill the bar.
        _bar.Maximum = Math.Max(_scroll.ScrollableHeight, 1);
        _bar.Value = _scroll.VerticalOffset;
    }

    // ------------------------------------------------------------ Loading

    public async Task Load(ChapterRef chapter, int flashVerse = 0)
    {
        var mine = ++_loading;
        if (chapter != Chapter || _verses.Count == 0)
        {
            var verses = App.Bible.Chapter(chapter);
            var tokens = App.Bible.Markup(chapter);
            var places = App.Bible.VersesWithPlaces(chapter);
            var events = App.Bible.TimelineFor(chapter);
            var journeys = App.Bible.JourneysFor(chapter);
            await Task.WhenAll(verses, tokens, places, events, journeys);
            if (mine != _loading) return;
            Chapter = chapter;
            (_verses, _tokens, _places) = (verses.Result, tokens.Result, places.Result);
            BuildHeader(events.Result.FirstOrDefault(), journeys.Result);
            BuildFooter();
            if (Selection.RemoveWhere(v => Ref.ChapterOf(v) != chapter) > 0) SelectionChanged?.Invoke();
            Render();
            _scroll.UpdateLayout();
            _scroll.ChangeView(null, 0, null, disableAnimation: true);
            Ui.FadeIn(_column);
        }
        if (flashVerse > 0) Reveal(flashVerse);
    }

    private void BuildHeader(TimelineItem? first, List<Journey> journeys)
    {
        _header.Children.Clear();
        _header.Children.Add(new TextBlock
        {
            Text = App.Bible.Book(Chapter.Book)!.Name.ToUpperInvariant(), CharacterSpacing = 160, FontSize = 13,
            FontWeight = FontWeights.SemiBold, HorizontalAlignment = HorizontalAlignment.Center, Tag = "accent",
        });
        _header.Children.Add(new TextBlock
        {
            Text = Chapter.Chapter.ToString(), FontSize = 52, FontWeight = FontWeights.Light, HorizontalAlignment = HorizontalAlignment.Center, Tag = "ink",
        });
        var links = new List<UIElement>();
        if (first != null) links.Add(HeaderLink(Glyph.Timeline, $"{Years.Label(first.Start)} · {first.Title}", null, new TimelineRoute(first.Id)));
        links.AddRange(journeys.Take(3).Select(j => HeaderLink(Glyph.Route, j.Name, j.Color, new AtlasRoute(Journey: j.Id))));
        if (links.Count > 0)
        {
            var row = Ui.Wrap(4, links);
            row.HorizontalAlignment = HorizontalAlignment.Center;
            _header.Children.Add(row);
        }
        _header.Margin = new Thickness(0, 0, 0, 20);
    }

    private static Button HeaderLink(string glyph, string text, string? color, Route route)
    {
        var icon = Ui.Icon(glyph, 14);
        if (color != null) icon.Foreground = new SolidColorBrush(ReadingPalette.Rgb(Convert.ToUInt32(color.TrimStart('#'), 16)));
        var b = new Button { Style = Ui.Style("QuietButton"), Content = Ui.Row(6, icon, Ui.Text(text, "Caption", 1)) };
        AutomationProperties.SetName(b, text);
        b.Click += (_, _) => App.Window.Go(route);
        return b;
    }

    private void BuildFooter()
    {
        _footer.Children.Clear();
        var i = App.Bible.IndexOf(Chapter);
        if (i > 0)
        {
            var b = Ui.Button(App.Bible.Label(App.Bible.Chapters[i - 1]), Glyph.Previous, () => ChapterStep?.Invoke(-1));
            b.HorizontalAlignment = HorizontalAlignment.Left;
            _footer.Children.Add(b);
        }
        if (i < App.Bible.Chapters.Count - 1)
        {
            var b = new Button { Content = Ui.Row(8, new TextBlock { Text = App.Bible.Label(App.Bible.Chapters[i + 1]) }, Ui.Icon(Glyph.Next, 14)) };
            b.Click += (_, _) => ChapterStep?.Invoke(1);
            b.HorizontalAlignment = HorizontalAlignment.Right;
            _footer.Children.Add(b);
        }
    }

    // ------------------------------------------------------------ Text

    private (Color Accent, Color Ink, Color Red, Color Faint, Brush? Paper) Colors()
    {
        var dark = ActualTheme == ElementTheme.Dark;
        var palette = ReadingPalette.Get(App.Settings.Page);
        var red = dark ? ReadingPalette.Rgb(0xFF8A80) : ReadingPalette.Rgb(0xB3261E);
        if (palette.Key == "windows")
        {
            var ui = new Windows.UI.ViewManagement.UISettings();
            var accent = ui.GetColorValue(dark ? Windows.UI.ViewManagement.UIColorType.AccentLight2 : Windows.UI.ViewManagement.UIColorType.AccentDark1);
            return (accent, dark ? Microsoft.UI.Colors.White : Color.FromArgb(0xE4, 0, 0, 0), red,
                dark ? Color.FromArgb(0xC5, 255, 255, 255) : Color.FromArgb(0x9E, 0, 0, 0), null);
        }
        var ink = ReadingPalette.Rgb(dark ? palette.DarkInk : palette.Ink);
        return (ReadingPalette.Rgb(dark ? palette.DarkAccent : palette.Accent), ink, red, Color.FromArgb(0xA6, ink.R, ink.G, ink.B),
            new SolidColorBrush(ReadingPalette.Rgb(dark ? palette.DarkPaper : palette.Paper)));
    }

    /// <summary>Builds the text again, after a change of chapter, settings or theme.</summary>
    public void Render()
    {
        if (_verses.Count == 0) return;
        HideWordCard();
        var s = App.Settings;
        var (accent, ink, red, faint, paper) = Colors();
        Brush accentBrush = new SolidColorBrush(accent), inkBrush = new SolidColorBrush(ink), redBrush = new SolidColorBrush(red),
            faintBrush = new SolidColorBrush(faint);

        _scroll.Background = paper;
        _column.MaxWidth = s.ColumnWidth;
        foreach (var t in _header.Children.OfType<TextBlock>()) t.Foreground = (string)t.Tag == "accent" ? accentBrush : inkBrush;
        _text.FontFamily = ReadingFont.Get(s.Font).Family;
        _text.FontSize = s.FontSize;
        _text.FontWeight = new Windows.UI.Text.FontWeight((ushort)s.FontWeight);
        _text.LineHeight = s.FontSize * s.LineHeight;
        _text.LineStackingStrategy = LineStackingStrategy.BlockLineHeight;
        _text.CharacterSpacing = (int)(s.LetterSpacing * 1000);
        _text.TextAlignment = s.Justify ? TextAlignment.Justify : TextAlignment.Left;
        _text.Foreground = inkBrush;
        _text.SelectionHighlightColor = new SolidColorBrush(accent);

        _text.TextHighlighters.Clear();
        _text.Blocks.Clear();
        _pieces.Clear();
        _marks.Clear();
        _ranges.Clear();
        _runs.Clear();
        var notes = App.User.NotesByVerse();
        var position = 0;
        Paragraph? paragraph = null;

        Run Add(string text)
        {
            var run = new Run { Text = text };
            paragraph!.Inlines.Add(run);
            _runs.Add((run, position));
            position += text.Length;
            return run;
        }

        foreach (var verse in _verses)
        {
            var first = verse.Number == 1;
            if (paragraph == null || !s.Paragraphs)
            {
                if (paragraph != null) position += ParagraphBreak;
                paragraph = new Paragraph { Margin = new Thickness(0, 0, 0, s.Paragraphs ? 0 : s.VerseSpacing) };
                if (first && s.DropCap) paragraph.Margin = new Thickness(0, s.FontSize * 0.9, 0, paragraph.Margin.Bottom);
                _text.Blocks.Add(paragraph);
            }
            else
            {
                Add("  ");
            }

            var start = position;
            var cap = first && s.DropCap;
            if (s.VerseNumbers && !cap)
            {
                var n = Add(verse.Number.ToString());
                n.FontSize = s.FontSize * 0.68;
                n.FontWeight = FontWeights.Bold;
                n.Foreground = accentBrush;
                Add("\u2002");
            }

            var tokens = _tokens.GetValueOrDefault(verse.Number) ?? verse.Text.Split(' ').Select(w => new Token(w, [], false, false)).ToList();
            var words = new StringBuilder();
            var starts = new List<int>();
            var firstToken = 0;
            void Flush(Token style)
            {
                if (words.Length == 0) return;
                var run = Add(words.ToString());
                if (style.Italic && s.Italics) run.FontStyle = Windows.UI.Text.FontStyle.Italic;
                if (style.Red && s.RedLetters) run.Foreground = redBrush;
                _pieces.Add(new Piece(run, verse.Id, firstToken, [.. starts]));
                if (style.Italic && s.Italics) Add("\u200A\u200A"); // slanted letters lean into the next word
                firstToken += starts.Count;
                words.Clear();
                starts.Clear();
            }

            for (var i = 0; i < tokens.Count; i++)
            {
                var t = tokens[i];
                if (i > 0 && (t.Italic != tokens[i - 1].Italic || t.Red != tokens[i - 1].Red)) Flush(tokens[i - 1]);
                var word = t.Word;
                if (i == 0 && cap && word.Length > 0)
                {
                    var big = Add(word[..1]);
                    big.FontSize = s.FontSize * 2.4;
                    big.FontWeight = FontWeights.SemiBold;
                    big.Foreground = accentBrush;
                    word = word[1..];
                }
                starts.Add(words.Length);
                words.Append(word);
                if (s.StrongsNumbers && t.Strongs.Length > 0)
                {
                    Flush(t);
                    var number = Add("\u200A" + string.Join(' ', t.Strongs.Select(BibleStore.ShowStrong)));
                    number.FontSize = s.FontSize * 0.55;
                    number.Foreground = faintBrush;
                    _pieces.Add(new Piece(number, verse.Id, i, [0]));
                    if (i < tokens.Count - 1) Add(" ");
                }
                else if (i < tokens.Count - 1) words.Append(' ');
            }
            Flush(tokens[^1]);

            if (App.User.Bookmarks.ContainsKey(verse.Id)) Mark(Glyph.BookmarkFilled, accentBrush);
            if (notes.ContainsKey(verse.Id)) _marks.Add((Mark(Glyph.Note, accentBrush), verse.Id, MarkKind.Note));
            if (_places.Contains(verse.Number)) _marks.Add((Mark(Glyph.Pin, faintBrush), verse.Id, MarkKind.Place));
            _ranges[verse.Id] = (start, position - start);

            Run Mark(string glyph, Brush brush)
            {
                Add("\u2002");
                var run = Add(glyph);
                run.FontFamily = (FontFamily)Application.Current.Resources["SymbolThemeFontFamily"];
                run.FontSize = s.FontSize * 0.72;
                run.Foreground = brush;
                return run;
            }
        }
        Paint();
    }

    /// <summary>How many positions the text highlighters count between two paragraphs.</summary>
    private const int ParagraphBreak = 0;

    /// <summary>Colors the highlighted, picked and just-jumped-to verses.</summary>
    public void Paint()
    {
        _text.TextHighlighters.Clear();
        var dark = ActualTheme == ElementTheme.Dark;
        var accent = Colors().Accent;
        foreach (var group in _ranges.Keys.Where(App.User.Highlights.ContainsKey).GroupBy(v => App.User.Highlights[v].Color))
            Shade(group, HighlightColors.Get(group.Key, (byte)(dark ? 0x52 : 0x80)));
        Shade(Selection.Where(_ranges.ContainsKey), Color.FromArgb((byte)(dark ? 0x55 : 0x33), accent.R, accent.G, accent.B));
        if (_ranges.ContainsKey(_reading) && !Selection.Contains(_reading)) Shade([_reading], Color.FromArgb((byte)(dark ? 0x38 : 0x20), accent.R, accent.G, accent.B));
        if (_ranges.ContainsKey(_flashVerse)) Shade([_flashVerse], Color.FromArgb(0x66, accent.R, accent.G, accent.B));
    }

    private void Shade(IEnumerable<int> verses, Color color)
    {
        // A highlighter also sets the color of the text, so there is one for each color in the verses: red letters stay red.
        var ink = (SolidColorBrush)_text.Foreground;
        var parts = verses.SelectMany(v => _runs.Where(r => r.Start >= _ranges[v].Start && r.Start < _ranges[v].Start + _ranges[v].Length));
        foreach (var group in parts.GroupBy(r => (r.Run.ReadLocalValue(TextElement.ForegroundProperty) as SolidColorBrush ?? ink).Color))
        {
            var h = new TextHighlighter { Background = new SolidColorBrush(color), Foreground = new SolidColorBrush(group.Key) };
            var (from, to) = (-1, -1);
            foreach (var (run, start) in group.Append((null!, -1)))
            {
                if (start != to)
                {
                    if (to > from) h.Ranges.Add(new TextRange { StartIndex = from, Length = to - from });
                    from = start;
                }
                to = start + (run?.Text.Length ?? 0);
            }
            _text.TextHighlighters.Add(h);
        }
    }

    // ------------------------------------------------------------ Finding what is under the pointer

    private (int VerseId, Token? Token, MarkKind? Mark, Rect Where)? Find(Point p)
    {
        if (_text.GetPositionFromPoint(p) is not { } at) return null;
        var offset = at.Offset;
        foreach (var (run, verse, kind) in _marks)
            if (offset >= run.ContentStart.Offset && offset <= run.ContentEnd.Offset && Near(run.ContentStart, p, 24)) return (verse, null, kind, default);

        // Pieces are in reading order: find the last one starting at or before the pointer.
        int lo = 0, hi = _pieces.Count - 1;
        while (lo < hi)
        {
            var mid = (lo + hi + 1) / 2;
            if (_pieces[mid].Run.ContentStart.Offset <= offset) lo = mid;
            else hi = mid - 1;
        }
        if (_pieces.Count == 0) return null;
        var piece = _pieces[lo];
        var inside = Math.Clamp(offset - piece.Run.ContentStart.Offset, 0, piece.Run.Text.Length);
        var w = Array.FindLastIndex(piece.Starts, s => s <= inside);
        Token? token = null;
        var where = default(Rect);
        if (w >= 0 && _tokens.TryGetValue(Ref.Number(piece.VerseId), out var tokens) && piece.FirstToken + w < tokens.Count)
        {
            var start = piece.Run.ContentStart.GetPositionAtOffset(piece.Starts[w], LogicalDirection.Forward);
            var end = piece.Run.ContentStart.GetPositionAtOffset(
                w + 1 < piece.Starts.Length ? piece.Starts[w + 1] : piece.Run.Text.Length, LogicalDirection.Backward);
            if (start != null && end != null)
            {
                var a = start.GetCharacterRect(LogicalDirection.Forward);
                var b = end.GetCharacterRect(LogicalDirection.Backward);
                where = b.Y > a.Y + 2 ? a : new Rect(a.X, a.Y, Math.Max(1, b.Right - a.X), a.Height);
                if (p.Y >= a.Y - 4 && p.Y <= b.Bottom + 4 && (b.Y > a.Y + 2 || (p.X >= a.X - 3 && p.X <= b.Right + 3))) token = tokens[piece.FirstToken + w];
            }
        }
        return (piece.VerseId, token, null, where);
    }

    private static bool Near(TextPointer pointer, Point p, double distance)
    {
        var r = pointer.GetCharacterRect(LogicalDirection.Forward);
        return Math.Abs(p.X - r.X) < distance && p.Y >= r.Top - 6 && p.Y <= r.Bottom + 6;
    }

    // ------------------------------------------------------------ Picking verses

    private static bool Down(VirtualKey key) =>
        InputKeyboardSource.GetKeyStateForCurrentThread(key).HasFlag(Windows.UI.Core.CoreVirtualKeyStates.Down);

    private void OnReleased(object sender, PointerRoutedEventArgs e)
    {
        var point = e.GetCurrentPoint(_text);
        if (point.Properties.PointerUpdateKind != PointerUpdateKind.LeftButtonReleased) return;
        var p = point.Position;
        var dragged = Math.Abs(p.X - _pressed.X) + Math.Abs(p.Y - _pressed.Y) > 6;
        if (dragged || !string.IsNullOrEmpty(_text.SelectedText)) return;
        if (Find(p) is not { } hit) return;
        if (hit.Mark == MarkKind.Note)
        {
            NoteOpened?.Invoke(hit.VerseId);
            return;
        }
        if (hit.Mark == MarkKind.Place)
        {
            App.Window.Go(new AtlasRoute(hit.VerseId));
            return;
        }
        Pick(hit.VerseId, Down(VirtualKey.Control), Down(VirtualKey.Shift));
    }

    private void Pick(int verse, bool toggle, bool extend)
    {
        if (extend && _anchor > 0 && Ref.ChapterOf(_anchor) == Chapter)
        {
            Selection.Clear();
            for (var v = Math.Min(_anchor, verse); v <= Math.Max(_anchor, verse); v++) Selection.Add(v);
        }
        else
        {
            var only = Selection.Count == 1 && Selection.Contains(verse);
            if (toggle)
            {
                if (!Selection.Remove(verse)) Selection.Add(verse);
            }
            else
            {
                Selection.Clear();
                if (!only) Selection.Add(verse);
            }
            _anchor = verse;
        }
        Paint();
        SelectionChanged?.Invoke();
    }

    public void ClearSelection()
    {
        if (Selection.Count == 0) return;
        Selection.Clear();
        Paint();
        SelectionChanged?.Invoke();
    }

    public void SelectAll()
    {
        foreach (var v in _verses) Selection.Add(v.Id);
        Paint();
        SelectionChanged?.Invoke();
    }

    /// <summary>Scrolls to a verse, picks it and flashes it.</summary>
    public void Reveal(int verse)
    {
        if (!_ranges.ContainsKey(verse)) return;
        _flashVerse = verse;
        _flash.Stop();
        _flash.Start();
        Selection.Clear();
        Selection.Add(verse);
        _anchor = verse;
        Paint();
        ScrollTo(verse);
        SelectionChanged?.Invoke();
    }

    /// <summary>Marks the verse being read aloud and keeps it in sight, unless the user has scrolled away from it.</summary>
    public void ReadAlong(int verse)
    {
        if (verse == _reading) return;
        var before = _reading;
        _reading = verse;
        Paint();
        if (verse > 0 && _ranges.ContainsKey(verse) && (!_ranges.ContainsKey(before) || InSight(before, false)) && !InSight(verse, true)) ScrollTo(verse);
    }

    private bool InSight(int verse, bool whole)
    {
        var pieces = _pieces.Where(p => p.VerseId == verse).ToList();
        if (pieces.Count == 0) return false;
        var shift = _text.TransformToVisual(_scroll).TransformPoint(default).Y;
        var top = pieces[0].Run.ContentStart.GetCharacterRect(LogicalDirection.Forward).Top + shift;
        var bottom = pieces[^1].Run.ContentEnd.GetCharacterRect(LogicalDirection.Backward).Bottom + shift;
        return whole ? top >= 0 && bottom <= _scroll.ViewportHeight : bottom > 0 && top < _scroll.ViewportHeight;
    }

    internal int ReadingVerse => _reading;

    private void ScrollTo(int verse, bool onlyIfHidden = false)
    {
        if (_pieces.FirstOrDefault(p => p.VerseId == verse) is not { } piece) return;
        _scroll.UpdateLayout();
        var r = piece.Run.ContentStart.GetCharacterRect(LogicalDirection.Forward);
        var y = _text.TransformToVisual((UIElement)_scroll.Content).TransformPoint(new Point(0, r.Top)).Y;
        if (onlyIfHidden && y > _scroll.VerticalOffset + 40 && y < _scroll.VerticalOffset + _scroll.ViewportHeight - 100) return;
        _scroll.ChangeView(null, Math.Max(0, y - _scroll.ViewportHeight / 3), null);
    }

    /// <summary>The first verse on screen, so a tab reopens where it was left.</summary>
    public int TopVerse()
    {
        if (Selection.Count > 0) return Selection.Min;
        var y = _scroll.VerticalOffset;
        if (_verses.Count == 0 || y < 120) return Ref.Verse(Chapter.Book, Chapter.Chapter, 1);
        var at = _scroll.TransformToVisual(_text).TransformPoint(new Point(60, 12));
        return Find(at)?.VerseId ?? Ref.Verse(Chapter.Book, Chapter.Chapter, 1);
    }

    private void OnKey(object sender, KeyRoutedEventArgs e)
    {
        var control = Down(VirtualKey.Control);
        switch (e.Key)
        {
            case VirtualKey.Left when !control && !Down(VirtualKey.Menu) && !Down(VirtualKey.Shift):
                ChapterStep?.Invoke(-1);
                break;
            case VirtualKey.Right when !control && !Down(VirtualKey.Menu) && !Down(VirtualKey.Shift):
                ChapterStep?.Invoke(1);
                break;
            case VirtualKey.Up or VirtualKey.Down when control:
                Step(e.Key == VirtualKey.Down ? 1 : -1, Down(VirtualKey.Shift));
                break;
            case VirtualKey.Escape when Selection.Count > 0:
                ClearSelection();
                break;
            case VirtualKey.A when control:
                SelectAll();
                break;
            case VirtualKey.Home:
                _scroll.ChangeView(null, 0, null);
                break;
            case VirtualKey.End:
                _scroll.ChangeView(null, _scroll.ScrollableHeight, null);
                break;
            default:
                return;
        }
        e.Handled = true;
    }

    private int _cursor;

    private void Step(int by, bool extend)
    {
        if (_verses.Count == 0) return;
        var current = Selection.Contains(_cursor) ? _cursor : Selection.Count > 0 ? Selection.Max : TopVerse() - by;
        var next = Math.Clamp(Ref.Number(current) + by, 1, _verses.Count);
        _cursor = Ref.Verse(Chapter.Book, Chapter.Chapter, next);
        if (!extend) Selection.Clear();
        Pick(_cursor, toggle: false, extend);
        ScrollTo(_cursor, onlyIfHidden: true);
    }

    public void FocusText() => _scroll.Focus(FocusState.Programmatic);

    // ------------------------------------------------------------ Text selection, menu and word cards

    /// <summary>Text the user dragged over, without the marks the page adds.</summary>
    public string SelectedText => new((_text.SelectedText ?? "").Where(c => c is not (>= '\uE000' and <= '\uF8FF') and not '\u200A')
        .Select(c => c == '\u2002' ? ' ' : c).ToArray());

    private void OpenMenu(Point at)
    {
        HideWordCard();
        Token? token = null;
        if (Find(at) is { } hit)
        {
            token = hit.Token;
            if (!Selection.Contains(hit.VerseId) && string.IsNullOrEmpty(_text.SelectedText)) Pick(hit.VerseId, false, false);
        }
        MenuRequested?.Invoke(_text, at, token);
    }

    private void HideWordCard()
    {
        _hover.Stop();
        _card.IsOpen = false;
    }

    /// <summary>Resting the mouse on a word shows the Hebrew or Greek behind it.</summary>
    private async Task ShowWordCard()
    {
        if (Find(_pointer) is not { Token: { Strongs.Length: > 0 } token } hit) return;
        var asked = _pointer;
        var rows = new List<UIElement>();
        foreach (var strong in token.Strongs.Take(3))
        {
            if (await App.Bible.Lexicon(strong) is not { } e) continue;
            var original = Ui.Text(e.Lemma, "Original");
            rows.Add(Ui.Row(10, original, Ui.Text(e.Translit, "Secondary"), Ui.StrongBadge(strong)));
            rows.Add(Ui.Text(e.Gloss));
        }
        if (rows.Count == 0 || asked != _pointer) return;
        var card = new Border { Style = Ui.Style("Popup"), MaxWidth = 340, Child = Ui.Column(2, [.. rows]), RequestedTheme = ActualTheme };
        card.Measure(new Size(340, 1000));
        var spot = _text.TransformToVisual(this).TransformPoint(new Point(hit.Where.X, hit.Where.Bottom + 6));
        if (spot.Y + card.DesiredSize.Height > ActualHeight) spot.Y -= hit.Where.Height + card.DesiredSize.Height + 12;
        _card.Child = card;
        _card.HorizontalOffset = Math.Clamp(spot.X, 0, Math.Max(0, ActualWidth - card.DesiredSize.Width - 8));
        _card.VerticalOffset = spot.Y;
        _card.IsOpen = true;
    }

    // ------------------------------------------------------------ Used by the self test

    internal (int Verses, int Runs, string Probe) Describe()
    {
        var piece = _pieces[Math.Min(3, _pieces.Count - 1)];
        var r = piece.Run.ContentStart.GetCharacterRect(LogicalDirection.Forward);
        var hit = Find(new Point(r.X + 4, r.Y + r.Height / 2));
        return (_verses.Count, _pieces.Count, $"{hit?.VerseId} '{hit?.Token?.Word}' expected {piece.VerseId}");
    }

    internal void TestWordCard()
    {
        var piece = _pieces.Last(p => p.VerseId == Ref.Verse(Chapter.Book, Chapter.Chapter, 2));
        var r = piece.Run.ContentStart.GetCharacterRect(LogicalDirection.Forward);
        for (var x = r.X + 4; x < r.X + 400; x += 8)
        {
            _pointer = new Point(x, r.Y + r.Height / 2);
            if (Find(_pointer) is { Token.Strongs.Length: > 0 }) break;
        }
        Ui.Run(ShowWordCard);
    }

    internal bool WordCardOpen => _card.IsOpen;
}
