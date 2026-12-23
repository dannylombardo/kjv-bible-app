using KjvBible.Core;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

/// <summary>Why the KJV: its history, the manuscripts, and every verse modern versions change.</summary>
public sealed partial class DefensePage : AppPage
{
    private static readonly (string Key, string Name)[] ChangeWords =
    [
        ("", "Removed verses"), ("blood", "blood"), ("jesus", "Jesus"), ("christ", "Christ"), ("lord", "Lord"), ("god", "God"), ("son", "Son"),
        ("begotten", "begotten"), ("firstborn", "firstborn"), ("spirit", "Spirit / Ghost"), ("father", "Father"), ("hell", "hell"), ("repent", "repent"),
        ("faith", "faith"), ("saved", "saved"), ("sins", "sins"), ("cross", "cross"), ("virgin", "virgin"), ("lucifer", "Lucifer"),
    ];

    private readonly NavigationView _nav = new()
    {
        PaneDisplayMode = NavigationViewPaneDisplayMode.Top, IsSettingsVisible = false, IsBackButtonVisible = NavigationViewBackButtonVisible.Collapsed,
    };
    private readonly ContentControl _host = Host();
    private List<VersionInfo> _versions = [];
    private string _word = "";

    public DefensePage()
    {
        _nav.MenuItems.Add(new NavigationViewItem { Content = "Overview", Tag = new DefenseRoute() });
        foreach (var t in DefenseContent.Topics) _nav.MenuItems.Add(new NavigationViewItem { Content = t.Title, Tag = new DefenseRoute(t.Key) });
        _nav.MenuItems.Add(new NavigationViewItem { Content = "Every change", Tag = new DefenseRoute(null, "") });
        _nav.ItemInvoked += (_, e) => { if (e.InvokedItemContainer?.Tag is Route r) Go(r); };
        _nav.Content = _host;
        Content = _nav;
    }

    public override void Show(Route route) => Ui.Run(async () =>
    {
        var r = (DefenseRoute)route;
        if (_versions.Count == 0) _versions = await App.Bible.Versions();
        _nav.SelectedItem = _nav.MenuItems.OfType<NavigationViewItem>().First(i =>
            i.Tag is DefenseRoute d && d.Topic == r.Topic && (d.ChangedWord == null) == (r.ChangedWord == null));
        var topic = DefenseContent.Topics.FirstOrDefault(t => t.Key == r.Topic);
        _host.Content = topic != null ? await Topic(topic) : r.ChangedWord != null ? await Changes(r.ChangedWord) : await Overview();
    });

    private async Task<UIElement> Overview()
    {
        var counts = await App.Bible.ChangeCounts(1);
        UIElement Stat(string key, string label) => Ui.CardButton(label, Ui.Column(0, Ui.Text(counts.GetValueOrDefault(key).ToString(), "Title"),
            Ui.Text(label, "Secondary")), () => Go(new DefenseRoute(null, key)));
        var refs = (int[]? ids) => ids == null ? null : Ui.Wrap(4, ids.Select(id => (UIElement)Ui.Button(App.Bible.Label(id), null, () => Read(id))));
        return Ui.Page(Ui.Column(12,
            Ui.Text("Why the King James Bible", "Title"),
            Ui.Text(DefenseContent.Intro),
            new CardGrid(200, [Stat("", "verses removed"), Stat("blood", "verses drop “blood”"), Stat("jesus", "verses drop the name “Jesus”")]),
            Ui.Text("Counts compare the KJV with the Berean Standard Bible, which follows the same Greek text as the NIV and ESV.", "Caption"),
            Ui.Text("The verses", "Section"),
            new CardGrid(260, DefenseContent.Topics.Select(t => (UIElement)Ui.CardButton(t.Title, Ui.Column(2, Ui.Text(t.Title, "Strong"),
                Ui.Text(t.Subtitle, "Secondary"), Ui.Text($"{t.Verses.Length} passages", "Caption")), () => Go(new DefenseRoute(t.Key))))),
            Ui.Text("Why it matters", "Section"),
            new CardGrid(380, DefenseContent.Arguments.Select(a => (UIElement)Ui.Boxed(Ui.Column(6, Ui.Text(a.Title, "Strong"), Ui.Text(a.Text), refs(a.Refs))))),
            Ui.Text("Two Greek texts", "Section"),
            Ui.Boxed(Ui.Text(DefenseContent.TwoTexts)),
            Ui.Text("History", "Section"),
            Ui.Column(16, DefenseContent.History.Select(h => (UIElement)Ui.Columns("130,*", Ui.Text(h.Year, "Accent"),
                Ui.Column(2, Ui.Text(h.Title, "Strong"), Ui.Text(h.Text, "Secondary")))).ToArray())), 1000);
    }

