using KjvBible.Core;
using Microsoft.UI;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.System;
using Windows.UI;

namespace KjvBible.Pages;

/// <summary>
/// The Bible's history on one line. Drag or Shift+wheel moves along it, Ctrl+wheel or pinch zooms, and the year axis
/// stays in place while the lanes scroll under it.
/// </summary>
public sealed partial class TimelineChart : UserControl
{
    // The church age, whose length is not revealed, takes a short fixed gap. After it come years counted from the Lord's coming.
    private const double FirstYear = -4010, GapStart = 100, Gap = 220, FutureX = GapStart + Gap;
    private static readonly double LastX = ToX(Years.Eternity) + 5;

    private static double ToX(double year) => year <= GapStart ? year
        : year < Years.Future ? GapStart + (year - GapStart) / (Years.Future - GapStart) * Gap : FutureX + year - Years.Future;

    private static double FromX(double x) => x <= GapStart ? x : x < FutureX ? Years.Future : Years.Future + x - FutureX;

    internal static readonly Color Right = Color.FromArgb(255, 0x2E, 0x7D, 0x32), Evil = Color.FromArgb(255, 0xC6, 0x28, 0x28);

    private sealed record Lane(string Title, int Rows, double RowHeight);

    private readonly Canvas _axis = new() { Height = 30 };
    private readonly Canvas _canvas = new() { Background = new SolidColorBrush(Colors.Transparent), VerticalAlignment = VerticalAlignment.Top };
    private readonly ScrollViewer _scroll = new() { HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, HorizontalScrollMode = ScrollMode.Disabled };
    private readonly Pen _axisPen, _pen;
    private readonly List<(Rect Area, TimelineItem Item)> _hits = [];
    private readonly Dictionary<string, List<TimelineItem>> _kinds;
    private readonly Dictionary<int, int> _personRows, _prophetRows, _bookRows;
    private readonly Lane[] _lanes;

    private double _start = FirstYear, _scale;
    private (double Start, double Scale)? _from, _to;
    private long _animationStart;
    private TimelineItem? _focus, _pending;
    private bool _dirty, _listening;

    public event Action<TimelineItem>? Picked;
    /// <summary>The span on screen and the era in the middle of it.</summary>
    public event Action<string, TimelineItem?>? Moved;
    public event Action<TimelineItem?>? Hovered;

    public TimelineChart(List<TimelineItem> all)
    {
        _kinds = all.GroupBy(i => i.Kind).ToDictionary(g => g.Key, g => g.ToList());
        _personRows = Pack(Of("person"), 2, i => (i.Start, i.End));
        _prophetRows = Pack(Of("prophet"), 8, i => (i.Start, Math.Max(i.End, i.Start + 18)));
        _bookRows = Pack(Of("book"), 6, i => (Math.Min(i.Start, i.WrittenStart), Math.Max(i.End, i.WrittenEnd) + 25));
        _lanes =
        [
            new("Eras", 1, 32), new("Dispensations", 1, 28), new("Patriarchs", Rows(_personRows), 24), new("Events", 5, 20),
            new("Kings of Judah", 1, 28), new("Kings of Israel", 1, 28), new("Prophets", Rows(_prophetRows), 20),
            new("Books of the Bible: solid when written, faint when it takes place", Rows(_bookRows), 20),
        ];
        _canvas.Height = 8 + _lanes.Sum(l => LaneGap + l.Rows * l.RowHeight) + 24;
        _axisPen = new Pen(_axis);
        _pen = new Pen(_canvas);
        _scroll.Content = _canvas;
        Content = Ui.Rows("Auto,*", _axis, _scroll);
        IsTabStop = true;
        AutomationProperties.SetName(this, "Timeline chart. Arrow keys move, plus and minus zoom. The same items are listed in the other tabs.");

        _canvas.SizeChanged += (_, e) =>
        {
            _axis.Clip = new RectangleGeometry { Rect = new Rect(0, 0, e.NewSize.Width, 30) };
            _canvas.Clip = new RectangleGeometry { Rect = new Rect(0, 0, e.NewSize.Width, _canvas.Height) };
            if (_scale == 0) Begin();
            Clamp();
            Invalidate();
        };
        ActualThemeChanged += (_, _) => Invalidate();
        Unloaded += (_, _) => Listen(false);

        _canvas.ManipulationMode = ManipulationModes.TranslateX | ManipulationModes.TranslateY | ManipulationModes.TranslateInertia | ManipulationModes.Scale;
        _canvas.ManipulationStarting += (_, _) => _to = null;
        _canvas.ManipulationDelta += (_, e) =>
        {
            if (e.Delta.Scale != 1) ZoomAt(e.Position.X, e.Delta.Scale);
            Pan(-e.Delta.Translation.X);
            if (!e.IsInertial) _scroll.ChangeView(null, _scroll.VerticalOffset - e.Delta.Translation.Y, null, disableAnimation: true);
        };
        _canvas.Tapped += (_, e) =>
        {
            Focus(FocusState.Programmatic);
            if (At(e.GetPosition(_canvas)) is { } item) Picked?.Invoke(item);
        };
        _canvas.DoubleTapped += (_, e) =>
        {
            if (At(e.GetPosition(_canvas)) != null) return;
            var x = _start + e.GetPosition(_canvas).X / _scale;
            var span = Width0 / _scale / 2.5;
            Glide(x - span / 2, span);
        };
        _canvas.PointerMoved += (_, e) =>
        {
            var item = At(e.GetCurrentPoint(_canvas).Position);
            ProtectedCursor = item == null ? null : InputSystemCursor.Create(InputSystemCursorShape.Hand);
            Hovered?.Invoke(item);
        };
        _canvas.PointerExited += (_, _) => Hovered?.Invoke(null);
        AddHandler(PointerWheelChangedEvent, new PointerEventHandler(OnWheel), true);
        KeyDown += OnKey;
    }

