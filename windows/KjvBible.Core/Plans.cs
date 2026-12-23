namespace KjvBible.Core;

/// <summary>A note on a verse or verse range, or a general note when VerseId is 0. Times are Unix milliseconds.</summary>
public sealed record Note(long Id, int VerseId, int VerseEnd, string Title, string Body, long Created, long Updated);

/// <summary>A reading plan: a list of days, each a list of chapters.</summary>
public sealed record ReadingPlan(long Id, string Name, string About, DateOnly Start, List<List<ChapterRef>> Days, HashSet<int> Done)
{
    public int Total => Days.Count;
    public int DoneCount => Done.Count(d => d >= 0 && d < Total);
    public bool Finished => DoneCount >= Total;

    /// <summary>The first day not yet read.</summary>
    public int NextDay => Enumerable.Range(0, Total).Where(d => !Done.Contains(d)).DefaultIfEmpty(Total).First();

    public int ScheduledDay(DateOnly today) => today.DayNumber - Start.DayNumber;

    /// <summary>Days before today that are still unread. Today's reading doesn't count yet.</summary>
    public int Behind(DateOnly today) => Math.Max(0, Math.Min(ScheduledDay(today), Total) - DoneCount);

    public bool DoneForToday(DateOnly today) => NextDay > ScheduledDay(today);

    public DateOnly DateOf(int day) => Start.AddDays(day);
}

/// <summary>Stores days compactly: chapters as book*1000+chapter, "," within a day, "|" between days.</summary>
public static class PlanCodec
{
    public static string Encode(IEnumerable<List<ChapterRef>> days) =>
        string.Join('|', days.Select(d => string.Join(',', d.Select(c => c.Book * 1000 + c.Chapter))));

    public static List<List<ChapterRef>> Decode(string s) => s.Length == 0 ? [] : s.Split('|')
        .Select(d => d.Split(',', StringSplitOptions.RemoveEmptyEntries).Select(int.Parse).Select(n => new ChapterRef(n / 1000, n % 1000)).ToList())
        .ToList();
}

public sealed record PlanTemplate(string Key, string Title, string About);

public static class PlanBuilder
{
    public static readonly PlanTemplate[] Templates =
    [
        new("year", "Bible in a Year", "Genesis to Revelation in 365 days, about 85 verses a day."),
        new("both", "Old & New Testament", "A year of daily readings from both testaments side by side."),
        new("nt90", "New Testament in 90 Days", "Matthew to Revelation in three months."),
        new("gospels", "The Gospels in 30 Days", "Matthew, Mark, Luke and John in a month."),
        new("wisdom", "Psalms & Proverbs", "Psalms and Proverbs in two months."),
    ];

    public static List<List<ChapterRef>> Build(string template, IReadOnlyList<ChapterRef> all, Func<ChapterRef, int> size)
    {
        List<ChapterRef> Of(Func<int, bool> book) => all.Where(c => book(c.Book)).ToList();
        return template switch
        {
            "both" => Parallel(Spread(Of(b => b <= 39), size, 365), Spread(Of(b => b >= 40), size, 365)),
            "nt90" => Spread(Of(b => b >= 40), size, 90),
            "gospels" => Spread(Of(b => b is >= 40 and <= 43), size, 30),
            "wisdom" => Spread(Of(b => b is 19 or 20), size, 60),
            _ => Spread(all, size, 365),
        };
    }

    /// <summary>
    /// Splits chapters, in order, into readings of about equal length by verse count,
    /// so a long chapter (Psalm 119) takes a day to itself.
    /// </summary>
    public static List<List<ChapterRef>> Spread(IReadOnlyList<ChapterRef> chapters, Func<ChapterRef, int> size, int days)
    {
        if (chapters.Count == 0) return [];
        var n = Math.Clamp(days, 1, chapters.Count);
        double total = chapters.Sum(size), read = 0;
        var plan = Enumerable.Range(0, n).Select(_ => new List<ChapterRef>()).ToList();
        var day = 0;
        for (var i = 0; i < chapters.Count; i++)
        {
            double w = size(chapters[i]);
            // Move on when this day has its share, but never leave later days empty.
            if (plan[day].Count > 0 && day < n - 1 &&
                (read + w / 2 > total * (day + 1) / n || chapters.Count - i <= n - day - 1)) day++;
            plan[day].Add(chapters[i]);
            read += w;
        }
        return plan.Where(d => d.Count > 0).ToList();
    }

    /// <summary>Two lists read side by side each day.</summary>
    public static List<List<ChapterRef>> Parallel(List<List<ChapterRef>> a, List<List<ChapterRef>> b) =>
        Enumerable.Range(0, Math.Max(a.Count, b.Count))
            .Select(i => (i < a.Count ? a[i] : []).Concat(i < b.Count ? b[i] : []).ToList()).ToList();

    /// <summary>"Genesis 1–3", "Genesis 50; Exodus 1–2".</summary>
    public static string Label(IReadOnlyList<ChapterRef> day, Func<int, string> bookName)
    {
        var parts = new List<string>();
        for (var i = 0; i < day.Count;)
        {
            var j = i;
            while (j + 1 < day.Count && day[j + 1].Book == day[i].Book && day[j + 1].Chapter == day[j].Chapter + 1) j++;
            var name = bookName(day[i].Book);
            parts.Add(j == i ? $"{name} {day[i].Chapter}" : $"{name} {day[i].Chapter}–{day[j].Chapter}");
            i = j + 1;
        }
        return string.Join("; ", parts);
    }
}
