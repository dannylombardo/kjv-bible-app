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
    private readonly RadioButtons _voices = new() { Header = "Voice" };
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

        foreach (var v in Voice.All) _voices.Items.Add(Ui.Column(0, new TextBlock { Text = v.Name }, Ui.Text(v.About, "Caption")));
        _voices.SelectionChanged += (_, _) => { if (!_quiet && _voices.SelectedIndex >= 0) n.SetVoice(Voice.All[_voices.SelectedIndex]); };
        _speed.ValueChanged += (_, e) => { if (!_quiet) n.SetSpeed(e.NewValue); };
        var speeds = Ui.Columns("Auto,*,Auto", Ui.Button("Slower", null, () => n.SetSpeed(n.Speed - 0.1)), _speedText, Ui.Button("Faster", null, () => n.SetSpeed(n.Speed + 0.1)));
        var choices = Ui.Column(8, _voices, _speed, speeds);
        choices.Width = 260;
        var choose = new DropDownButton { Content = _choice, Flyout = new Flyout { Content = choices, Placement = FlyoutPlacementMode.TopEdgeAlignedRight }, VerticalAlignment = VerticalAlignment.Center };
        Ui.Named(choose, "Voice and speed");

        var row = Ui.Columns("Auto,Auto,*,Auto,Auto", about, Ui.Row(4, _back, _main, _ahead), _slider, choose, Ui.IconButton(Glyph.Clear, "Stop reading aloud", n.Stop));
        row.ColumnSpacing = 10;
        Content = Ui.Rows("Auto,Auto", new Border { Style = Ui.Style("Divider") }, Ui.Margin(row, 8, 6, 12, 6));

        Loaded += (_, _) =>
        {
            n.Changed += Refresh;
            Refresh();
        };
        Unloaded += (_, _) => n.Changed -= Refresh;
        Refresh();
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
        _voices.SelectedIndex = Array.IndexOf(Voice.All, n.Voice);
        _speed.Value = n.Speed;
        _quiet = false;
    }
}
