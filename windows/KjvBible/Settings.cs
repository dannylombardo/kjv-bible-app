using System.Text.Json;
using KjvBible.Platform;
using Microsoft.UI.Xaml;
using Windows.UI;

namespace KjvBible;

/// <summary>Reading and app settings, kept as JSON next to the user database.</summary>
public sealed class Settings
{
    public string Theme { get; set; } = "system";
    /// <summary>The reading page's colors; "windows" follows the window and the accent color.</summary>
    public string Page { get; set; } = "windows";
    public string Font { get; set; } = "literata";
    public float FontSize { get; set; } = 19;
    public int FontWeight { get; set; } = 400;
    public float LineHeight { get; set; } = 1.6f;
    public float LetterSpacing { get; set; }
    public float VerseSpacing { get; set; } = 6;
    public float ColumnWidth { get; set; } = 720;
    public bool Justify { get; set; }
    public bool Paragraphs { get; set; }
    public bool VerseNumbers { get; set; } = true;
    public bool DropCap { get; set; } = true;
    public bool StrongsNumbers { get; set; }
    public bool Italics { get; set; } = true;
    public bool RedLetters { get; set; } = true;
    public bool WordCards { get; set; } = true;
    public bool Transliteration { get; set; } = true;
    public float OriginalScale { get; set; } = 1.25f;
    public bool StudyPane { get; set; } = true;
    public double StudyPaneWidth { get; set; } = 380;
    public int LastVerse { get; set; } = 43001001;
    public List<int> Tabs { get; set; } = [];
    public int ActiveTab { get; set; }
    public List<int> Recent { get; set; } = [];
    public string AudioVoice { get; set; } = "heart";
    public double AudioSpeed { get; set; } = 1;
    public int CompareVersion { get; set; } = 1;
    public string? Model { get; set; }
    public int[]? WindowBounds { get; set; }
    public bool Maximized { get; set; }

    /// <summary>Raised after a setting that changes how things look.</summary>
    public event Action? Changed;

    public static string FilePath => Path.Combine(AppFolders.Data, "settings.json");
    private static readonly JsonSerializerOptions Json = new() { WriteIndented = true };

    public static Settings Load()
    {
        try
        {
            if (File.Exists(FilePath)) return JsonSerializer.Deserialize<Settings>(File.ReadAllText(FilePath)) ?? new Settings();
        }
        catch (Exception e) when (e is JsonException or IOException)
        {
            AppFolders.Log("Settings", e);
        }
        return new Settings();
    }

    public void Save()
    {
        try
        {
            var temp = FilePath + ".tmp";
            File.WriteAllText(temp, JsonSerializer.Serialize(this, Json));
            File.Move(temp, FilePath, overwrite: true);
        }
        catch (IOException e)
        {
            AppFolders.Log("Settings", e);
        }
    }

    public void Update(Action<Settings> change)
    {
        change(this);
        Save();
        Changed?.Invoke();
    }

    public void ResetReading() => Update(s =>
    {
        var d = new Settings();
        (s.Page, s.Font, s.FontSize, s.FontWeight, s.LineHeight, s.LetterSpacing) = (d.Page, d.Font, d.FontSize, d.FontWeight, d.LineHeight, d.LetterSpacing);
        (s.VerseSpacing, s.ColumnWidth, s.Justify, s.Paragraphs, s.VerseNumbers) = (d.VerseSpacing, d.ColumnWidth, d.Justify, d.Paragraphs, d.VerseNumbers);
        (s.DropCap, s.StrongsNumbers, s.Italics, s.RedLetters, s.WordCards) = (d.DropCap, d.StrongsNumbers, d.Italics, d.RedLetters, d.WordCards);
    });

    public ElementTheme ElementTheme => Theme switch { "light" => ElementTheme.Light, "dark" => ElementTheme.Dark, _ => ElementTheme.Default };
}

