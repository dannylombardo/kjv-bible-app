namespace KjvBible.Core;

public sealed record Book(int Id, string Name, string ShortName, int Testament, int Chapters)
{
    public bool IsOld => Testament == 0;
}

public sealed record Verse(int Book, int Chapter, int Number, string Text)
{
    public int Id => Ref.Verse(Book, Chapter, Number);
}

/// <summary>One Hebrew or Greek word of a verse.</summary>
public sealed record Word(int Pos, string Original, string Translit, string Gloss, string Strong, string Morph);

public sealed record LexEntry(string Strong, string Lemma, string Translit, string Morph, string Gloss, string Definition);

public sealed record Place(int Id, string Name, double Lat, double Lon, string Region, string Description);

public readonly record struct ChapterRef(int Book, int Chapter);

/// <summary>One KJV word with its Strong's numbers; italic marks words the translators supplied.</summary>
public sealed record Token(string Word, string[] Strongs, bool Italic, bool Red);

public sealed record CrossRef(int Start, int End, int Votes, string Text);

public sealed record VocabWord(string Word, int Count, int Verses);

public sealed record Rendering(string English, int Count);

/// <summary>A concordance result, with the KJV words to emphasize.</summary>
public sealed record Hit(Verse Verse, HashSet<string> Words);

public sealed record VersionInfo(int Id, string Code, string Name, string About);

/// <summary>A verse in another version, with the KJV key words it does not have.</summary>
public sealed record AltVerse(int Id, string Text, string[] Dropped, bool Missing)
{
    public bool Changed => Missing || Dropped.Length > 0;
}

public sealed record WebsterSense(string Word, string Pos, string Etymology, int Sense, string Definition);

public sealed record WebsterHit(string Word, string Definition);

public sealed record TimelineItem(int Id, string Kind, string Title, double Start, double End, int Verse, int Place,
    string Note, string Tag, double WrittenStart, double WrittenEnd);

public sealed record Journey(int Id, string Name, string About, string Color, double Start, double End, int Verse);

public sealed record JourneyStop(int Seq, string Name, double Lat, double Lon, int Verse, int Place, string Note);

/// <summary>Verse ids are book * 1,000,000 + chapter * 1000 + verse. Verse 0 stands for the whole chapter.</summary>
public static class Ref
{
    public static int Verse(int book, int chapter, int verse) => book * 1_000_000 + chapter * 1000 + verse;
    public static int Book(int id) => id / 1_000_000;
    public static int Chapter(int id) => id / 1000 % 1000;
    public static int Number(int id) => id % 1000;
    public static ChapterRef ChapterOf(int id) => new(Book(id), Chapter(id));
}

/// <summary>Timeline years: 0 is 1 BC. Prophesied events are stored as years after <see cref="Future"/>.</summary>
public static class Years
{
    public const double Future = 10000;
    public const double Eternity = Future + 1120;

    public static string Label(double y)
    {
        if (y >= Future - 1) return "Future";
        var n = (int)Math.Floor(y + 1e-6);
        return n <= 0 ? $"{1 - n} BC" : $"AD {n}";
    }

    /// <summary>"975–958 BC", "4 BC – AD 30", "AD 57".</summary>
    public static string Span(double start, double end)
    {
        if (start >= Future - 1) return "Future";
        if (end >= Future - 1) return $"{Label(start)} – future";
        var a = (int)Math.Floor(start + 1e-6);
        var b = (int)Math.Floor(end + 1e-6);
        if (b <= a) return Label(start);
        if (b <= 0) return $"{1 - a}–{1 - b} BC";
        if (a > 0) return $"AD {a}–{b}";
        return $"{Label(start)} – {Label(end)}";
    }

    /// <summary>"40 years", "3 months", or "" for a single day.</summary>
    public static string Length(TimelineItem item)
    {
        var y = item.End - item.Start;
        if (item.End >= Eternity - 1) return "for ever";
        if (item.Start < Future - 1 && item.End >= Future - 1) return "";
        if (y >= 1.5) return $"{Math.Round(y)} years";
        if (y >= 0.95) return "1 year";
        return y >= 1.5 / 12 ? $"{Math.Round(y * 12)} months" : "";
    }

    public static string Kind(string kind) => kind switch
    {
        "era" => "Era",
        "event" => "Event",
        "person" => "Lifetime",
        "judah" => "King of Judah",
        "israel" => "King of Israel",
        "united" => "King of all Israel",
        "prophet" => "Prophet",
        "dispensation" => "Dispensation",
        "book" => "Book of the Bible",
        _ => kind,
    };
}
