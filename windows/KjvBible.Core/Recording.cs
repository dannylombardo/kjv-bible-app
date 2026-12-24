using System.Text.Json;
using System.Text.Json.Serialization;

namespace KjvBible.Core;

/// <summary>A reader of the audio Bible. The app comes with a whole recording by each.</summary>
public sealed record Voice(string Key, string Name, string About)
{
    public static readonly Voice[] All =
        [new("heart", "Heart", "Woman, American"), new("michael", "Michael", "Man, American"), new("george", "George", "Man, British")];

    public static Voice Get(string? key) => All.FirstOrDefault(v => v.Key == key) ?? All[0];
}

/// <summary>One recorded chapter: how long it plays, and the second each verse starts.</summary>
public sealed record ChapterAudio(ChapterRef Chapter, double Seconds, IReadOnlyList<double> Verses)
{
    public string FileName => $"{Chapter.Book:00}-{Chapter.Chapter:000}.webm";

    /// <summary>The verse being read; the chapter's announcement counts as verse 1.</summary>
    public int VerseAt(double at)
    {
        var n = 0;
        while (n < Verses.Count && Verses[n] <= at + 0.05) n++;
        return Math.Max(1, n);
    }

    public double StartOf(int verse) => verse > 1 && verse <= Verses.Count ? Verses[verse - 1] : 0;
}

/// <summary>The recorded chapters that come with the app: one folder per voice, made by tools/pack_audio.py.</summary>
public sealed class AudioLibrary(string folder)
{
    private sealed record Entry([property: JsonPropertyName("seconds")] double Seconds, [property: JsonPropertyName("verses")] double[] Verses);

    private sealed record Index([property: JsonPropertyName("chapters")] Dictionary<string, Entry> Chapters);

    public string File(Voice voice, ChapterAudio audio) => Path.Combine(folder, voice.Key, audio.FileName);

    /// <summary>The voice's chapters, or none when the app was built without them.</summary>
    public Dictionary<ChapterRef, ChapterAudio> Chapters(Voice voice)
    {
        var all = new Dictionary<ChapterRef, ChapterAudio>();
        var file = Path.Combine(folder, voice.Key, "index.json");
        if (!System.IO.File.Exists(file)) return all;
        foreach (var (key, c) in JsonSerializer.Deserialize<Index>(System.IO.File.ReadAllText(file))?.Chapters ?? [])
        {
            var parts = key.Split('-');
            var chapter = new ChapterRef(int.Parse(parts[0]), int.Parse(parts[1]));
            all[chapter] = new ChapterAudio(chapter, c.Seconds, c.Verses);
        }
        return all;
    }
}
