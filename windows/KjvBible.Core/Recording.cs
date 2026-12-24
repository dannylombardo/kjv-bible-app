using System.Net;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace KjvBible.Core;

/// <summary>A reader of the audio Bible. Each has a whole recording of its own, so only the chosen one is downloaded.</summary>
public sealed record Voice(string Key, string Name, string About)
{
    public static readonly Voice[] All =
        [new("heart", "Heart", "Woman, American"), new("michael", "Michael", "Man, American"), new("george", "George", "Man, British")];

    public static Voice Get(string? key) => All.FirstOrDefault(v => v.Key == key) ?? All[0];
}

/// <summary>One recorded chapter: its file size, how long it plays, and the second each verse starts.</summary>
public sealed record ChapterAudio(ChapterRef Chapter, long Bytes, double Seconds, IReadOnlyList<double> Verses)
{
    public string FileName => $"{Chapter.Book:00}-{Chapter.Chapter:000}.mp3";

    /// <summary>The verse being read; the chapter's announcement counts as verse 1.</summary>
    public int VerseAt(double at)
    {
        var n = 0;
        while (n < Verses.Count && Verses[n] <= at + 0.05) n++;
        return Math.Max(1, n);
    }

    public double StartOf(int verse) => verse > 1 && verse <= Verses.Count ? Verses[verse - 1] : 0;
}

/// <summary>
/// The recorded chapters, made by tools/record_audio.py. A chapter is downloaded the first time it is asked for and kept,
/// so it plays offline afterwards.
/// </summary>
public sealed class AudioLibrary(string folder, string home = AudioLibrary.Home)
{
    public const string Home = "https://github.com/dannylombardo/kjv-bible/releases/download";

    private sealed record Entry(
        [property: JsonPropertyName("bytes")] long Bytes, [property: JsonPropertyName("seconds")] double Seconds, [property: JsonPropertyName("verses")] double[] Verses);

    private sealed record Index([property: JsonPropertyName("chapters")] Dictionary<string, Entry> Chapters);

    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromMinutes(5) };
    private readonly SemaphoreSlim _one = new(1);

    private string Folder(Voice voice) => Directory.CreateDirectory(Path.Combine(folder, voice.Key)).FullName;

    private string Address(Voice voice, string testament, string file) => $"{home}/audio-{voice.Key}-{testament}/{file}";

    /// <summary>The voice's chapters, from the web or else the last copy, and whether the web answered.</summary>
    public async Task<(Dictionary<ChapterRef, ChapterAudio> Chapters, bool Reached)> Chapters(Voice voice)
    {
        var all = new Dictionary<ChapterRef, ChapterAudio>();
        var reached = false;
        foreach (var testament in new[] { "ot", "nt" })
        {
            var file = Path.Combine(Folder(voice), testament + ".json");
            try
            {
                await Download(Address(voice, testament, "index.json"), file);
                reached = true;
            }
            catch (Exception e) when (e is HttpRequestException or IOException or OperationCanceledException) { }
            try
            {
                if (!File.Exists(file)) continue;
                foreach (var (key, c) in JsonSerializer.Deserialize<Index>(await File.ReadAllTextAsync(file))?.Chapters ?? [])
                {
                    var parts = key.Split('-');
                    var chapter = new ChapterRef(int.Parse(parts[0]), int.Parse(parts[1]));
                    all[chapter] = new ChapterAudio(chapter, c.Bytes, c.Seconds, c.Verses);
                }
            }
            catch (JsonException) { }
        }
        return (all, reached);
    }

    /// <summary>The chapter's sound file. Throws HttpRequestException, IOException or OperationCanceledException if it can't be had.</summary>
    public async Task<string> Fetch(Voice voice, ChapterAudio audio)
    {
        // One download at a time: a chapter being fetched ahead may be asked for before it has arrived.
        await _one.WaitAsync();
        try
        {
            var file = Path.Combine(Folder(voice), audio.FileName);
            if (Size(file) == audio.Bytes) return file; // a chapter that was recorded again has a different size
            await Download(Address(voice, audio.Chapter.Book < 40 ? "ot" : "nt", audio.FileName), file);
            if (Size(file) == audio.Bytes) return file;
            File.Delete(file);
            throw new IOException($"{audio.FileName} arrived incomplete");
        }
        finally
        {
            _one.Release();
        }
    }

    private static long Size(string file) => new FileInfo(file) is { Exists: true } f ? f.Length : -1;

    /// <summary>Saves a file, or nothing if the server doesn't have it.</summary>
    private static async Task Download(string url, string file)
    {
        using var response = await Http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead);
        if (response.StatusCode == HttpStatusCode.NotFound) return;
        response.EnsureSuccessStatusCode();
        var part = file + ".part";
        await using (var target = File.Create(part)) await response.Content.CopyToAsync(target);
        File.Move(part, file, overwrite: true);
    }
}
