using KjvBible.Ai;
using KjvBible.Core;
using KjvBible.Platform;
using Microsoft.UI.Dispatching;
using Windows.Media.Core;
using Windows.Media.Playback;

namespace KjvBible.Reader;

/// <summary>A voice as it is downloaded. It is unpacked into a folder of chapters.</summary>
public sealed record VoiceFile(Voice Voice, AudioLibrary Library) : LargeFile("voice-" + Voice.Key, Voice.Url)
{
    public override string File => Library.Tar(Voice);

    public override bool Ready => Library.Has(Voice);

    public override long Extra => Voice.Megabytes * 1_000_000L;

    public override void Finish() => Library.Unpack(Voice);
}

public enum Reading { Off, Loading, Playing, Paused, Failed }

/// <summary>
/// Reads chapters aloud. There is one for the whole app, used on the window's thread. Windows shows it with its other
/// media controls, so keyboard keys and headphones work too.
/// </summary>
public sealed class Narrator
{
    public const double Slowest = 0.5, Fastest = 2;

    private readonly AudioLibrary _library = new(Environment.GetEnvironmentVariable("KJV_VOICES") ?? Path.Combine(AppFolders.Local, "voices"));
    private readonly DispatcherQueue _queue = DispatcherQueue.GetForCurrentThread();
    private readonly DispatcherQueueTimer _timer;
    private MediaPlayer? _player;
    private Dictionary<ChapterRef, ChapterAudio>? _chapters;
    private ChapterAudio? _current;
    /// <summary>Where to begin once the file is open, or null after that.</summary>
    private double? _startAt;
    /// <summary>Answers to an earlier question are dropped.</summary>
    private int _ask;

    public Reading State { get; private set; }
    public ChapterRef Chapter { get; private set; }
    public int Verse { get; private set; }
    public double At { get; private set; }
    public double Length { get; private set; }
    public string Problem { get; private set; } = "";

    /// <summary>The chosen voice, or another one if only that is downloaded.</summary>
    public Voice Voice => Voice.Get(App.Settings.AudioVoice) is var v && _library.Has(v) ? v : Voice.All.FirstOrDefault(_library.Has) ?? v;

    /// <summary>The voices, downloaded or not.</summary>
    public VoiceFile[] Voices { get; }

    public double Speed => Tidy(App.Settings.AudioSpeed);

    /// <summary>Raised when anything above is different.</summary>
    public event Action? Changed;

    /// <summary>Raised when there is no voice to read with, to show the ones that can be downloaded.</summary>
    public event Action? Choose;

    public Narrator()
    {
        Voices = Voice.All.Select(v => new VoiceFile(v, _library)).ToArray();
        ModelStore.Changed += (file, progress, _) =>
        {
            // The bar only said that a voice was needed.
            if (file is VoiceFile { Ready: true } && progress == null && State == Reading.Failed && _chapters == null) Stop();
        };
        _timer = _queue.CreateTimer();
        _timer.Interval = TimeSpan.FromMilliseconds(200);
        _timer.Tick += (_, _) => Follow();
    }

    public bool IsAt(ChapterRef chapter) => State != Reading.Off && Chapter == chapter;

    private static double Tidy(double speed) => Math.Round(Math.Clamp(speed, Slowest, Fastest), 1);

    // ------------------------------------------------------------ What the reader asks for

    /// <summary>Reads a chapter aloud, from a verse if one is given.</summary>
    public void Play(ChapterRef chapter, int verse = 0, bool paused = false)
    {
        if (_current != null && Chapter == chapter)
        {
            if (verse > 0) Seek(_current.StartOf(verse));
            Run(true);
            return;
        }
        Halt();
        (State, Chapter, Verse, At, Length, Problem) = (Reading.Loading, chapter, 0, 0, 0, "");
        var voice = Voice;
        if (!_library.Has(voice))
        {
            _chapters = null;
            Fail("Download a voice to hear the Bible read aloud.");
            Choose?.Invoke();
            return;
        }
        // Settles on this voice, so that another one arriving meanwhile doesn't take over.
        if (App.Settings.AudioVoice != voice.Key)
        {
            App.Settings.AudioVoice = voice.Key;
            App.Settings.Save();
        }
        Changed?.Invoke();
        Ui.Run(() => Begin(chapter, verse, paused, _ask));
    }

    private async Task Begin(ChapterRef chapter, int verse, bool paused, int ask)
    {
        var voice = Voice;
        var chapters = _chapters ?? await Task.Run(() => _library.Chapters(voice));
        if (ask != _ask) return;
        _chapters = chapters;
        if (!chapters.TryGetValue(chapter, out var audio))
        {
            Fail($"{voice.Name} hasn't recorded {App.Bible.Label(chapter)} yet.");
            return;
        }

        _current = audio;
        var at = audio.StartOf(verse);
        _startAt = at;
        (State, Verse, At, Length) = (paused ? Reading.Paused : Reading.Playing, audio.VerseAt(at), at, audio.Seconds);
        var item = new MediaPlaybackItem(MediaSource.CreateFromUri(new Uri(_library.File(voice, audio))));
        var shown = item.GetDisplayProperties();
        shown.Type = Windows.Media.MediaPlaybackType.Music;
        shown.MusicProperties.Title = App.Bible.Label(chapter);
        shown.MusicProperties.Artist = "King James Bible";
        item.ApplyDisplayProperties(shown);
        Player().Source = item;
        _timer.Start();
        Changed?.Invoke();
    }