    private const double LaneGap = 28;

    private double Width0 => _canvas.ActualWidth;

    private List<TimelineItem> Of(string kind) => _kinds.GetValueOrDefault(kind) ?? [];

    private static int Rows(Dictionary<int, int> rows) => rows.Count == 0 ? 1 : rows.Values.Max() + 1;

    /// <summary>Gives each bar the first row it does not overlap anything in.</summary>
    private static Dictionary<int, int> Pack(List<TimelineItem> items, double gap, Func<TimelineItem, (double Start, double End)> extent)
    {
        var ends = new List<double>();
        var rows = new Dictionary<int, int>();
        foreach (var item in items.OrderBy(i => extent(i).Start))
        {
            var (start, end) = extent(item);
            var row = ends.FindIndex(e => e + gap <= start);
            if (row < 0)
            {
                row = ends.Count;
                ends.Add(end);
            }
            else ends[row] = end;
            rows[item.Id] = row;
        }
        return rows;
    }

    // ------------------------------------------------------------ Moving

    private void Begin()
    {
        if (Width0 <= 0) return;
        if (_pending is { } item)
        {
            _pending = null;
            var (a, b) = Around(item);
            (_start, _scale) = Fit(a, b);
        }
        else (_start, _scale) = Fit(ToX(-2000), ToX(100)); // Abraham to John: dense enough to be interesting, open enough to read
    }

    private static (double, double) Around(TimelineItem item)
    {
        var a = ToX(item.Kind == "book" ? Math.Min(item.Start, item.WrittenStart) : item.Start);
        var b = ToX(item.Kind == "book" ? Math.Max(item.End, item.WrittenEnd) : item.End);
        return (a - 30, Math.Max(b, a + 1) + 30);
    }

    private double MinScale => Width0 / (LastX - FirstYear);

    private (double Start, double Scale) Fit(double a, double b)
    {
        var pad = (b - a) * 0.04 + 1;
        var scale = Math.Clamp(Width0 / (b - a + 2 * pad), MinScale, Width0 / 4);
        return ((a + b) / 2 - Width0 / scale / 2, scale);
    }

    public void ShowAll() => Animate(FirstYear + 6, LastX - 5);

    public void ShowHistory() => Animate(FirstYear + 6, GapStart + 5);

    public void ShowItem(TimelineItem era) => Animate(ToX(era.Start), ToX(era.End));

    /// <summary>Moves to an item and rings it.</summary>
    public void FocusOn(TimelineItem item)
    {
        _focus = item;
        if (Width0 <= 0 || _scale == 0)
        {
            _pending = item;
            return;
        }
        var (a, b) = Around(item);
        Animate(a, b);
        if (_areaTop.GetValueOrDefault(item.Id, -1) is >= 0 and var top) _scroll.ChangeView(null, Math.Max(0, top - ActualHeight / 2), null);
    }

