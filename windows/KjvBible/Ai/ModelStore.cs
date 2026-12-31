using System.Net;
using System.Net.Http.Headers;
using KjvBible.Platform;

namespace KjvBible.Ai;

/// <summary>Something big that is downloaded once: a model for the assistant, or a voice for the audio Bible.</summary>
public abstract record LargeFile(string Key, string Url)
{
    public abstract string File { get; }

    public abstract bool Ready { get; }

    /// <summary>Room it needs on the drive besides the file itself.</summary>
    public virtual long Extra => 0;

    /// <summary>What is left to do with the downloaded file, away from the window's thread.</summary>
    public virtual void Finish() { }
}

/// <summary>A language model the assistant can run, from Hugging Face.</summary>
public sealed record AiModel(string Key, string Name, string Size, string About, string Url) : LargeFile(Key, Url)
{
    public static readonly AiModel[] All =
    [
        new("qwen3-1.7b", "Fast", "1.3 GB", "Qwen3 1.7B. Runs on almost any PC with 8 GB of memory.",
            "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf"),
        new("qwen3.5-4b", "Better answers", "3 GB", "Qwen3.5 4B. Best with a graphics card, or 16 GB of memory.",
            "https://huggingface.co/bartowski/Qwen_Qwen3.5-4B-GGUF/resolve/main/Qwen_Qwen3.5-4B-Q4_K_M.gguf"),
    ];

    public static AiModel? Get(string? key) => All.FirstOrDefault(m => m.Key == key);

    public override string File => Path.Combine(Directory.CreateDirectory(Path.Combine(AppFolders.Local, "models")).FullName, Key + ".gguf");

    public override bool Ready => System.IO.File.Exists(File);
}

/// <summary>Downloads models and voices. A download that stops half way carries on from there the next time.</summary>
public static class ModelStore
{
    public sealed record Progress(long Done, long Total);

    private static readonly HttpClient Http = new() { Timeout = Timeout.InfiniteTimeSpan };
    private static readonly Dictionary<string, CancellationTokenSource> Running = [];

    public static bool IsRunning(LargeFile m) => Running.ContainsKey(m.Key);

    private static readonly Dictionary<string, Progress> Latest = [];

    /// <summary>How far a download is, or null when there is none.</summary>
    public static Progress? ProgressOf(LargeFile m) => IsRunning(m) ? Latest.GetValueOrDefault(m.Key) ?? new(0, 0) : null;

    /// <summary>Raised on the caller's thread as a download moves on, ends or fails.</summary>
    public static event Action<LargeFile, Progress?, string?>? Changed;

    public static async Task Download(LargeFile m)
    {
        if (Running.ContainsKey(m.Key)) return;
        using var stop = new CancellationTokenSource();
        Running[m.Key] = stop;
        string? error = null;
        var progress = new Progress<Progress>(p =>
        {
            if (!Running.ContainsKey(m.Key)) return;
            Latest[m.Key] = p;
            Changed?.Invoke(m, p, null);
        });
        try
        {
            await Task.Run(async () =>
            {
                // It is all here already when only finishing it went wrong the last time.
                if (!File.Exists(m.File)) await Fetch(m, progress, stop.Token);
                m.Finish();
            }, stop.Token);
        }
        catch (OperationCanceledException) { }
        catch (Exception e) when (e is HttpRequestException or IOException or InvalidDataException or UnauthorizedAccessException)
        {
            AppFolders.Log("Download", e);
            error = e is HttpRequestException ? "The download stopped. Check the internet connection and try again; it will carry on where it left off."
                : e is InvalidDataException ? "The file arrived damaged. Try again."
                : $"The file could not be saved: {e.Message}";
        }
        Running.Remove(m.Key);
        Latest.Remove(m.Key);
        Changed?.Invoke(m, null, error);
    }

    private static async Task Fetch(LargeFile m, IProgress<Progress> progress, CancellationToken stop)
    {
        var part = m.File + ".part";
        var have = File.Exists(part) ? new FileInfo(part).Length : 0;
        using var request = new HttpRequestMessage(HttpMethod.Get, m.Url);
        if (have > 0) request.Headers.Range = new RangeHeaderValue(have, null);
        using var response = await Http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, stop);
        if (response.StatusCode == HttpStatusCode.RequestedRangeNotSatisfiable)
        {
            // Nothing is left to fetch, or the file changed on the server.
            if (response.Content.Headers.ContentRange?.Length == have) File.Move(part, m.File, overwrite: true);
            else File.Delete(part);
            if (File.Exists(m.File)) return;
            throw new HttpRequestException("The file changed on the server.");
        }
        response.EnsureSuccessStatusCode();
        var resumed = response.StatusCode == HttpStatusCode.PartialContent;
        if (!resumed) have = 0;
        var total = have + (response.Content.Headers.ContentLength ?? 0);
        if (new DriveInfo(Path.GetPathRoot(part)!).AvailableFreeSpace is var free && free < total - have + m.Extra + 200_000_000)
            throw new IOException($"it needs {(total - have + m.Extra) / 1e9:0.0} GB free on this drive.");
        await using (var source = await response.Content.ReadAsStreamAsync(stop))
        await using (var target = new FileStream(part, resumed ? FileMode.Append : FileMode.Create, FileAccess.Write, FileShare.None, 1 << 20))
        {
            var buffer = new byte[1 << 20];
            var shown = 0L;
            while (await source.ReadAsync(buffer, stop) is > 0 and var n)
            {
                await target.WriteAsync(buffer.AsMemory(0, n), stop);
                have += n;
                if (Environment.TickCount64 - shown < 250) continue;
                shown = Environment.TickCount64;
                progress.Report(new Progress(have, total));
            }
        }
        if (total > 0 && have != total) throw new HttpRequestException("The connection closed early.");
        File.Move(part, m.File, overwrite: true);
    }

    public static void Cancel(LargeFile m)
    {
        if (Running.TryGetValue(m.Key, out var stop)) stop.Cancel();
    }

    public static void Delete(LargeFile m)
    {
        File.Delete(m.File);
        File.Delete(m.File + ".part");
    }
}
