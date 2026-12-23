using System.Text.RegularExpressions;

namespace KjvBible;

/// <summary>Somewhere the main window can go. The back stack is a list of these.</summary>
public abstract record Route
{
    /// <summary>Reads a command line argument: "kjvbible:John 3:16", "read/43003016", "plans", "timeline"...</summary>
    public static Route? Parse(string text)
    {
        text = Uri.UnescapeDataString(Regex.Replace(text, "^kjvbible:/*", "", RegexOptions.IgnoreCase)).Trim().TrimEnd('/');
        if (text.Length == 0) return null;
        var parts = text.Split('/', 2);
        var arg = parts.Length > 1 ? parts[1] : "";
        var number = int.TryParse(arg, out var n) ? n : 0;
        return parts[0].ToLowerInvariant() switch
        {
            "home" => new HomeRoute(),
            "read" => new ReadRoute(number > 0 ? number : App.Settings.LastVerse),
            "search" => new SearchRoute(arg),
            "concordance" => new ConcordanceRoute(arg),
            "strongs" => new StrongsRoute(arg),
            "dictionary" => new DictionaryRoute(arg),
            "compare" => new CompareRoute(number > 0 ? number : App.Settings.LastVerse),
            "defense" => new DefenseRoute(arg.Length > 0 ? arg : null),
            "saved" => new SavedRoute(),
            "notes" => new NotesRoute(),
            "plans" => new PlansRoute(number),
            "timeline" => new TimelineRoute(number),
            "atlas" => new AtlasRoute(Place: number),
            "journeys" => new AtlasRoute(Journey: Math.Max(number, 1)),
            "ask" => new AskRoute(0, arg),
            "settings" => new SettingsRoute(),
            _ => App.Bible.ParseReference(text) is { } id ? new ReadRoute(id) : new SearchRoute(text),
        };
    }
}

public sealed record HomeRoute : Route;
public sealed record ReadRoute(int VerseId, bool NewTab = false) : Route;
public sealed record SearchRoute(string Query = "") : Route;
public sealed record ConcordanceRoute(string Word = "") : Route;
public sealed record StrongsRoute(string Strong = "") : Route;
public sealed record DictionaryRoute(string Word = "") : Route;
public sealed record CompareRoute(int VerseId) : Route;
public sealed record DefenseRoute(string? Topic = null, string? ChangedWord = null) : Route;
public sealed record SavedRoute : Route;
public sealed record NotesRoute(long Note = 0, int VerseId = 0, int VerseEnd = 0) : Route;
public sealed record PlansRoute(long Plan = 0) : Route;
public sealed record TimelineRoute(int Item = 0) : Route;
public sealed record AtlasRoute(int VerseId = 0, int Place = 0, int Journey = 0) : Route;
public sealed record AskRoute(int VerseId = 0, string Question = "") : Route;
public sealed record SettingsRoute : Route;