    public void Mark(TimelineItem? item)
    {
        _focus = item;
        Invalidate();
    }

    public void Zoom(double by)
    {
        var span = Width0 / _scale / by;
        Glide(_start + Width0 / _scale / 2 - span / 2, span);
    }

    private void Glide(double from, double span) => Animate(from + span * 0.04, from + span * 0.96);

    private void Animate(double a, double b)
    {
        if (Width0 <= 0) return;
        _from = (_start, _scale);
        _to = Fit(a, b);
        _animationStart = Environment.TickCount64;
        if (!new Windows.UI.ViewManagement.UISettings().AnimationsEnabled)
        {
            (_start, _scale) = _to.Value;
            _to = null;
        }
        Invalidate();
    }

    private void Pan(double pixels)
    {
        _to = null;
        _start += pixels / _scale;
        Clamp();
        Invalidate();
    }

    private void ZoomAt(double x, double by)
    {
        _to = null;
        var year = _start + x / _scale;
        _scale *= by;
        Clamp();
        _start = year - x / _scale;
        Clamp();
        Invalidate();
    }

    private void Clamp()
    {
        if (Width0 <= 0 || _scale == 0) return;
        _scale = Math.Clamp(_scale, MinScale, Width0 / 4);
        _start = Math.Clamp(_start, FirstYear, Math.Max(FirstYear, LastX - Width0 / _scale));
    }

    private static bool Down(VirtualKey key) =>
        InputKeyboardSource.GetKeyStateForCurrentThread(key).HasFlag(Windows.UI.Core.CoreVirtualKeyStates.Down);

    private void OnWheel(object sender, PointerRoutedEventArgs e)
    {
        var p = e.GetCurrentPoint(_canvas);
        var delta = p.Properties.MouseWheelDelta;
        if (Down(VirtualKey.Control)) ZoomAt(p.Position.X, Math.Pow(1.0018, delta));
        else if (p.Properties.IsHorizontalMouseWheel) Pan(delta);
        else if (Down(VirtualKey.Shift) || _scroll.ScrollableHeight < 1) Pan(-delta);
        else return;
        e.Handled = true;
    }

    private void OnKey(object sender, KeyRoutedEventArgs e)
    {
        switch (e.Key)
        {
            case VirtualKey.Left when !Down(VirtualKey.Menu): Pan(-Width0 / 8); break;
            case VirtualKey.Right when !Down(VirtualKey.Menu): Pan(Width0 / 8); break;
            case VirtualKey.Add or (VirtualKey)187 when !Down(VirtualKey.Control): Zoom(1.6); break;
            case VirtualKey.Subtract or (VirtualKey)189 when !Down(VirtualKey.Control): Zoom(1 / 1.6); break;
            case VirtualKey.Home: ShowAll(); break;
            default: return;
        }
        e.Handled = true;
    }

    private TimelineItem? At(Point p) => _hits.Where(h => p.X >= h.Area.Left - 3 && p.X <= h.Area.Right + 3 && p.Y >= h.Area.Top && p.Y <= h.Area.Bottom)
        .OrderBy(h => h.Area.Width).Select(h => h.Item).FirstOrDefault();

    // ------------------------------------------------------------ Drawing

    private void Invalidate()
    {
        _dirty = true;
        Listen(true);
    }

    /// <summary>Draws at most once per screen refresh, and only while something moves.</summary>
    private void Listen(bool on)
    {
        if (on == _listening) return;
        _listening = on;
        if (on) CompositionTarget.Rendering += OnFrame;
        else CompositionTarget.Rendering -= OnFrame;
    }

    private void OnFrame(object? sender, object e)
    {
        if (_to is { } to && _from is { } from)
        {
            var t = Math.Min(1, (Environment.TickCount64 - _animationStart) / 500.0);
            var eased = 1 - Math.Pow(1 - t, 3);
            // Both edges move evenly in log scale, so a long zoom does not rush at one end.
            var scale = Math.Exp(Math.Log(from.Scale) + (Math.Log(to.Scale) - Math.Log(from.Scale)) * eased);
            var centerFrom = from.Start + Width0 / from.Scale / 2;
            var centerTo = to.Start + Width0 / to.Scale / 2;
            var progress = Math.Abs(1 / to.Scale - 1 / from.Scale) < 1e-9 ? eased : (1 / scale - 1 / from.Scale) / (1 / to.Scale - 1 / from.Scale);
            _scale = scale;
            _start = centerFrom + (centerTo - centerFrom) * progress - Width0 / scale / 2;
            Clamp();
            if (t >= 1) _to = null;
            _dirty = true;
        }
        if (!_dirty)
        {
            Listen(false);
            return;
        }
        _dirty = false;
        if (Width0 > 0 && _scale > 0) Draw();
    }