    private async Task<UIElement> Topic(DefenseTopic topic)
    {
        var version = _versions.First(v => v.Id == App.Settings.CompareVersion);
        var cards = new List<UIElement>();
        foreach (var d in topic.Verses)
        {
            var verses = await App.Bible.Range(d.Id, d.Last);
            var alt = await App.Bible.AltVerses(version.Id, verses.Select(v => v.Id).ToList());
            UIElement Pair(Verse v) => Ui.Columns("*,24,*",
                Ui.Column(4, Ui.Text(verses.Count > 1 ? $"KJV {v.Chapter}:{v.Number}" : "KJV", "Accent"), CompareText.Kjv(v.Text, alt[v.Id], version)), null,
                Ui.Column(4, Ui.Text(version.Code, "Accent"), CompareText.Other(v.Text, alt[v.Id], version)));
            var body = Ui.Column(10, Ui.Text(App.Bible.RangeLabel(d.Id, d.Last), "Accent"), Ui.Text(d.Title, "Subtitle"), Ui.Text(d.Note, "Secondary"),
                new Border { Style = Ui.Style("Divider") }, Pair(verses[0]));
            if (verses.Count > 1)
                body.Children.Add(new Expander { Header = "The whole passage", Content = Ui.Column(12, verses.Skip(1).Select(Pair).ToArray()),
                    HorizontalAlignment = HorizontalAlignment.Stretch, HorizontalContentAlignment = HorizontalAlignment.Stretch });
            body.Children.Add(Ui.Row(12, Ui.Link("Read", () => Read(d.Id)), Ui.Link("Compare the chapter", () => Go(new CompareRoute(d.Id)))));
            cards.Add(Ui.Boxed(body));
        }
        return Ui.Page(Ui.Column(12, [Ui.Text(topic.Title, "Title"), Ui.Text(topic.Intro), VersionPicker(() => Show(new DefenseRoute(topic.Key))), .. cards]), 1000);
    }

    private ComboBox VersionPicker(Action changed)
    {
        var box = new ComboBox { Header = "Compare with", MinWidth = 280 };
        foreach (var v in _versions) box.Items.Add(v.Name);
        box.SelectedIndex = _versions.FindIndex(v => v.Id == App.Settings.CompareVersion);
        box.SelectionChanged += (_, _) =>
        {
            App.Settings.CompareVersion = _versions[box.SelectedIndex].Id;
            App.Settings.Save();
            changed();
        };
        return box;
    }

    private async Task<UIElement> Changes(string word)
    {
        _word = word;
        var version = _versions.First(v => v.Id == App.Settings.CompareVersion);
        var counts = await App.Bible.ChangeCounts(version.Id);
        var ids = await App.Bible.Changes(version.Id, word);
        var verses = await App.Bible.Verses(ids);
        var alt = await App.Bible.AltVerses(version.Id, ids);
        var keys = ChangeWords.Where(w => counts.GetValueOrDefault(w.Key) > 0).ToList();
        var pick = new ComboBox { Header = "Left out", MinWidth = 240 };
        foreach (var (key, name) in keys) pick.Items.Add($"{name} ({counts[key]})");
        pick.SelectedIndex = keys.FindIndex(k => k.Key == word);
        pick.SelectionChanged += (_, _) => Go(new DefenseRoute(null, keys[pick.SelectedIndex].Key));
        var list = Ui.List<Verse>(v => Ui.Columns("120,*,24,*", Ui.Text(App.Bible.ShortLabel(v.Id), "Accent"), CompareText.Kjv(v.Text, alt[v.Id], version), null,
            CompareText.Other(v.Text, alt[v.Id], version)), v => Go(new CompareRoute(v.Id)), v => App.Bible.Label(v.Id));
        list.ItemsSource = verses;
        var label = ChangeWords.FirstOrDefault(w => w.Key == word).Name;
        var summary = word.Length == 0 ? $"{ids.Count} KJV verses the {version.Code} leaves out completely"
            : $"{ids.Count} verses where the KJV says “{label}” and the {version.Code} does not";
        return Ui.Rows("Auto,*", Ui.Margin(Ui.Column(10, Ui.Wrap(12, [pick, VersionPicker(() => Show(new DefenseRoute(null, _word)))]), Ui.Text(summary, "Strong")), 24, 20, 24, 8),
            Ui.Margin(list, 12, 0, 12, 0));
    }
}
