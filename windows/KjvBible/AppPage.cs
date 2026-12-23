using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible;

/// <summary>One page of the main window. Each kind of page is made once and shown again with a new route.</summary>
public abstract partial class AppPage : UserControl
{
    public abstract void Show(Route route);

    protected static void Go(Route route) => App.Window.Go(route);

    protected static void Read(int verseId) => App.Window.Go(new ReadRoute(verseId));

    protected static ContentControl Host() => new()
    {
        HorizontalContentAlignment = HorizontalAlignment.Stretch, VerticalContentAlignment = VerticalAlignment.Stretch, IsTabStop = false,
    };

    /// <summary>A list on the left, what is picked on the right.</summary>
    protected static Grid MasterDetail(string title, FrameworkElement search, FrameworkElement list, FrameworkElement detail, FrameworkElement? action = null)
    {
        var heading = Ui.Text(title, "Subtitle");
        heading.VerticalAlignment = VerticalAlignment.Center;
        var top = Ui.Margin(Ui.Column(10, Ui.Columns("*,Auto", heading, action), search), 16, 16, 16, 8);
        var border = new Border { Style = Ui.Style("Pane"), BorderThickness = new Thickness(1, 0, 0, 0), Child = detail };
        return Ui.Columns("320,*", Ui.Rows("Auto,*", top, list), border);
    }

    protected static UIElement Hint(string glyph, string title, string text) => new StackPanel
    {
        Spacing = 8, MaxWidth = 420, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(24),
        Children =
        {
            new FontIcon { Glyph = glyph, FontSize = 40, Opacity = 0.6 },
            new TextBlock { Text = title, Style = Ui.Style("Subtitle"), TextAlignment = TextAlignment.Center },
            new TextBlock { Text = text, Style = Ui.Style("Secondary"), TextAlignment = TextAlignment.Center },
        },
    };
}
