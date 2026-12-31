using KjvBible.Ai;
using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;

namespace KjvBible.Reader;

/// <summary>The player under the text while a chapter is read aloud.</summary>
public sealed partial class ListenBar : UserControl
{
    private readonly TextBlock _title = Ui.Text("", "Strong", 1), _detail = Ui.Text("", "Caption", 1);
    private readonly Button _back, _ahead, _main;
    private readonly FontIcon _mainIcon = Ui.Icon(Glyph.Play);
    private readonly Slider _slider = new() { Minimum = 0, StepFrequency = 0.1, IsThumbToolTipEnabled = false, VerticalAlignment = VerticalAlignment.Center };
    private readonly TextBlock _choice = new();
    private readonly VoiceRow[] _voices;
    private readonly Slider _speed = new() { Header = "Speed", Minimum = Narrator.Slowest, Maximum = Narrator.Fastest, StepFrequency = 0.1, SmallChange = 0.1, IsThumbToolTipEnabled = false };
    private readonly TextBlock _speedText = new() { VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center };
    private bool _quiet;

    public ListenBar(Action showReading)
    {
        var n = App.Narrator;
        var about = new Button { Content = Ui.Column(0, _title, _detail), Style = Ui.Style("QuietButton"), MaxWidth = 340 };
        Ui.Named(about, "Show the verse being read");
        about.Click += (_, _) => showReading();
        _back = Ui.IconButton(Glyph.PreviousTrack, "Previous verse", () => n.Step(-1));
        _ahead = Ui.IconButton(Glyph.NextTrack, "Next verse", () => n.Step(1));
        _main = new Button { Content = _mainIcon, Style = Ui.Style("AccentButtonStyle"), CornerRadius = new CornerRadius(18), Width = 36, Height = 36, Padding = new Thickness(0) };
        _main.Click += (_, _) => n.Toggle();
        AutomationProperties.SetName(_slider, "Position in the chapter");
        _slider.ValueChanged += (_, e) => { if (!_quiet) n.Seek(e.NewValue); };

        _voices = n.Voices.Select(v => new VoiceRow(v)).ToArray();
        _speed.ValueChanged += (_, e) => { if (!_quiet) n.SetSpeed(e.NewValue); };
        var speeds = Ui.Columns("Auto,*,Auto", Ui.Button("Slower", null, () => n.SetSpeed(n.Speed - 0.1)), _speedText, Ui.Button("Faster", null, () => n.SetSpeed(n.Speed + 0.1)));
        var choices = Ui.Column(8, [Ui.Text("Voice", "Strong"), .. _voices, Ui.Text("Each voice is downloaded once and then works offline.", "Caption"), _speed, speeds]);
        choices.Width = 340;
        var choose = new DropDownButton { Content = _choice, Flyout = new Flyout { Content = choices, Placement = FlyoutPlacementMode.TopEdgeAlignedRight }, VerticalAlignment = VerticalAlignment.Center };
        Ui.Named(choose, "Voice and speed");

        var row = Ui.Columns("Auto,Auto,*,Auto,Auto", about, Ui.Row(4, _back, _main, _ahead), _slider, choose, Ui.IconButton(Glyph.Clear, "Stop reading aloud", n.Stop));
        row.ColumnSpacing = 10;
        Content = Ui.Rows("Auto,Auto", new Border { Style = Ui.Style("Divider") }, Ui.Margin(row, 8, 6, 12, 6));

        Loaded += (_, _) =>
        {
            n.Changed += Refresh;
            n.Choose += Choose;
            ModelStore.Changed += Downloading;
            foreach (var row in _voices) row.Show(ModelStore.ProgressOf(row.File), null);
            Refresh();
        };
        Unloaded += (_, _) =>
        {
            n.Changed -= Refresh;
            n.Choose -= Choose;
            ModelStore.Changed -= Downloading;
        };
        Refresh();

        // The bar has only just appeared, so the panel waits for it to have a place.
        void Choose() => DispatcherQueue.TryEnqueue(Microsoft.UI.Dispatching.DispatcherQueuePriority.Low, () =>
        {
            if (IsLoaded) choose.Flyout.ShowAt(choose);
        });
    }

    private void Downloading(LargeFile file, ModelStore.Progress? progress, string? error)
    {
        foreach (var row in _voices)
            if (row.File == file) row.Show(progress, error);
    }

    private static string Clock(double seconds) => $"{(int)seconds / 60}:{(int)seconds % 60:00}";

