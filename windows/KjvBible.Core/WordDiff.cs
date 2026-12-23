using System.Text.RegularExpressions;

namespace KjvBible.Core;

/// <summary>A stretch of text that is, or isn't, marked as different.</summary>
public readonly record struct DiffSpan(string Text, bool Marked);

/// <summary>Word-by-word comparison of two versions of a verse.</summary>
public static partial class WordDiff
{
    [GeneratedRegex("[A-Za-z0-9’']+")]
    private static partial Regex WordRegex();

    private static string Normalize(string w)
    {
        var s = new string(w.ToLowerInvariant().Where(char.IsLetterOrDigit).ToArray());
        return s switch { "ghost" => "spirit", "jehovah" => "lord", _ => s };
    }

    /// <summary>For each word of a, whether it also appears, in order, in b (longest common subsequence).</summary>
    private static bool[] Matched(string[] a, string[] b)
    {
        var length = new int[a.Length + 1, b.Length + 1];
        for (var i = a.Length - 1; i >= 0; i--)
            for (var j = b.Length - 1; j >= 0; j--)
                length[i, j] = a[i] == b[j] ? length[i + 1, j + 1] + 1 : Math.Max(length[i + 1, j], length[i, j + 1]);
        var matched = new bool[a.Length];
        for (int i = 0, j = 0; i < a.Length && j < b.Length;)
        {
            if (a[i] == b[j]) { matched[i] = true; i++; j++; }
            else if (length[i + 1, j] >= length[i, j + 1]) i++;
            else j++;
        }
        return matched;
    }

    /// <summary>
    /// Marks the words of text that are missing from other. With onlyKeys, only those key words are marked
    /// (for modern-English versions, where every "thee" would otherwise differ).
    /// </summary>
    public static List<DiffSpan> Compare(string text, string other, IReadOnlyCollection<string>? onlyKeys = null)
    {
        var words = WordRegex().Matches(text);
        var keys = words.Select(m => Normalize(m.Value)).ToArray();
        var matched = Matched(keys, WordRegex().Matches(other).Select(m => Normalize(m.Value)).ToArray());
        var spans = new List<DiffSpan>();
        var last = 0;
        for (var i = 0; i < words.Count; i++)
        {
            var wanted = onlyKeys == null || onlyKeys.Contains(keys[i]) || (keys[i] == "sin" && onlyKeys.Contains("sins"));
            if (matched[i] || !wanted) continue;
            if (words[i].Index > last) spans.Add(new DiffSpan(text[last..words[i].Index], false));
            spans.Add(new DiffSpan(words[i].Value, true));
            last = words[i].Index + words[i].Length;
        }
        if (last < text.Length) spans.Add(new DiffSpan(text[last..], false));
        return spans;
    }
}