    private readonly Dictionary<int, double> _areaTop = [];

    private double X(double year) => (ToX(year) - _start) * _scale;

    private static Color Alpha(Color c, double a) => Color.FromArgb((byte)(a * 255), c.R, c.G, c.B);

    private void Draw()
    {
        var dark = ActualTheme == ElementTheme.Dark;
        var ink = dark ? Color.FromArgb(255, 255, 255, 255) : Color.FromArgb(228, 0, 0, 0);
        var quiet = dark ? Color.FromArgb(197, 255, 255, 255) : Color.FromArgb(158, 0, 0, 0);
        var line = dark ? Color.FromArgb(28, 255, 255, 255) : Color.FromArgb(22, 0, 0, 0);
        var accent = (Color)Application.Current.Resources[dark ? "SystemAccentColorLight2" : "SystemAccentColorDark1"];
        var teal = dark ? Color.FromArgb(255, 0x5F, 0xC9, 0xB8) : Color.FromArgb(255, 0x0B, 0x7A, 0x6B);
        var violet = dark ? Color.FromArgb(255, 0xB9, 0xA5, 0xF0) : Color.FromArgb(255, 0x6B, 0x4F, 0xBB);
        var width = Width0;
        _hits.Clear();
        _pen.Begin();
        _axisPen.Begin();

        var g1 = (GapStart - _start) * _scale;
        var g2 = (FutureX - _start) * _scale;
        if (g2 > 0 && g1 < width)
        {
            _pen.Box(g1, 0, g2 - g1, _canvas.Height, Alpha(accent, 0.07), 0);
            _axisPen.Box(g1, 0, g2 - g1, 30, Alpha(accent, 0.07), 0);
            if (g2 - g1 > 120) _pen.Text("Church age · today", Math.Max(g1, 0) + 8, 8, accent, 12, true, Math.Min(g2, width) - Math.Max(g1, 0) - 12);
        }
        Axis(width, quiet, line);

        var top = 8.0;
        for (var i = 0; i < _lanes.Length; i++)
        {
            var lane = _lanes[i];
            top += LaneGap;
            if (i > 0) _pen.Box(0, top - LaneGap + 4, width, 1, line, 0);
            _pen.Text(lane.Title, 12, top - 19, quiet, 12, true);
            switch (i)
            {
                case 0:
                    foreach (var (n, era) in Of("era").Index())
                        Bar(era, top, lane.RowHeight - 4, Alpha(accent, n % 2 == 0 ? 0.32 : 0.18), ink, accent);
                    break;
                case 1:
                    foreach (var (n, d) in Of("dispensation").Index())
                        Bar(d, top, lane.RowHeight - 4, Alpha(violet, n % 2 == 0 ? 0.34 : 0.2), ink, accent);
                    break;
                case 2:
                    foreach (var p in Of("person")) Bar(p, top + _personRows[p.Id] * lane.RowHeight, lane.RowHeight - 4, Alpha(teal, 0.26), ink, accent);
                    break;
                case 3:
                    Events(top, lane.RowHeight, violet, ink, accent, width);
                    break;
                case 4 or 5:
                    foreach (var k in i == 4 ? Of("united").Concat(Of("judah")) : Of("israel"))
                        Bar(k, top, lane.RowHeight - 4, k.Tag switch { "right" => Right, "evil" => Evil, _ => Color.FromArgb(255, 0x6E, 0x6E, 0x6E) }, Colors.White, accent);
                    break;
                case 6:
                    foreach (var p in Of("prophet"))
                    {
                        var y = top + _prophetRows[p.Id] * lane.RowHeight;
                        var x1 = X(p.Start);
                        var x2 = Math.Max(X(p.End), x1 + 6);
                        Marked(p, x1, y, x2, x2 + 6, 6, 5, Alpha(accent, 0.8), ink, accent, lane.RowHeight, width);
                    }
                    break;
                default:
                    foreach (var b in Of("book"))
                    {
                        var y = top + _bookRows[b.Id] * lane.RowHeight;
                        double e1 = X(b.Start), e2 = Math.Max(X(b.End), e1 + 3), w1 = X(b.WrittenStart), w2 = Math.Max(X(b.WrittenEnd), w1 + 7);
                        if (e2 > 0 && e1 < width) _pen.Box(e1, y + 8, e2 - e1, 4, Alpha(teal, 0.35), 2);
                        Marked(b, w1, y, w2, Math.Max(w2, e2) + 5, 10, 5, teal, ink, accent, lane.RowHeight, width, e1);
                    }
                    break;
            }
            top += lane.Rows * lane.RowHeight;
        }
        _pen.End();
        _axisPen.End();
        var middle = FromX(_start + width / _scale / 2);
        Moved?.Invoke(Years.Span(FromX(_start), FromX(_start + width / _scale)), Of("era").LastOrDefault(e => e.Start <= middle + 1e-6));
    }

