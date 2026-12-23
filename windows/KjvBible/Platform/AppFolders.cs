namespace KjvBible.Platform;

/// <summary>Where the app keeps things. Bookmarks and notes stay in the folder the first desktop version used.</summary>
public static class AppFolders
{
    private static string Known(Environment.SpecialFolder folder) =>
        Directory.CreateDirectory(Path.Combine(Environment.GetFolderPath(folder), "KJV Bible")).FullName;

    private static readonly string? TestFolder = Environment.GetEnvironmentVariable("KJV_DATA");

    /// <summary>Roaming: bookmarks, notes, plans and settings.</summary>
    public static string Data { get; } = TestFolder ?? Known(Environment.SpecialFolder.ApplicationData);

    /// <summary>This computer only: downloaded models, map cache, logs.</summary>
    public static string Local { get; } = TestFolder ?? Known(Environment.SpecialFolder.LocalApplicationData);

    public static string UserDatabase => Path.Combine(Data, "databases", "user.db");

    public static string Asset(string name) => Path.Combine(AppContext.BaseDirectory, "Assets", name);

    public static string LogFile => Path.Combine(Local, "log.txt");

    public static void Log(string where, Exception? e)
    {
        try
        {
            if (new FileInfo(LogFile) is { Exists: true, Length: > 1_000_000 }) File.Delete(LogFile);
            File.AppendAllText(LogFile, $"{DateTime.Now:s} {where}: {e}\n");
        }
        catch (IOException) { }
    }
}
