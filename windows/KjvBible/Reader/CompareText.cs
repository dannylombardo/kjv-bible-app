using KjvBible.Core;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Documents;
using Microsoft.UI.Xaml.Media;
using Windows.UI.Text;

namespace KjvBible.Reader;

/// <summary>The KJV beside another version, with the KJV words the other leaves out marked.</summary>
public static class CompareText
{
    /// <summary>The ASV shares the KJV's old English, so every word is compared; for others, only the key words.</summary>
    private static bool KeysOnly(VersionInfo v) => v.Code != "ASV";

    public static TextBlock Kjv(string text, AltVerse alt, VersionInfo version) =>
        Marked(WordDiff.Compare(text, alt.Missing ? "" : alt.Text, alt.Missing || !KeysOnly(version) ? null : alt.Dropped), critical: true);

    public static TextBlock Other(string kjv, AltVerse alt, VersionInfo version)
    {
        if (alt.Missing)
        {
            var gone = Ui.Text($"This verse is not in the {version.Name}.", "Critical");
            gone.FontStyle = FontStyle.Italic;
            return gone;
        }
        return KeysOnly(version) ? Ui.Selectable(alt.Text) : Marked(WordDiff.Compare(alt.Text, kjv), critical: false);
    }

    public static StackPanel Badges(AltVerse alt, VersionInfo version)
    {
        var row = Ui.Row(6);
        if (alt.Missing) row.Children.Add(Ui.Badge($"Removed in the {version.Code}", critical: true));
        foreach (var w in alt.Dropped) row.Children.Add(Ui.Badge($"“{w}” missing", critical: true));
        return row;
    }

    public static StackPanel Block(string kjv, AltVerse alt, VersionInfo version, bool showKjv) => Ui.Column(4,
        alt.Changed ? Badges(alt, version) : null,
        showKjv ? Ui.Text("KJV", "Accent") : null,
        showKjv ? Kjv(kjv, alt, version) : null,
        Ui.Text(version.Name, "Accent"),
        Other(kjv, alt, version));

    private static TextBlock Marked(List<DiffSpan> spans, bool critical)
    {
        var t = Ui.Selectable("");
        foreach (var s in spans)
        {
            var run = new Run { Text = s.Text };
            if (s.Marked && critical)
            {
                run.Foreground = (Brush)Microsoft.UI.Xaml.Application.Current.Resources["SystemFillColorCriticalBrush"];
                run.FontWeight = FontWeights.Bold;
            }
            else if (s.Marked) run.TextDecorations = TextDecorations.Underline;
            t.Inlines.Add(run);
        }
        return t;
    }
}
