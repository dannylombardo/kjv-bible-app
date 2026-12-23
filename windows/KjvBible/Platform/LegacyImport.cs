using System.Globalization;

namespace KjvBible.Platform;

/// <summary>Brings the reading settings over from the first desktop version, once.</summary>
public static class LegacyImport
{
    public static void Run()
    {
        var old = Path.Combine(AppFolders.Data, "datastore", "settings.preferences_pb.properties");
        if (File.Exists(Settings.FilePath) || !File.Exists(old)) return;
        try
        {
            var v = Parse(File.ReadLines(old));
            float Number(string key, float fallback) => v.TryGetValue(key, out var s) && float.TryParse(s, CultureInfo.InvariantCulture, out var f) ? f : fallback;
            bool Flag(string key, bool fallback) => v.TryGetValue(key, out var s) ? s == "true" : fallback;
            var s = new Settings();
            s.Font = v.GetValueOrDefault("font", s.Font);
            s.FontSize = Number("font_size", s.FontSize);
            s.LineHeight = Number("line_height", s.LineHeight);
            s.FontWeight = (int)Number("font_weight", s.FontWeight);
            s.LetterSpacing = Number("letter_spacing", s.LetterSpacing);
            s.VerseSpacing = Number("verse_spacing", s.VerseSpacing);
            s.OriginalScale = Number("original_scale", s.OriginalScale);
            s.Justify = Flag("justify", s.Justify);
            s.Paragraphs = v.GetValueOrDefault("layout") == "PARAGRAPH";
            s.VerseNumbers = Flag("verse_numbers", s.VerseNumbers);
            s.DropCap = Flag("drop_cap", s.DropCap);
            s.StrongsNumbers = Flag("show_strongs", s.StrongsNumbers);
            s.Italics = Flag("show_italics", s.Italics);
            s.RedLetters = Flag("red_letters", s.RedLetters);
            s.Transliteration = Flag("show_translit", s.Transliteration);
            s.Theme = v.GetValueOrDefault("theme_mode") switch { "LIGHT" => "light", "DARK" => "dark", _ => "system" };
            s.Page = v.GetValueOrDefault("palette") is { } p && ReadingPalette.All.Any(x => x.Key == p) ? p : s.Page;
            s.LastVerse = Core.Ref.Verse((int)Number("last_book", 43), (int)Number("last_chapter", 1), (int)Number("last_verse", 1));
            s.Save();
        }
        catch (Exception e)
        {
            AppFolders.Log("Import", e);
        }
    }

    /// <summary>Java properties, each value written with a one-letter type prefix ("f:19.0", with ':' escaped).</summary>
    private static Dictionary<string, string> Parse(IEnumerable<string> lines)
    {
        var values = new Dictionary<string, string>();
        foreach (var line in lines)
        {
            var i = line.IndexOf('=');
            if (i <= 0 || line[0] is '#' or '!') continue;
            var value = line[(i + 1)..].Replace("\\", "");
            if (value.Length > 2 && value[1] == ':') values[line[..i]] = value[2..];
        }
        return values;
    }
}
