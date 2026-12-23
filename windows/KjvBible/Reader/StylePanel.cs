using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace KjvBible.Reader;

/// <summary>Font, size, spacing and page color. Used in the reader's flyout and on the settings page.</summary>
public sealed partial class StylePanel : UserControl
{
    public StylePanel()
    {
        Loaded += (_, _) => Build();
    }

    private void Build()
    {
        var s = App.Settings;
        var fonts = new ComboBox { HorizontalAlignment = HorizontalAlignment.Stretch, Header = "Font" };
        foreach (var f in ReadingFont.All)
            fonts.Items.Add(new ComboBoxItem { Content = new TextBlock { Text = f.Name, FontFamily = f.Family, FontSize = 16 }, Tag = f.Key });
        fonts.SelectedIndex = Array.FindIndex(ReadingFont.All, f => f.Key == ReadingFont.Get(s.Font).Key);
        fonts.SelectionChanged += (_, _) => s.Update(x => x.Font = ReadingFont.All[fonts.SelectedIndex].Key);

        var pages = Ui.Wrap(6, ReadingPalette.All.Select(p => (UIElement)PageButton(p)));

        Content = Ui.Column(12,
            Ui.Column(6, Ui.Text("Page"), pages),
            fonts,
            Slider("Text size", s.FontSize, 12, 44, 1, "0", (x, v) => x.FontSize = v),
            Slider("Line spacing", s.LineHeight, 1.2, 2.4, 0.05, "0.00", (x, v) => x.LineHeight = v),
            Slider("Column width", s.ColumnWidth, 480, 1200, 20, "0", (x, v) => x.ColumnWidth = v),
            new Expander
            {
                Header = "More", HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Stretch,
                Content = Ui.Column(8,
                    Slider("Weight", s.FontWeight, 300, 800, 50, "0", (x, v) => x.FontWeight = (int)v),
                    Slider("Letter spacing", s.LetterSpacing, -0.03, 0.12, 0.01, "0.00", (x, v) => x.LetterSpacing = v),
                    Slider("Space between verses", s.VerseSpacing, 0, 28, 1, "0", (x, v) => x.VerseSpacing = v),
                    Switch("Verse numbers", s.VerseNumbers, (x, v) => x.VerseNumbers = v),
                    Switch("Large first letter", s.DropCap, (x, v) => x.DropCap = v),
                    Switch("Words of Christ in red", s.RedLetters, (x, v) => x.RedLetters = v),
                    Switch("Supplied words in italics", s.Italics, (x, v) => x.Italics = v),
                    Switch("Justified text", s.Justify, (x, v) => x.Justify = v)),
            });
    }

    private Button PageButton(ReadingPalette p)
    {
        var dark = ActualTheme == ElementTheme.Dark;
        var windows = p.Key == "windows";
        var b = new Button
        {
            Width = 44, Height = 36, Padding = new Thickness(0),
            Content = new TextBlock { Text = "Aa", Foreground = windows ? null : new SolidColorBrush(ReadingPalette.Rgb(dark ? p.DarkInk : p.Ink)) },
            BorderThickness = new Thickness(App.Settings.Page == p.Key ? 2 : 1),
        };
        if (windows) ((TextBlock)b.Content).ClearValue(TextBlock.ForegroundProperty);
        else
        {
            var paper = new SolidColorBrush(ReadingPalette.Rgb(dark ? p.DarkPaper : p.Paper));
            b.Background = paper;
            b.Resources["ButtonBackgroundPointerOver"] = paper;
            b.Resources["ButtonBackgroundPressed"] = paper;
        }
        if (App.Settings.Page == p.Key) b.BorderBrush = Ui.Resource("AccentFillColorDefaultBrush");
        Ui.Named(b, p.Name);
        b.Click += (_, _) =>
        {
            App.Settings.Update(s => s.Page = p.Key);
            Build();
        };
        return b;
    }

    private static UIElement Slider(string name, double value, double min, double max, double step, string format, Action<Settings, float> set)
    {
        var shown = Ui.Text(value.ToString(format), "Secondary");
        var slider = new Slider { Minimum = min, Maximum = max, StepFrequency = step, Value = value, IsThumbToolTipEnabled = false };
        AutomationProperties.SetName(slider, name);
        slider.ValueChanged += (_, e) =>
        {
            shown.Text = e.NewValue.ToString(format);
            App.Settings.Update(s => set(s, (float)e.NewValue));
        };
        return Ui.Column(0, Ui.Columns("*,Auto", Ui.Text(name), shown), slider);
    }

    private static UIElement Switch(string name, bool value, Action<Settings, bool> set)
    {
        var box = new CheckBox { Content = name, IsChecked = value };
        box.Click += (_, _) => App.Settings.Update(s => set(s, box.IsChecked == true));
        return box;
    }
}
