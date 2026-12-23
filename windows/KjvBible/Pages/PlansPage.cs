using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

public sealed partial class PlansPage : AppPage
{
    private static DateOnly Today => DateOnly.FromDateTime(DateTime.Now);
    private static string Label(List<ChapterRef> day) => PlanBuilder.Label(day, b => App.Bible.Book(b)!.Name);

    public override void Show(Route route)
    {
        if (App.User.Plans.FirstOrDefault(p => p.Id == ((PlansRoute)route).Plan) is { } plan) ShowPlan(plan);
        else ShowAll();
    }

    private void ShowAll()
    {
        var mine = App.User.Plans.Select(p => (UIElement)Ui.CardButton(p.Name, Ui.Column(6, Ui.Text(p.Name, "Strong"),
            Ui.Text(p.Finished ? "Finished" : Label(p.Days[p.NextDay]), "Secondary", 1),
            new ProgressBar { Maximum = p.Total, Value = p.DoneCount }, Ui.Text($"{p.DoneCount} of {p.Total} days", "Caption")), () => Go(new PlansRoute(p.Id)))).ToList();
        Content = Ui.Page(Ui.Column(12,
            Ui.Text("Reading plans", "Title"),
            mine.Count > 0 ? Ui.Text("Your plans", "Section") : null,
            mine.Count > 0 ? new CardGrid(300, mine) : null,
            Ui.Text("Start a plan", "Section"),
            new CardGrid(300, PlanBuilder.Templates.Select(t => (UIElement)Ui.CardButton(t.Title, Ui.Column(4, Ui.Text(t.Title, "Strong"),
                Ui.Text(t.About, "Secondary")), () => Ui.Run(() => StartTemplate(t))))),
            Ui.Text("Make your own", "Section"),
            Ui.Row(0, Ui.Button("Make a plan", Glyph.Add, () => Ui.Run(Create), accent: true))));
    }

    private async Task StartTemplate(PlanTemplate t)
    {
        var sizes = await App.Bible.ChapterSizes();
        Go(new PlansRoute(App.User.AddPlan(t.Title, t.About, Today, PlanBuilder.Build(t.Key, App.Bible.Chapters, c => sizes[c])).Id));
    }

    // ------------------------------------------------------------ One plan

    private void ShowPlan(ReadingPlan plan)
    {
        var behind = plan.Behind(Today);
        var next = plan.NextDay;
        var list = Ui.List<int>(d => DayRow(plan, d), d => Read(Ref.Verse(plan.Days[d][0].Book, plan.Days[d][0].Chapter, 0)), d => $"Day {d + 1}, {Label(plan.Days[d])}");
        var status = plan.Finished ? "Finished. Well done." : behind > 0 ? $"{behind} {(behind == 1 ? "day" : "days")} behind" : plan.DoneForToday(Today) ? "Ahead of schedule" : "On schedule";
        var header = Ui.Column(10,
            Ui.Columns("*,Auto", Ui.Text(plan.Name, "Title"), Ui.IconButton(Glyph.Delete, "Delete this plan", () => Ui.Run(() => Delete(plan)))),
            Ui.Text(plan.About, "Secondary"),
            new ProgressBar { Maximum = plan.Total, Value = plan.DoneCount },
            Ui.Text($"{plan.DoneCount} of {plan.Total} days · {status}", "Caption"),
            plan.Finished ? null : Ui.Boxed(Ui.Columns("*,Auto", Ui.Column(2, Ui.Text($"Day {next + 1}", "Secondary"), Ui.Text(Label(plan.Days[next]), "Subtitle")),
                Ui.Row(8, Ui.Button("Read", Glyph.Read, () => Read(Ref.Verse(plan.Days[next][0].Book, plan.Days[next][0].Chapter, 0)), accent: true),
                    Ui.Button("Mark as read", Glyph.Check, () => Set(plan, next, true))))),
            behind > 0 ? Ui.Link("Move the schedule so today is the next unread day", () =>
            {
                App.User.CatchUp(plan.Id, Today);
                Show(new PlansRoute(plan.Id));
            }) : null,
            Ui.Text("Every day", "Section"));
        list.Header = Ui.Margin(header, 12, 24, 12, 4);
        list.MaxWidth = 860;
        list.Padding = new Thickness(12, 0, 12, 32);
        list.ItemsSource = Enumerable.Range(0, plan.Total).ToList();
        Content = list;
    }

    private void Set(ReadingPlan plan, int day, bool done)
    {
        App.User.SetDayDone(plan.Id, day, done);
        Show(new PlansRoute(plan.Id));
    }

    private Grid DayRow(ReadingPlan plan, int day)
    {
        var date = plan.DateOf(day);
        var box = new CheckBox { IsChecked = plan.Done.Contains(day), MinWidth = 32 };
        AutomationProperties.SetName(box, $"Day {day + 1} read");
        box.Click += (_, _) => App.User.SetDayDone(plan.Id, day, box.IsChecked == true);
        return Ui.Columns("Auto,*,Auto", box, Ui.Column(0, Ui.Text(Label(plan.Days[day]), plan.Done.Contains(day) ? "Secondary" : "Body"), Ui.Text($"Day {day + 1}", "Caption")),
            Ui.Text(date == Today ? "Today" : date.ToString("ddd, MMM d"), date == Today ? "Accent" : "Secondary"));
    }

