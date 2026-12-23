using KjvBible.Core;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

/// <summary>A chapter of the KJV beside another version, verse against verse.</summary>
public sealed partial class ComparePage : AppPage
{
    private sealed record Pair(Verse Kjv, AltVerse Alt, VersionInfo Version);

    private readonly TextBlock _where = Ui.Text("", "Strong");
    private readonly ComboBox _versions = new() { MinWidth = 260 };
    private readonly CheckBox _only = new() { Content = "Only verses with changes" };
    private readonly TextBlock _legend = Ui.Text("", "Secondary");
    private readonly TextBlock _otherName = Ui.Text("", "Accent");
    private readonly ListView _list;
    private List<VersionInfo> _infos = [];
    private ChapterRef _chapter;
    private int _verse;

    public ComparePage()
    {
        _list = Ui.List<Pair>(Row, p => Read(p.Kjv.Id), p => $"Verse {p.Kjv.Number}");
        var picker = new DropDownButton { Content = _where, Flyout = BookPicker.Create(() => _chapter, id => Go(new CompareRoute(id))) };
        Ui.Named(picker, "Choose a passage");
        _versions.SelectionChanged += (_, _) =>
        {
            if (_versions.SelectedIndex < 0 || _infos[_versions.SelectedIndex].Id == App.Settings.CompareVersion) return;
            App.Settings.CompareVersion = _infos[_versions.SelectedIndex].Id;
            App.Settings.Save();
            Load();
        };
        _only.Click += (_, _) => Load();
        var bar = Ui.Wrap(8, [Ui.IconButton(Glyph.Previous, "Previous chapter", () => Step(-1)), picker,
            Ui.IconButton(Glyph.Next, "Next chapter", () => Step(1)), _versions, _only]);
        var heads = Ui.Margin(Ui.Columns("48,*,24,*", null, Ui.Text("King James Version", "Accent"), null, _otherName), 24, 8, 24, 4);
        Content = Ui.Rows("Auto,Auto,*", Ui.Margin(Ui.Column(8, Ui.Text("Compare versions", "Title"), bar, _legend), 24, 20, 24, 0), heads, Ui.Margin(_list, 12, 0, 12, 0));
    }

    private static UIElement Row(Pair p)
    {
        var kjv = CompareText.Kjv(p.Kjv.Text, p.Alt, p.Version);
        var other = CompareText.Other(p.Kjv.Text, p.Alt, p.Version);
        var row = Ui.Columns("48,*,24,*", Ui.Text(p.Kjv.Number.ToString(), "Accent"), kjv, null,
            p.Alt.Changed ? Ui.Column(4, other, CompareText.Badges(p.Alt, p.Version)) : other);
        return p.Alt.Changed ? new Border { Style = Ui.Style("ChangedCard"), Padding = new Thickness(0, 8, 0, 8), Child = row } : row;
    }

    public override void Show(Route route)
    {
        var id = ((CompareRoute)route).VerseId;
        _chapter = Ref.ChapterOf(id);
        _verse = Ref.Number(id);
        Load();
    }

    private void Step(int by)
    {
        var i = App.Bible.IndexOf(_chapter) + by;
        if (i >= 0 && i < App.Bible.Chapters.Count) Go(new CompareRoute(Ref.Verse(App.Bible.Chapters[i].Book, App.Bible.Chapters[i].Chapter, 0)));
    }

    private void Load() => Ui.Run(async () =>
    {
        var chapter = _chapter;
        if (_infos.Count == 0)
        {
            _infos = await App.Bible.Versions();
            foreach (var v in _infos) _versions.Items.Add(v.Name);
            _versions.SelectedIndex = Math.Max(0, _infos.FindIndex(v => v.Id == App.Settings.CompareVersion));
        }
        var version = _infos[_versions.SelectedIndex];
        var verses = await App.Bible.Chapter(chapter);
        var alt = await App.Bible.AltVerses(version.Id, verses.Select(v => v.Id).ToList());
        if (chapter != _chapter) return;
        _where.Text = App.Bible.Label(chapter);
        _otherName.Text = version.Name;
        ToolTipService.SetToolTip(_otherName, version.About);
        _legend.Text = version.Code == "ASV"
            ? "Red words are in the KJV but not in the ASV. Underlined words are the ASV's own."
            : $"Red marks the KJV key words (God, Lord, Jesus, Christ, blood…) and verses the {version.Code} leaves out.";
        var pairs = verses.Select(v => new Pair(v, alt[v.Id], version)).Where(p => _only.IsChecked != true || p.Alt.Changed).ToList();
        _list.ItemsSource = pairs;
        if (pairs.Count == 0) _legend.Text = "No key words or verses are left out in this chapter.";
        if (_verse > 1 && pairs.FirstOrDefault(p => p.Kjv.Number == _verse) is { } target) _list.ScrollIntoView(target, ScrollIntoViewAlignment.Leading);
        _verse = 0;
    });
}
