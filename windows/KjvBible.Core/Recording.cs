using System.Formats.Tar;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;

namespace KjvBible.Core;

/// <summary>A reader of the audio Bible. Each is a recording of the whole Bible, downloaded in the app when it is wanted.</summary>
public sealed record Voice(string Key, string Name, string About, int Megabytes)
{
    public static readonly Voice[] All =
        [new("heart", "Heart", "Woman, American", 560), new("michael", "Michael", "Man, American", 630), new("george", "George", "Man, British", 600)];

    /// <summary>Made by tools/release/publish-voices.sh. A new recording needs a new name there and here.</summary>
    public string Url => $"https://github.com/dannylombardo/kjv-bible-app/releases/download/voices/kjv-voice-{Key}-webm.tar";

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

/// <summary>The downloaded voices: one folder of chapters for each.</summary>
public sealed partial class AudioLibrary(string folder)
{
    private sealed record Entry([property: JsonPropertyName("seconds")] double Seconds, [property: JsonPropertyName("verses")] double[] Verses);

    private sealed record Index([property: JsonPropertyName("chapters")] Dictionary<string, Entry> Chapters);

    public string File(Voice voice, ChapterAudio audio) => Path.Combine(folder, voice.Key, audio.FileName);

    public bool Has(Voice voice) => System.IO.File.Exists(Path.Combine(folder, voice.Key, "index.json"));

    /// <summary>Where the voice's file is downloaded to.</summary>
    public string Tar(Voice voice) => Path.Combine(Directory.CreateDirectory(folder).FullName, voice.Key + ".tar");

    [GeneratedRegex(@"^(\d\d-\d{3}\.webm|index\.json)\z")]
    private static partial Regex Name();

    /// <summary>
    /// Turns the downloaded file into a folder of chapters. Their list comes last in it, so a file that was cut short is noticed;
    /// a damaged one is deleted and gives an <see cref="InvalidDataException"/>.
    /// </summary>
    public void Unpack(Voice voice)
    {
        var (tar, target) = (Tar(voice), Path.Combine(folder, voice.Key));
        var part = target + ".unpacking";
        Remove(part);
        Directory.CreateDirectory(part);
        try
        {
            var last = "";
            using (var reader = new TarReader(System.IO.File.OpenRead(tar)))
            {
                while (reader.GetNextEntry() is { } entry)
                {
                    last = entry.Name;
                    if (entry.EntryType is not (TarEntryType.RegularFile or TarEntryType.V7RegularFile) || !Name().IsMatch(last)) throw new InvalidDataException($"Unexpected {last}.");
                    entry.ExtractToFile(Path.Combine(part, last), overwrite: true);
                    if (new FileInfo(Path.Combine(part, last)).Length != entry.Length) throw new InvalidDataException($"{last} is cut short.");
                }
            }
            if (last != "index.json") throw new InvalidDataException("The list of chapters is missing.");
        }
        catch (Exception e) when (e is InvalidDataException or EndOfStreamException)
        {
            Remove(part);
            System.IO.File.Delete(tar);
            throw e as InvalidDataException ?? new InvalidDataException(e.Message, e);
        }
        catch
        {
            Remove(part);
            throw;
        }
        Remove(target);
        Directory.Move(part, target);
        System.IO.File.Delete(tar);
    }

    public void Delete(Voice voice) => Remove(Path.Combine(folder, voice.Key));

    private static void Remove(string path)
    {
        if (Directory.Exists(path)) Directory.Delete(path, recursive: true);
    }

    /// <summary>The voice's chapters, or none when it isn't downloaded.</summary>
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
