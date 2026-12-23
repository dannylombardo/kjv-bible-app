using KjvBible.Core;
using KjvBible.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace KjvBible.Pages;

public sealed partial class HomePage : AppPage
{
    public override void Show(Route route) => Ui.Run(async () =>
    {
        var today = DateOnly.FromDateTime(DateTime.Now);
        var verse = (await App.Bible.VerseOfTheDay(today))!;
        var highlights = App.User.Highlights.OrderByDescending(h => h.Value.Created).Take(6).ToList();
        var recent = (await App.Bible.Verses(highlights.Select(h => h.Key))).ToDictionary(v => v.Id);

        var hour = DateTime.Now.Hour;
        var greeting = hour is >= 5 and < 12 ? "Good morning" : hour is >= 12 and < 17 ? "Good afternoon" : "Good evening";
        var plans = App.User.Plans.Where(p => !p.Finished).ToList();

        Content = Ui.Page(Ui.Column(12,
            Ui.Column(0, Ui.Text(today.ToString("dddd, MMMM d"), "Secondary"), Ui.Text(greeting, "Title")),
            Ui.Margin(TwoColumns(Daily(verse), Ui.Column(12, Continue(), plans.Count > 0 ? PlanCard(plans[0], today) : StartPlan())), 0, 8, 0, 0),
            plans.Count > 1 ? new CardGrid(300, plans.Skip(1).Select(p => (UIElement)PlanCard(p, today))) : null,
            Ui.Text("Explore", "Section"),
            new CardGrid(210,
            [
                Tile(Glyph.List, "Concordance", "Every word in the KJV", new ConcordanceRoute()),
                Tile(Glyph.Translate, "Hebrew and Greek", "Strong's numbers", new StrongsRoute()),
                Tile(Glyph.Globe, "Atlas", "962 Bible places", new AtlasRoute()),
                Tile(Glyph.Route, "Journeys", "Follow 19 on the map", new AtlasRoute(Journey: 1)),
                Tile(Glyph.Timeline, "Timeline", "Creation to eternity", new TimelineRoute()),
                Tile(Glyph.Shield, "Defending the KJV", "What other versions change", new DefenseRoute()),
                Tile(Glyph.Dictionary, "Webster's 1828", "What the words meant", new DictionaryRoute()),
                Tile(Glyph.Ask, "Ask", "An offline study assistant", new AskRoute()),
            ]),
            recent.Count > 0 ? Ui.Text("Recent highlights", "Section") : null,
            recent.Count == 0 ? null : new CardGrid(300, highlights.Where(h => recent.ContainsKey(h.Key)).Select(h => HighlightCard(recent[h.Key], h.Value.Color)))),
            1100);
    });

    /// <summary>Two cards side by side, or one above the other in a narrow window.</summary>
    private static Panel TwoColumns(FrameworkElement a, FrameworkElement b) => new CardGrid(360, [a, b]);

    private static Border Daily(Verse v)
    {
        var text = Ui.Selectable($"“{v.Text}”");
        text.FontFamily = ReadingFont.Get(App.Settings.Font).Family;
        text.FontSize = 20;
        text.LineHeight = 30;
        var label = App.Bible.Label(v.Id);
        return Ui.Boxed(Ui.Column(14,
            Ui.Row(8, Ui.Icon(Glyph.Sun), Ui.Text("Verse of the day", "Strong")),
            text,
            Ui.Text(label, "Accent"),
            Ui.Row(8, Ui.Button("Read the chapter", Glyph.Read, () => Read(v.Id), accent: true),
                Ui.IconButton(Glyph.Copy, "Copy", () =>
                {
                    Ui.Copy($"“{v.Text}”\n{label} (KJV)");
                    App.Window.Toast($"Copied {label}");
                }),
                Ui.IconButton(Glyph.Share, "Share", () => ShareText.Show(App.Window.Root, label, $"“{v.Text}”\n{label} (KJV)")))));
    }

    private static Button Continue()
    {
        var here = App.Settings.LastVerse;
        var name = App.Bible.Label(Ref.ChapterOf(here));
        return Ui.CardButton($"Continue reading {name}", Ui.Column(4, Ui.Row(8, Ui.Icon(Glyph.Read), Ui.Text("Continue reading", "Secondary")),
            Ui.Text(name, "Subtitle")), () => Go(new ReadRoute(0)));
    }

    private static Button StartPlan() => Ui.CardButton("Start a reading plan", Ui.Column(4, Ui.Row(8, Ui.Icon(Glyph.Calendar), Ui.Text("Reading plans", "Secondary")),
        Ui.Text("Read the Bible in a year", "Subtitle"), Ui.Text("Pick a ready-made plan or make your own.", "Secondary")), () => Go(new PlansRoute()));

    private Border PlanCard(ReadingPlan p, DateOnly today)
    {
        var day = p.NextDay;
        var behind = p.Behind(today);
        return Ui.Boxed(Ui.Column(8,
            Ui.Row(8, Ui.Icon(Glyph.Calendar), Ui.Text(p.Name, "Secondary")),
            Ui.Text(PlanBuilder.Label(p.Days[day], b => App.Bible.Book(b)!.Name), "Subtitle"),
            new ProgressBar { Maximum = p.Total, Value = p.DoneCount },
            Ui.Text($"Day {day + 1} of {p.Total}" + (behind > 0 ? $" · {behind} {(behind == 1 ? "day" : "days")} behind" : p.DoneForToday(today) ? " · ahead of schedule" : ""), "Caption"),
            Ui.Row(8,
                Ui.Button("Read", Glyph.Read, () => Read(Ref.Verse(p.Days[day][0].Book, p.Days[day][0].Chapter, 0))),
                Ui.Button("Mark as read", Glyph.Check, () =>
                {
                    App.User.SetDayDone(p.Id, day, true);
                    Show(new HomeRoute());
                }),
                Ui.Link("Open plan", () => Go(new PlansRoute(p.Id))))));
    }

    private static Button Tile(string glyph, string title, string about, Route route) =>
        Ui.CardButton(title, Ui.Column(6, new FontIcon { Glyph = glyph, FontSize = 22, Style = Ui.Style("AccentIcon"), HorizontalAlignment = HorizontalAlignment.Left },
            Ui.Text(title, "Strong"), Ui.Text(about, "Caption")), () => Go(route));

    private static Button HighlightCard(Verse v, int color) => Ui.CardButton(App.Bible.Label(v.Id), Ui.Columns("Auto,*",
        new Border { Width = 4, CornerRadius = new CornerRadius(2), Background = new SolidColorBrush(HighlightColors.Get(color)), Margin = new Thickness(0, 0, 12, 0) },
        Ui.Column(2, Ui.Text(App.Bible.Label(v.Id), "Accent"), Ui.Text(v.Text, "Body", 3))), () => Read(v.Id));
}
