using System.Net;
using System.Net.Http.Headers;

namespace KjvBible.Core;

/// <summary>Fetches a large file. When the connection drops it waits a little and carries on from where it was, and a download
/// that was given up on does the same the next time it is started.</summary>
public static class Transfer
{
    private static readonly TimeSpan[] Waits = [.. new[] { 1, 2, 5, 10, 20, 30 }.Select(s => TimeSpan.FromSeconds(s))];

    /// <summary>A connection that says nothing for this long is taken for lost.</summary>
    private static readonly TimeSpan Silence = TimeSpan.FromSeconds(60);

    /// <param name="extra">Room needed on the drive besides the file itself.</param>
    /// <param name="progress">Given what has arrived and the whole size.</param>
    /// <param name="waits">How long to wait before each new try; for the tests.</param>
    public static async Task Fetch(HttpClient http, string url, string target, long extra, Action<long, long> progress, CancellationToken stop, TimeSpan[]? waits = null)
    {
        waits ??= Waits;
        var part = target + ".part";
        for (var failed = 0; ; failed++)
        {
            var before = Length(part);
            try
            {
                await Piece(http, url, target, part, extra, progress, stop);
                return;
            }
            catch (HttpRequestException e) when (Passing(e))
            {
                // Only tries that bring nothing count, so a poor connection still gets there in the end.
                if (Length(part) > before) failed = 0;
                if (failed >= waits.Length) throw;
            }
            await Task.Delay(waits[failed], stop);
        }
    }

    private static long Length(string file) => File.Exists(file) ? new FileInfo(file).Length : 0;

    /// <summary>Whether trying again may help: not when the server says the file isn't there.</summary>
    private static bool Passing(HttpRequestException e) =>
        e.StatusCode is not { } code || (int)code >= 500 || code is HttpStatusCode.RequestTimeout or HttpStatusCode.TooManyRequests;

    private static async Task Piece(HttpClient http, string url, string target, string part, long extra, Action<long, long> progress, CancellationToken stop)
    {
        using var quiet = CancellationTokenSource.CreateLinkedTokenSource(stop);

        // What goes wrong on the line comes as several kinds of exception, and must not be mistaken for trouble with the drive.
        async Task<T> Line<T>(Func<CancellationToken, Task<T>> work)
        {
            quiet.CancelAfter(Silence);
            try { return await work(quiet.Token); }
            catch (IOException e) { throw new HttpRequestException("The connection was lost.", e); }
            catch (OperationCanceledException e) when (!stop.IsCancellationRequested) { throw new HttpRequestException("The connection went quiet.", e); }
        }

        var have = Length(part);
        using var request = new HttpRequestMessage(HttpMethod.Get, url);
        if (have > 0) request.Headers.Range = new RangeHeaderValue(have, null);
        using var response = await Line(t => http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, t));
        if (response.StatusCode == HttpStatusCode.RequestedRangeNotSatisfiable)
        {
            // Nothing is left to fetch, or the file changed on the server.
            if (response.Content.Headers.ContentRange?.Length == have)
            {
                File.Move(part, target, overwrite: true);
                return;
            }
            File.Delete(part);
            throw new HttpRequestException("The file changed on the server.");
        }
        response.EnsureSuccessStatusCode();
        var resumed = response.StatusCode == HttpStatusCode.PartialContent;
        if (!resumed) have = 0;
        var total = have + (response.Content.Headers.ContentLength ?? 0);
        if (new DriveInfo(Path.GetPathRoot(Path.GetFullPath(part))!).AvailableFreeSpace is var free && free < total - have + extra + 200_000_000)
            throw new IOException($"it needs {(total - have + extra) / 1e9:0.0} GB free on this drive.");
        await using (var source = await Line(t => response.Content.ReadAsStreamAsync(t)))
        await using (var file = new FileStream(part, resumed ? FileMode.Append : FileMode.Create, FileAccess.Write, FileShare.None, 1 << 20))
        {
            var buffer = new byte[1 << 20];
            var shown = 0L;
            while (await Line(t => source.ReadAsync(buffer, t).AsTask()) is > 0 and var n)
            {
                await file.WriteAsync(buffer.AsMemory(0, n), stop);
                have += n;
                if (Environment.TickCount64 - shown < 250) continue;
                shown = Environment.TickCount64;
                progress(have, total);
            }
        }
        if (total > 0 && have != total) throw new HttpRequestException("The connection closed early.");
        File.Move(part, target, overwrite: true);
    }
}