    private void Refresh()
    {
        var n = App.Narrator;
        Visibility = n.State == Reading.Off ? Visibility.Collapsed : Visibility.Visible;
        if (n.State == Reading.Off) return;
        _quiet = true;
        _title.Text = App.Bible.Label(n.Chapter);
        _detail.Text = n.State switch
        {
            Reading.Failed => n.Problem,
            Reading.Loading => "Opening the recording…",
            _ => $"Verse {n.Verse} · {Clock(n.At)} of {Clock(n.Length)}",
        };
        _detail.MaxLines = n.State == Reading.Failed ? 2 : 1;
        var (glyph, name) = n.State switch
        {
            Reading.Playing => (Glyph.Pause, "Pause"),
            Reading.Paused => (Glyph.Play, "Play"),
            Reading.Loading => (Glyph.Stop, "Cancel"),
            _ => (Glyph.Refresh, "Try again"),
        };
        if (_mainIcon.Glyph != glyph || _main.Tag == null)
        {
            _mainIcon.Glyph = glyph;
            _main.Tag = name;
            Ui.Named(_main, name);
        }
        var ready = n.Length > 0;
        _back.Visibility = _ahead.Visibility = _slider.Visibility = ready ? Visibility.Visible : Visibility.Collapsed;
        if (ready)
        {
            _slider.Maximum = n.Length;
            _slider.Value = n.At;
        }
        _choice.Text = $"{n.Voice.Name} {n.Speed:0.#}×";
        _speedText.Text = $"{n.Speed:0.#}×";
        foreach (var row in _voices) row.Mark(n.Voice);
        _speed.Value = n.Speed;
        _quiet = false;
    }

    /// <summary>One voice: pick it once it is here, or download it.</summary>
    private sealed partial class VoiceRow : UserControl
    {
        private readonly RadioButton _pick;
        private readonly ContentControl _action = new() { VerticalAlignment = VerticalAlignment.Center };
        private readonly StackPanel _under = new() { Spacing = 4 };
        private ProgressBar? _bar;
        private TextBlock? _count;

        public VoiceFile File { get; }

        public VoiceRow(VoiceFile file)
        {
            File = file;
            var v = file.Voice;
            _pick = new RadioButton { GroupName = "voices", Content = Ui.Column(0, new TextBlock { Text = v.Name }, Ui.Text(v.About, "Caption")) };
            AutomationProperties.SetName(_pick, $"{v.Name}, {v.About}");
            _pick.Click += (_, _) => App.Narrator.SetVoice(v);
            Content = Ui.Column(2, Ui.Columns("*,Auto", _pick, _action), _under);
            Show(ModelStore.ProgressOf(file), null);
        }

        public void Mark(Voice chosen)
        {
            _pick.IsEnabled = File.Ready;
            _pick.IsChecked = File.Ready && File.Voice == chosen;
        }

        public void Show(ModelStore.Progress? p, string? error)
        {
            var v = File.Voice;
            if (p != null)
            {
                if (_bar == null)
                {
                    _under.Children.Clear();
                    _under.Children.Add(_bar = new ProgressBar());
                    _under.Children.Add(_count = Ui.Text("", "Caption"));
                    _action.Content = Ui.Button("Cancel", null, () => ModelStore.Cancel(File));
                    AutomationProperties.SetName(_bar, $"Downloading {v.Name}");
                }
                _bar.IsIndeterminate = p.Total == 0;
                _bar.Maximum = Math.Max(1, p.Total);
                _bar.Value = p.Done;
                _count!.Text = p.Total == 0 ? "Starting" : $"{p.Done / 1e6:N0} of {p.Total / 1e6:N0} MB";
                return;
            }
            _bar = null;
            _under.Children.Clear();
            if (error != null) _under.Children.Add(Ui.Text(error, "Critical"));
            _action.Content = File.Ready
                ? Ui.IconButton(Glyph.Delete, $"Delete {v.Name}", () =>
                {
                    App.Narrator.Delete(File);
                    Show(null, null);
                })
                : Ui.Button($"{v.Megabytes} MB", Glyph.Download, () =>
                {
                    Show(new(0, 0), null);
                    Ui.Run(() => ModelStore.Download(File));
                });
            if (!File.Ready) AutomationProperties.SetName((Button)_action.Content, $"Download {v.Name}, {v.Megabytes} MB");
            Mark(App.Narrator.Voice);
        }
    }
}
