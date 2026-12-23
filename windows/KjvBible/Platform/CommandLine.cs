using System.Runtime.InteropServices;

namespace KjvBible.Platform;

public static partial class CommandLine
{
    [LibraryImport("shell32.dll", StringMarshalling = StringMarshalling.Utf16, SetLastError = true)]
    private static partial nint CommandLineToArgvW(string commandLine, out int count);

    [LibraryImport("kernel32.dll")]
    private static partial nint LocalFree(nint memory);

    /// <summary>Splits a command line the way Windows does.</summary>
    public static string[] Split(string commandLine)
    {
        if (string.IsNullOrWhiteSpace(commandLine)) return [];
        var memory = CommandLineToArgvW(commandLine, out var count);
        if (memory == 0) return [];
        try
        {
            return Enumerable.Range(0, count).Select(i => Marshal.PtrToStringUni(Marshal.ReadIntPtr(memory, i * nint.Size)) ?? "").ToArray();
        }
        finally
        {
            LocalFree(memory);
        }
    }
}