    /// <summary>A bar with its name inside. The name stays in view while any of the bar is.</summary>
    private void Bar(TimelineItem item, double y, double height, Color fill, Color ink, Color ring)
    {
        var x1 = X(item.Start);
        var x2 = Math.Max(X(item.End), x1 + 3);
        _areaTop[item.Id] = y;
        if (x2 < 0 || x1 > Width0) return;
        _pen.Box(x1, y, Math.Max(1, x2 - x1 - 1), height, fill, 4, item == _focus ? ring : null);
        var left = Math.Max(x1, 0) + 7;
        var room = Math.Min(x2, Width0) - left - 5;
        if (room > 22) _pen.Text(item.Title, left, y + (height - 17) / 2, ink, 12, false, room);
        _hits.Add((new Rect(x1, y, x2 - x1, height), item));
    }

    /// <summary>A thin bar with its name after it.</summary>
    private void Marked(TimelineItem item, double x1, double y, double x2, double label, double height, double drop, Color fill, Color ink, Color ring,
        double row, double width, double from = double.MaxValue)
    {
        _areaTop[item.Id] = y;
        var textWidth = _pen.Measure(item.Title, 12);
        var left = Math.Min(x1, from);
        if (label + textWidth < 0 || left > width) return;
        _pen.Box(x1, y + drop, x2 - x1, height, fill, 3);
        _pen.Text(item.Title, label, y + 1, ink, 12, false);
        if (item == _focus) _pen.Box(left - 4, y - 1, label + textWidth - left + 8, row, Colors.Transparent, 4, ring);
        _hits.Add((new Rect(left, y, label + textWidth - left, row), item));
    }

    private readonly double[] _rowEnds = new double[5];

    private void Events(double top, double row, Color color, Color ink, Color ring, double width)
    {
        Array.Fill(_rowEnds, double.MinValue);
        foreach (var e in Of("event"))
        {
            _areaTop[e.Id] = top;
            double x1 = X(e.Start), x2 = X(e.End);
            if (x2 < -200 || x1 > width + 10) continue;
            if (x2 - x1 > 3) _pen.Box(x1, top + 2, x2 - x1, 4, Alpha(color, 0.35), 2);
            _pen.Box(x1 - 3.5, top + 0.5, 7, 7, color, 3.5);
            _hits.Add((new Rect(x1 - 4, top - 2, Math.Max(x2 - x1, 0) + 8, 12), e));
            var free = Array.FindIndex(_rowEnds, end => end < x1 - 8);
            if (free >= 0)
            {
                var y = top + 11 + free * (row - 2);
                var w = Math.Min(_pen.Measure(e.Title, 12), 190);
                _pen.Box(x1 - 0.5, top + 6, 1, y - top + 3, Alpha(color, 0.35), 0);
                _pen.Text(e.Title, x1 + 4, y, ink, 12, false, w + 1);
                _rowEnds[free] = x1 + w + 4;
                _hits.Add((new Rect(x1, y, w + 4, 17), e));
            }
            if (e == _focus) _pen.Box(x1 - 8, top - 4, 16, 16, Colors.Transparent, 8, ring);
        }
    }