public sealed record ReadingFont(string Key, string Name, string About, string Source)
{
    public static readonly ReadingFont[] All =
    [
        new("fell", "IM Fell English", "Old English printing, 1600s", "fell.ttf#IM FELL English"),
        new("texturina", "Texturina", "Blackletter, like the 1611 KJV", "texturina.ttf#Texturina"),
        new("literata", "Literata", "Designed for long reading", "literata.ttf#Literata"),
        new("lora", "Lora", "Warm, calligraphic serif", "lora.ttf#Lora"),
        new("garamond", "EB Garamond", "Classic book typeface", "eb_garamond.ttf#EB Garamond"),
        new("crimson", "Crimson Pro", "Elegant old-style serif", "crimson_pro.ttf#Crimson Pro"),
        new("inter", "Inter", "Clean modern sans", "inter.ttf#Inter"),
        new("nunito", "Nunito", "Soft, rounded sans", "nunito.ttf#Nunito"),
        new("atkinson", "Atkinson Hyperlegible", "Maximum legibility", "atkinson_regular.ttf#Atkinson Hyperlegible"),
        new("sans", "Segoe UI", "The Windows typeface", "Segoe UI Variable Text, Segoe UI"),
        new("serif", "Georgia", "Screen serif", "Georgia"),
        new("sitka", "Sitka", "Tuned for reading on screens", "Sitka Text"),
        new("mono", "Cascadia Mono", "Typewriter style", "Cascadia Mono, Consolas"),
        new("cursive", "Segoe Print", "Handwritten feel", "Segoe Print"),
    ];

    public static ReadingFont Get(string key) => All.FirstOrDefault(f => f.Key == key) ?? All[2];

    public Microsoft.UI.Xaml.Media.FontFamily Family => new(Source.Contains(".ttf") ? "ms-appx:///Assets/Fonts/" + Source : Source);
}

/// <summary>Colors of the reading page, in light and dark.</summary>
public sealed record ReadingPalette(string Key, string Name, uint Accent, uint Paper, uint Ink, uint DarkAccent, uint DarkPaper, uint DarkInk)
{
    public static readonly ReadingPalette[] All =
    [
        new("windows", "Windows", 0, 0, 0, 0, 0, 0),
        new("parchment", "Parchment", 0x8A5A1F, 0xFBF5EC, 0x2B2118, 0xE3B66F, 0x17130F, 0xEDE1CF),
        new("sepia", "Sepia", 0x7B4B2A, 0xF4E9D8, 0x3B2A1E, 0xE0A981, 0x1E1813, 0xE6D6C1),
        new("paper", "Paper", 0x3F51B5, 0xFFFFFF, 0x1B1B1F, 0xB9C3FF, 0x121316, 0xE4E1E6),
        new("ocean", "Ocean", 0x006A80, 0xF4FBFD, 0x151D20, 0x7DD3EE, 0x0E1517, 0xDDE4E6),
        new("forest", "Forest", 0x2E6B3A, 0xF6FBF2, 0x181D17, 0x95D69A, 0x101510, 0xDFE4DA),
        new("royal", "Royal", 0x6343A8, 0xFDF8FF, 0x1D1B20, 0xD0BCFF, 0x141218, 0xE6E0E9),
        new("rose", "Rose", 0x9C4057, 0xFFF8F7, 0x22191B, 0xFFB1C2, 0x191113, 0xF0DEE1),
        new("gold", "Gold", 0x8B6B00, 0xFFF9EE, 0x1F1B13, 0xF0C14B, 0x16130B, 0xEAE1D4),
        new("slate", "Slate", 0x455A64, 0xF7F9FA, 0x191C1E, 0xB0C8D4, 0x111416, 0xE0E3E5),
        new("midnight", "Midnight", 0x2E5AAC, 0xF9F9FF, 0x191C20, 0xADC6FF, 0x0B1020, 0xDCE2F7),
        new("black", "Black", 0x8A5A1F, 0xFFFFFF, 0x000000, 0xE3B66F, 0x000000, 0xE8E8E8),
    ];

    public static ReadingPalette Get(string key) => All.FirstOrDefault(p => p.Key == key) ?? All[0];

    public static Color Rgb(uint c, byte alpha = 255) => Color.FromArgb(alpha, (byte)(c >> 16), (byte)(c >> 8), (byte)c);
}

public static class HighlightColors
{
    public static readonly (string Name, uint Rgb)[] All =
        [("Yellow", 0xFFE066), ("Green", 0x9BE59B), ("Blue", 0x8EC9FF), ("Pink", 0xFFA8C5), ("Orange", 0xFFC078), ("Purple", 0xC9B3FF)];

    public static Color Get(int index, byte alpha = 255) => ReadingPalette.Rgb(All[Math.Clamp(index, 0, All.Length - 1)].Rgb, alpha);
}
