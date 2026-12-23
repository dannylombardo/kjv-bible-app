using Microsoft.Data.Sqlite;

namespace KjvBible.Core;

/// <summary>
/// Bookmarks, highlights, notes and reading plans. The tables are the same as in the phone app and the first
/// desktop version, so an existing user.db keeps working.
/// </summary>
public sealed class UserStore
{
    private readonly SqliteConnection _db;
    private readonly Lock _lock = new();

    /// <summary>Verse id to the time it was bookmarked. A verse number of 0 bookmarks the whole chapter.</summary>
    public Dictionary<int, long> Bookmarks { get; } = [];
    /// <summary>Verse id to highlight color index and time.</summary>
    public Dictionary<int, (int Color, long Created)> Highlights { get; } = [];
    public List<Note> Notes { get; } = [];
    public List<ReadingPlan> Plans { get; } = [];

    /// <summary>Raised on the calling thread after any change.</summary>
    public event Action? Changed;

    public UserStore(string path)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        _db = new SqliteConnection(new SqliteConnectionStringBuilder { DataSource = path, Pooling = false }.ToString());
        _db.Open();
        Migrate();
        Load();
    }

    private void Migrate()
    {
        Exec("PRAGMA journal_mode=WAL");
        Exec("CREATE TABLE IF NOT EXISTS bookmarks(verse_id INTEGER PRIMARY KEY, created INTEGER NOT NULL)");
        Exec("CREATE TABLE IF NOT EXISTS highlights(verse_id INTEGER PRIMARY KEY, color INTEGER NOT NULL, created INTEGER NOT NULL)");
        Exec("CREATE TABLE IF NOT EXISTS notes(id INTEGER PRIMARY KEY AUTOINCREMENT, verse_id INTEGER NOT NULL DEFAULT 0, " +
            "verse_end INTEGER NOT NULL DEFAULT 0, title TEXT NOT NULL DEFAULT '', body TEXT NOT NULL DEFAULT '', " +
            "created INTEGER NOT NULL, updated INTEGER NOT NULL)");
        Exec("CREATE TABLE IF NOT EXISTS plans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, about TEXT NOT NULL DEFAULT '', " +
            "start INTEGER NOT NULL, days TEXT NOT NULL, created INTEGER NOT NULL)");
        Exec("CREATE TABLE IF NOT EXISTS plan_done(plan_id INTEGER NOT NULL, day INTEGER NOT NULL, PRIMARY KEY(plan_id, day))");
        Exec("PRAGMA user_version=2");
    }

    private void Load()
    {
        foreach (var (id, t) in Rows("SELECT verse_id,created FROM bookmarks", r => (r.GetInt32(0), r.GetInt64(1)))) Bookmarks[id] = t;
        foreach (var (id, c, t) in Rows("SELECT verse_id,color,created FROM highlights", r => (r.GetInt32(0), r.GetInt32(1), r.GetInt64(2))))
            Highlights[id] = (c, t);
        Notes.AddRange(Rows("SELECT id,verse_id,verse_end,title,body,created,updated FROM notes ORDER BY updated DESC",
            r => new Note(r.GetInt64(0), r.GetInt32(1), r.GetInt32(2), r.GetString(3), r.GetString(4), r.GetInt64(5), r.GetInt64(6))));
        var done = Rows("SELECT plan_id,day FROM plan_done", r => (Plan: r.GetInt64(0), Day: r.GetInt32(1))).ToLookup(d => d.Plan, d => d.Day);
        Plans.AddRange(Rows("SELECT id,name,about,start,days FROM plans ORDER BY created", r => new ReadingPlan(
            r.GetInt64(0), r.GetString(1), r.GetString(2), FromEpochDay(r.GetInt64(3)), PlanCodec.Decode(r.GetString(4)), done[r.GetInt64(0)].ToHashSet())));
    }

    // ------------------------------------------------------------ Bookmarks and highlights

    /// <summary>Bookmarks the verses, or removes the bookmarks if every one already has one.</summary>
    public void ToggleBookmarks(IReadOnlyCollection<int> ids)
    {
        var now = Now();
        var remove = ids.All(Bookmarks.ContainsKey);
        Transaction(() =>
        {
            foreach (var id in ids)
            {
                if (remove)
                {
                    Bookmarks.Remove(id);
                    Exec("DELETE FROM bookmarks WHERE verse_id=$0", id);
                }
                else if (Bookmarks.TryAdd(id, now))
                {
                    Exec("INSERT OR REPLACE INTO bookmarks(verse_id,created) VALUES($0,$1)", id, now);
                }
            }
        });
    }

    /// <summary>Highlights the verses; a null color removes the highlight.</summary>
    public void SetHighlight(IReadOnlyCollection<int> ids, int? color)
    {
        var now = Now();
        Transaction(() =>
        {
            foreach (var id in ids)
            {
                if (color is { } c)
                {
                    Highlights[id] = (c, now);
                    Exec("INSERT OR REPLACE INTO highlights(verse_id,color,created) VALUES($0,$1,$2)", id, c, now);
                }
                else
                {
                    Highlights.Remove(id);
                    Exec("DELETE FROM highlights WHERE verse_id=$0", id);
                }
            }
        });
    }

    // ------------------------------------------------------------ Notes

    public long NewNoteId() => Math.Max(Now(), Notes.Count == 0 ? 0 : Notes.Max(n => n.Id) + 1);

    /// <summary>Creates or updates a note. An empty note is deleted.</summary>
    public void SaveNote(long id, int verseId, int verseEnd, string title, string body)
    {
        title = title.Trim();
        body = body.TrimEnd();
        var old = Notes.FirstOrDefault(n => n.Id == id);
        if (title.Length == 0 && body.Length == 0)
        {
            if (old != null) DeleteNote(id);
            return;
        }
        if (old != null && old.Title == title && old.Body == body) return;
        var note = new Note(id, verseId, verseEnd, title, body, old?.Created ?? Now(), Now());
        Transaction(() =>
        {
            Exec("INSERT OR REPLACE INTO notes(id,verse_id,verse_end,title,body,created,updated) VALUES($0,$1,$2,$3,$4,$5,$6)",
                note.Id, note.VerseId, note.VerseEnd, note.Title, note.Body, note.Created, note.Updated);
            Notes.RemoveAll(n => n.Id == id);
            Notes.Insert(0, note);
        });
    }

    public void DeleteNote(long id) => Transaction(() =>
    {
        Notes.RemoveAll(n => n.Id == id);
        Exec("DELETE FROM notes WHERE id=$0", id);
    });

    /// <summary>The most recent note covering each verse.</summary>
    public Dictionary<int, long> NotesByVerse()
    {
        var map = new Dictionary<int, long>();
        foreach (var n in Notes.Where(n => n.VerseId > 0))
            for (var v = n.VerseId; v <= Math.Max(n.VerseId, n.VerseEnd) && v - n.VerseId < 200; v++) map.TryAdd(v, n.Id);
        return map;
    }

    // ------------------------------------------------------------ Reading plans

    public ReadingPlan AddPlan(string name, string about, DateOnly start, List<List<ChapterRef>> days)
    {
        ReadingPlan plan = null!;
        Transaction(() =>
        {
            Exec("INSERT INTO plans(name,about,start,days,created) VALUES($0,$1,$2,$3,$4)", name, about, ToEpochDay(start), PlanCodec.Encode(days), Now());
            var id = Rows("SELECT last_insert_rowid()", r => r.GetInt64(0))[0];
            plan = new ReadingPlan(id, name, about, start, days, []);
            Plans.Add(plan);
        });
        return plan;
    }

    public void DeletePlan(long id) => Transaction(() =>
    {
        Plans.RemoveAll(p => p.Id == id);
        Exec("DELETE FROM plans WHERE id=$0", id);
        Exec("DELETE FROM plan_done WHERE plan_id=$0", id);
    });

    public void SetDayDone(long planId, int day, bool done)
    {
        if (Plans.FirstOrDefault(p => p.Id == planId) is not { } plan) return;
        Transaction(() =>
        {
            if (done)
            {
                plan.Done.Add(day);
                Exec("INSERT OR IGNORE INTO plan_done(plan_id,day) VALUES($0,$1)", planId, day);
            }
            else
            {
                plan.Done.Remove(day);
                Exec("DELETE FROM plan_done WHERE plan_id=$0 AND day=$1", planId, day);
            }
        });
    }

    /// <summary>Moves the schedule so that the first unread day is today.</summary>
    public void CatchUp(long planId, DateOnly today)
    {
        var i = Plans.FindIndex(p => p.Id == planId);
        if (i < 0) return;
        var start = today.AddDays(-Plans[i].NextDay);
        Transaction(() =>
        {
            Plans[i] = Plans[i] with { Start = start };
            Exec("UPDATE plans SET start=$0 WHERE id=$1", ToEpochDay(start), planId);
        });
    }

    // ------------------------------------------------------------ Plumbing

    private static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
    private static readonly int Epoch = new DateOnly(1970, 1, 1).DayNumber;
    private static long ToEpochDay(DateOnly d) => d.DayNumber - Epoch;
    private static DateOnly FromEpochDay(long d) => DateOnly.FromDayNumber((int)d + Epoch);

    private void Transaction(Action work)
    {
        lock (_lock)
        {
            Exec("BEGIN IMMEDIATE");
            try
            {
                work();
                Exec("COMMIT");
            }
            catch
            {
                Exec("ROLLBACK");
                throw;
            }
        }
        Changed?.Invoke();
    }

    private SqliteCommand Command(string sql, object[] args)
    {
        var cmd = _db.CreateCommand();
        cmd.CommandText = sql;
        for (var i = 0; i < args.Length; i++) cmd.Parameters.AddWithValue("$" + i, args[i]);
        return cmd;
    }

    private void Exec(string sql, params object[] args)
    {
        using var cmd = Command(sql, args);
        cmd.ExecuteNonQuery();
    }

    private List<T> Rows<T>(string sql, Func<SqliteDataReader, T> map)
    {
        using var cmd = Command(sql, []);
        using var r = cmd.ExecuteReader();
        var rows = new List<T>();
        while (r.Read()) rows.Add(map(r));
        return rows;
    }
}