    private async Task Delete(ReadingPlan plan)
    {
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot, Title = $"Delete “{plan.Name}”?", Content = "Your progress in this plan will be lost.", PrimaryButtonText = "Delete",
            CloseButtonText = "Cancel", DefaultButton = ContentDialogButton.Close, RequestedTheme = ActualTheme,
        };
        if (await dialog.ShowAsync() != ContentDialogResult.Primary) return;
        App.User.DeletePlan(plan.Id);
        Go(new PlansRoute());
    }

    // ------------------------------------------------------------ Make your own

    private async Task Create()
    {
        var sizes = await App.Bible.ChapterSizes();
        var name = new TextBox { Header = "Name (optional)" };
        var what = new ComboBox { Header = "What to read", HorizontalAlignment = HorizontalAlignment.Stretch };
        foreach (var s in new[] { "Whole Bible", "Old Testament", "New Testament", "The books I choose" }) what.Items.Add(s);
        var books = new ListView { SelectionMode = ListViewSelectionMode.Multiple, Height = 220, Visibility = Visibility.Collapsed, ItemsSource = App.Bible.Books.Select(b => b.Name).ToList() };
        AutomationProperties.SetName(books, "Books");
        var pace = new RadioButtons { Header = "Pace", MaxColumns = 2, ItemsSource = new[] { "Finish in a number of days", "Chapters a day" }, SelectedIndex = 0 };
        var number = new NumberBox { Value = 365, Minimum = 1, Maximum = 3650, SpinButtonPlacementMode = NumberBoxSpinButtonPlacementMode.Inline };
        AutomationProperties.SetName(number, "Number");
        var mixed = new CheckBox { Content = "Read from both testaments each day" };
        var start = new CalendarDatePicker { Header = "Start on", Date = DateTimeOffset.Now };
        var summary = Ui.Text("", "Secondary");
        var dialog = new ContentDialog
        {
            XamlRoot = XamlRoot, Title = "Make a reading plan", PrimaryButtonText = "Start plan", CloseButtonText = "Cancel", DefaultButton = ContentDialogButton.Primary,
            RequestedTheme = ActualTheme,
            Content = new ScrollViewer { Content = Ui.Margin(Ui.Column(12, name, what, books, pace, number, mixed, start, summary), 0, 0, 16, 0) },
        };

        List<ChapterRef> Chosen() => App.Bible.Chapters.Where(c => what.SelectedIndex switch
        {
            1 => c.Book <= 39, 2 => c.Book >= 40, 3 => books.SelectedItems.Contains(App.Bible.Book(c.Book)!.Name), _ => true,
        }).ToList();
        List<List<ChapterRef>> Days()
        {
            var chapters = Chosen();
            var n = double.IsNaN(number.Value) ? 1 : (int)number.Value;
            if (pace.SelectedIndex == 1) return chapters.Chunk(n).Select(c => c.ToList()).ToList();
            int Size(ChapterRef c) => sizes[c];
            return mixed is { IsChecked: true, Visibility: Visibility.Visible }
                ? PlanBuilder.Parallel(PlanBuilder.Spread(chapters.Where(c => c.Book <= 39).ToList(), Size, n), PlanBuilder.Spread(chapters.Where(c => c.Book >= 40).ToList(), Size, n))
                : PlanBuilder.Spread(chapters, Size, n);
        }
        void Refresh()
        {
            books.Visibility = what.SelectedIndex == 3 ? Visibility.Visible : Visibility.Collapsed;
            var chapters = Chosen();
            mixed.Visibility = pace.SelectedIndex == 0 && chapters.Any(c => c.Book <= 39) && chapters.Any(c => c.Book >= 40) ? Visibility.Visible : Visibility.Collapsed;
            var days = Days();
            dialog.IsPrimaryButtonEnabled = days.Count > 0;
            summary.Text = days.Count == 0 ? "Pick at least one book."
                : $"{chapters.Count:N0} chapters over {days.Count:N0} days, about {chapters.Sum(c => sizes[c]) / days.Count} verses a day.";
        }
        what.SelectionChanged += (_, _) => Refresh();
        books.SelectionChanged += (_, _) => Refresh();
        mixed.Click += (_, _) => Refresh();
        number.ValueChanged += (_, _) => Refresh();
        pace.SelectionChanged += (_, _) =>
        {
            number.Value = pace.SelectedIndex == 1 ? 3 : 365;
            Refresh();
        };
        what.SelectedIndex = 0;

        if (await dialog.ShowAsync() != ContentDialogResult.Primary) return;
        var plan = Days();
        var picked = books.SelectedItems.Cast<string>().ToList();
        var about = what.SelectedIndex == 3 ? string.Join(", ", picked) : (string)what.SelectedItem;
        var title = name.Text.Trim();
        if (title.Length == 0) title = $"{(what.SelectedIndex == 3 && picked.Count > 3 ? "My reading plan" : about)} in {plan.Count} days";
        Go(new PlansRoute(App.User.AddPlan(title, about + ".", DateOnly.FromDateTime((start.Date ?? DateTimeOffset.Now).LocalDateTime), plan).Id));
    }
}