    public void Toggle()
    {
        switch (State)
        {
            case Reading.Playing: Run(false); break;
            case Reading.Paused: Run(true); break;
            case Reading.Failed: Play(Chapter); break;
            case Reading.Loading: Stop(); break;
        }
    }

    public void Stop()
    {
        Halt();
        State = Reading.Off;
        Changed?.Invoke();
    }

    public void Seek(double at)
    {
        if (_current == null) return;
        At = Math.Clamp(at, 0, Math.Max(0, Length - 0.2));
        Verse = _current.VerseAt(At);
        if (_startAt != null) _startAt = At;
        else _player!.PlaybackSession.Position = TimeSpan.FromSeconds(At);
        Changed?.Invoke();
    }

    /// <summary>One verse back or forward. Going back restarts the verse first, once it is well under way.</summary>
    public void Step(int by)
    {
        if (_current == null) return;
        var at = Position();
        var verse = _current.VerseAt(at);
        var target = by < 0 && at - _current.StartOf(verse) > 2 ? verse : verse + by;
        if (target > _current.Verses.Count) Skip(1);
        else Seek(_current.StartOf(target));
    }

    /// <summary>One chapter back or forward.</summary>
    public void Skip(int by)
    {
        if (State != Reading.Off && Next(by) is { } chapter) Play(chapter);
    }

    private ChapterRef? Next(int by)
    {
        var i = App.Bible.IndexOf(Chapter) + by;
        return i >= 0 && i < App.Bible.Chapters.Count ? App.Bible.Chapters[i] : null;
    }

    /// <summary>Faster or slower; the pitch of the voice stays as it is.</summary>
    public void SetSpeed(double speed)
    {
        speed = Tidy(speed);
        if (speed == Speed) return;
        App.Settings.AudioSpeed = speed;
        App.Settings.Save();
        if (_current != null && _startAt == null) _player!.PlaybackSession.PlaybackRate = speed;
        Changed?.Invoke();
    }

    /// <summary>Changes the reader. A chapter being read carries on from the start of the same verse.</summary>
    public void SetVoice(Voice voice)
    {
        if (voice == Voice) return;
        var (state, verse) = (State, Verse);
        Halt();
        _chapters = null;
        App.Settings.AudioVoice = voice.Key;
        App.Settings.Save();
        if (state != Reading.Off) Play(Chapter, verse, state == Reading.Paused);
        else Changed?.Invoke();
    }

    /// <summary>Deletes a downloaded voice.</summary>
    public void Delete(VoiceFile file)
    {
        if (file.Voice == Voice)
        {
            Stop();
            _chapters = null;
        }
        try
        {
            _library.Delete(file.Voice);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            AppFolders.Log("Delete voice", e);
            App.Window.Toast("Some of the voice's files are in use. Restart the app to delete them.");
        }
        Changed?.Invoke();
    }

    // ------------------------------------------------------------ Sound

    private MediaPlayer Player()
    {
        if (_player != null) return _player;
        _player = new MediaPlayer { AutoPlay = false, AudioCategory = MediaPlayerAudioCategory.Speech };
        // The player reports from threads of its own, and maybe about a chapter that has made way for another.
        void On(Action action)
        {
            var ask = _ask;
            _queue.TryEnqueue(() => { if (ask == _ask) action(); });
        }
        _player.MediaOpened += (_, _) => On(Opened);
        _player.MediaEnded += (_, _) => On(() =>
        {
            if (Next(1) is { } next) Play(next);
            else Stop();
        });
        _player.MediaFailed += (_, e) => On(() =>
        {
            AppFolders.Log("Audio", new IOException($"{e.Error}: {e.ErrorMessage}", e.ExtendedErrorCode));
            Fail("This chapter's audio couldn't be played.");
        });
        var keys = _player.CommandManager;
        keys.NextBehavior.EnablingRule = keys.PreviousBehavior.EnablingRule = MediaCommandEnablingRule.Always;
        keys.PlayReceived += (_, e) => Answer(e, () => Run(true), x => x.Handled = true);
        keys.PauseReceived += (_, e) => Answer(e, () => Run(false), x => x.Handled = true);
        keys.NextReceived += (_, e) => Answer(e, () => Skip(1), x => x.Handled = true);
        keys.PreviousReceived += (_, e) => Answer(e, () => Skip(-1), x => x.Handled = true);
        return _player;

        void Answer<T>(T e, Action action, Action<T> handled)
        {
            handled(e);
            On(action);
        }
    }

    private void Opened()
    {
        if (_current == null || _startAt is not { } at) return;
        _startAt = null;
        _player!.PlaybackSession.PlaybackRate = Speed;
        if (at > 0) _player.PlaybackSession.Position = TimeSpan.FromSeconds(at);
        if (State == Reading.Playing) _player.Play();
    }

    private void Run(bool play)
    {
        if (_current == null) return;
        State = play ? Reading.Playing : Reading.Paused;
        if (_startAt == null)
        {
            if (play) _player!.Play();
            else _player!.Pause();
        }
        Changed?.Invoke();
    }

    private double Position() => _current != null && _startAt == null ? _player!.PlaybackSession.Position.TotalSeconds : At;

    private void Follow()
    {
        if (State != Reading.Playing || _current == null || _startAt != null) return;
        At = Position();
        Verse = _current.VerseAt(At);
        Changed?.Invoke();
    }

    private void Fail(string problem)
    {
        Halt();
        (State, Problem, Length) = (Reading.Failed, problem, 0);
        Changed?.Invoke();
    }

    private void Halt()
    {
        _ask++;
        _timer.Stop();
        _current = null;
        _startAt = null;
        if (_player == null) return;
        _player.Pause();
        _player.Source = null;
    }
}