    private void Axis(double width, Color ink, Color line)
    {
        int[] steps = [1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000];
        var step = steps.FirstOrDefault(s => s * _scale >= 76, 1000);
        var end = _start + width / _scale;
        _axisPen.Box(0, 29, width, 1, line, 0);
        void Tick(double at, string label)
        {
            var x = (at - _start) * _scale;
            if (x < -40 || x > width + 40) return;
            _pen.Box(x, 0, 1, _canvas.Height, line, 0);
            _axisPen.Box(x, 22, 1, 8, ink, 0);
            _axisPen.Text(label, x - _axisPen.Measure(label, 12) / 2, 3, ink, 12, false);
        }
        if (_start <= 0)
        {
            var last = Math.Max(1, (int)Math.Ceiling(1 - Math.Min(end, 0)));
            for (var bc = (int)Math.Floor(1 - _start) / step * step; bc >= last && bc > 0; bc -= step) Tick(1 - bc, $"{bc} BC");
        }
        if (end > 0 && _start < GapStart)
            for (var ad = Math.Max(step, (int)Math.Ceiling(Math.Max(_start, 1) / step) * step); ad <= Math.Min(end, GapStart); ad += step) Tick(ad, $"AD {ad}");
        if (end > FutureX)
        {
            Tick(FutureX, "His coming");
            for (var n = Math.Max(step, (int)Math.Ceiling(Math.Max(_start - FutureX, 1) / step) * step); FutureX + n <= end && n <= 1010; n += step)
                if (n * _scale >= 76) Tick(FutureX + n, $"+{n} yrs");
        }
    }

    /// <summary>Draws with elements it keeps and reuses from frame to frame.</summary>
    private sealed class Pen(Canvas canvas)
    {
        private readonly List<Rectangle> _boxes = [];
        private readonly List<TextBlock> _texts = [];
        private readonly Dictionary<Color, SolidColorBrush> _brushes = [];
        private readonly Dictionary<string, double> _widths = [];
        private readonly TextBlock _ruler = new();
        private int _box, _text;

        private SolidColorBrush Brush(Color c) => _brushes.TryGetValue(c, out var b) ? b : _brushes[c] = new SolidColorBrush(c);

        public void Begin() => _box = _text = 0;

        public void End()
        {
            for (var i = _box; i < _boxes.Count; i++) _boxes[i].Visibility = Visibility.Collapsed;
            for (var i = _text; i < _texts.Count; i++) _texts[i].Visibility = Visibility.Collapsed;
        }

        public double Measure(string text, double size)
        {
            if (_widths.TryGetValue(text, out var w)) return w;
            _ruler.Text = text;
            _ruler.FontSize = size;
            _ruler.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
            return _widths[text] = _ruler.DesiredSize.Width;
        }

        public void Box(double x, double y, double width, double height, Color fill, double radius, Color? ring = null)
        {
            // Bars can be far wider than the window when zoomed in; keep the drawn part close to it.
            var right = Math.Min(x + width, canvas.ActualWidth + 20);
            x = Math.Max(x, -20);
            if (right <= x) return;
            if (_box == _boxes.Count)
            {
                var made = new Rectangle { IsHitTestVisible = false };
                _boxes.Add(made);
                canvas.Children.Add(made);
            }
            var r = _boxes[_box++];
            r.Visibility = Visibility.Visible;
            r.Width = right - x;
            r.Height = height;
            r.RadiusX = r.RadiusY = radius;
            r.Fill = Brush(fill);
            r.Stroke = ring is { } c ? Brush(c) : null;
            r.StrokeThickness = ring == null ? 0 : 2;
            Canvas.SetLeft(r, x);
            Canvas.SetTop(r, y);
        }

        public void Text(string text, double x, double y, Color ink, double size, bool bold, double max = double.PositiveInfinity)
        {
            if (_text == _texts.Count)
            {
                var made = new TextBlock { IsHitTestVisible = false, TextTrimming = TextTrimming.CharacterEllipsis };
                Canvas.SetZIndex(made, 1);
                _texts.Add(made);
                canvas.Children.Add(made);
            }
            var t = _texts[_text++];
            t.Visibility = Visibility.Visible;
            if (t.Text != text) t.Text = text;
            t.FontSize = size;
            t.FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal;
            t.Foreground = Brush(ink);
            t.MaxWidth = max;
            Canvas.SetLeft(t, x);
            Canvas.SetTop(t, y);
        }
    }
}
