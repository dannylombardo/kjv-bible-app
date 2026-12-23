using System.Text.RegularExpressions;
using KjvBible.Ai;
using KjvBible.Core;
using Microsoft.UI.Input;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Documents;
using Windows.System;

namespace KjvBible.Pages;

/// <summary>A study assistant that runs on this PC and answers from the verses and entries it looks up first.</summary>
public sealed partial class AskPage : AppPage
{
    private static readonly string[] Suggestions =
    [
        "What does the Bible say about the blood of Jesus?", "Why does 1 Timothy 3:16 say God was manifest in the flesh?",
        "Where is Bethlehem and what happened there?", "What does G26 agape mean in 1 Corinthians 13?",
        "Which verses do modern versions remove?", "Explain John 1:1", "What does \"conversation\" mean in the KJV?",
    ];
    private static readonly string[] VerseSuggestions =
    [
        "What does this verse mean?", "Do modern versions change this verse?", "What do the Greek or Hebrew words mean here?", "What other verses teach the same thing?",
    ];

    private readonly Assistant _assistant = new();
    private readonly StackPanel _talk = new() { Spacing = 16, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 8, 0, 24) };
    private readonly ScrollViewer _scroll;
    private readonly StackPanel _intro = new() { Spacing = 12 };
    private readonly TextBox _input = new() { PlaceholderText = "Ask about a verse, word or place", AcceptsReturn = true, TextWrapping = TextWrapping.Wrap, MaxHeight = 140 };
    private readonly Button _send = new() { Width = 40, Height = 32, Padding = new Thickness(0), VerticalAlignment = VerticalAlignment.Bottom, Margin = new Thickness(8, 0, 0, 0) };
    private readonly InfoBar _status = new() { IsClosable = false, Margin = new Thickness(24, 0, 24, 8), MaxWidth = 772 };
    private readonly TextBlock _modelName = Ui.Text("", "Caption");
    private readonly ContentControl _body = Host();
    private readonly Grid _chat;
    private readonly List<(string Question, string Answer)> _history = [];
    private readonly Dictionary<string, ModelCard> _cards = [];

    private int _verse;
    private bool _ready;
    private CancellationTokenSource? _answering;

    public AskPage()
    {
        _scroll = new ScrollViewer { HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, HorizontalScrollMode = ScrollMode.Disabled, Content = _talk };
        _scroll.SizeChanged += (_, e) => _talk.Width = Math.Clamp(e.NewSize.Width - 48, 100, 772); // the same width as the question box
        AutomationProperties.SetName(_input, "Your question");
        _send.Click += (_, _) => SendOrStop();
        _input.TextChanged += (_, _) => ShowSendButton();
        _input.PreviewKeyDown += (_, e) =>
        {
            var shift = InputKeyboardSource.GetKeyStateForCurrentThread(VirtualKey.Shift).HasFlag(Windows.UI.Core.CoreVirtualKeyStates.Down);
            if (e.Key != VirtualKey.Enter || shift) return;
            e.Handled = true;
            if (_answering == null) SendOrStop();
        };
        var entry = Ui.Columns("*,Auto", _input, _send);
        entry.MaxWidth = 772;
        var note = Ui.Text("Answers come from a small AI model and can be wrong. Check them against the verses it shows.", "Caption");
        note.HorizontalAlignment = HorizontalAlignment.Center;
        _chat = Ui.Rows("*,Auto,Auto", _scroll, _status, Ui.Margin(Ui.Column(6, entry, note), 24, 4, 24, 12));
        var models = Ui.Button("Models", Glyph.Download, ShowSetup);
        var top = Ui.Margin(Ui.Columns("*,Auto,Auto", Ui.Column(2, Ui.Text("Ask", "Subtitle"), _modelName),
            Ui.IconButton(Glyph.Add, "New conversation", NewTalk), models), 24, 16, 24, 8);
        Content = Ui.Rows("Auto,*", top, _body);
        ModelStore.Changed += (m, p, error) =>
        {
            if (_cards.TryGetValue(m.Key, out var card)) card.Update(p, error);
        };
        NewTalk();
    }

    public override void Show(Route route)
    {
        var ask = (AskRoute)route;
        if (ask.VerseId != _verse || ask.Question.Length > 0)
        {
            _verse = ask.VerseId;
            NewTalk();
            _input.Text = ask.Question;
        }
        if (Active is { } model) Open(model);
        else ShowSetup();
    }

    private static AiModel? Active => AiModel.Get(App.Settings.Model) is { Ready: true } m ? m : AiModel.All.FirstOrDefault(a => a.Ready);

    // ------------------------------------------------------------ Models

    private void ShowSetup()
    {
        _modelName.Text = "Offline study assistant";
        _cards.Clear();
        foreach (var m in AiModel.All) _cards[m.Key] = new ModelCard(m, Open);
        static StackPanel Point(string glyph, string text) => Ui.Row(10, Ui.Icon(glyph), Ui.Text(text));
        _body.Content = Ui.Page(Ui.Column(12,
            Ui.Boxed(Ui.Column(10,
                Ui.Text("A study assistant that runs on your PC", "Subtitle"),
                Ui.Text("Ask about any verse, word or place. It looks up the KJV verses, places, Webster's 1828 and Strong's entries first and answers from them, with links to each one."),
                Point(Glyph.Check, "Works offline after a one-time download"),
                Point(Glyph.Shield, "Private: nothing you ask leaves this computer"))),
            Ui.Text("Choose a model", "Section"),
            Ui.Column(8, [.. _cards.Values]),
            Ui.Text("The models are Qwen by Alibaba (Apache 2.0 license), downloaded from Hugging Face. Answers come from a small AI model and can be wrong, so check them against the verses it shows.", "Caption")), 820);
    }

    private void Open(AiModel model)
    {
        App.Settings.Model = model.Key;
        App.Settings.Save();
        _modelName.Text = $"Offline study assistant · {model.Name}";
        _body.Content = _chat;
        if (_assistant.Loaded == model) return;
        Ui.Run(async () =>
        {
            _ready = false;
            ShowSendButton();
            _status.Severity = InfoBarSeverity.Informational;
            _status.Title = "Loading the model";
            _status.Message = "This takes a few seconds the first time.";
            _status.IsOpen = true;
            try
            {
                await _assistant.Load(model);
                _status.IsOpen = false;
                _ready = true;
            }
            catch (Exception e)
            {
                Platform.AppFolders.Log("Model", e);
                _status.Severity = InfoBarSeverity.Error;
                _status.Title = "The model could not start on this PC";
                _status.Message = e.Message;
            }
            ShowSendButton();
            _input.Focus(FocusState.Programmatic);
        });
    }

    /// <summary>One model with its download, progress and delete buttons.</summary>
    private sealed partial class ModelCard : UserControl
    {
        private readonly AiModel _model;
        private readonly Action<AiModel> _open;
        private readonly StackPanel _state = new() { Spacing = 8 };

        public ModelCard(AiModel model, Action<AiModel> open)
        {
            (_model, _open) = (model, open);
            Content = Ui.Boxed(Ui.Column(8, Ui.Row(8, Ui.Text(model.Name, "Strong"), Ui.Badge(model.Size)), Ui.Text(model.About, "Secondary"), _state));
            Update(ModelStore.IsRunning(model) ? ModelStore.Latest ?? new(0, 0) : null, null);
        }

        private ProgressBar? _bar;
        private TextBlock? _count;

        public void Update(ModelStore.Progress? p, string? error)
        {
            if (p != null)
            {
                if (_bar == null)
                {
                    _state.Children.Clear();
                    _state.Children.Add(_bar = new ProgressBar());
                    _state.Children.Add(Ui.Columns("*,Auto", _count = Ui.Text("", "Caption"), Ui.Button("Cancel", null, () => ModelStore.Cancel(_model))));
                    AutomationProperties.SetName(_bar, $"Downloading {_model.Name}");
                }
                _bar.IsIndeterminate = p.Total == 0;
                _bar.Maximum = Math.Max(1, p.Total);
                _bar.Value = p.Done;
                _count!.Text = p.Total == 0 ? "Starting" : $"{p.Done / 1e6:N0} of {p.Total / 1e6:N0} MB";
                return;
            }
            _bar = null;
            _state.Children.Clear();
            if (error != null) _state.Children.Add(Ui.Text(error, "Critical"));
            _state.Children.Add(_model.Ready
                ? Ui.Row(8, Ui.Button("Use this model", Glyph.Check, () => _open(_model), accent: true), Ui.Button("Delete", Glyph.Delete, () =>
                {
                    try
                    {
                        ModelStore.Delete(_model);
                    }
                    catch (IOException)
                    {
                        App.Window.Toast("The model is in use. Restart the app to delete it.");
                    }
                    Update(null, null);
                }))
                : Ui.Button($"Download ({_model.Size})", Glyph.Download, () =>
                {
                    Update(new(0, 0), null);
                    Ui.Run(() => ModelStore.Download(_model));
                }));
        }
    }

    // ------------------------------------------------------------ Conversation

    private void NewTalk()
    {
        _answering?.Cancel();
        _history.Clear();
        _talk.Children.Clear();
        _intro.Children.Clear();
        _talk.Children.Add(_intro);
        Ui.Run(async () =>
        {
            var verse = _verse > 0 ? await App.Bible.Verse(_verse) : null;
            if (_intro.Children.Count > 0) return;
            if (verse != null) _intro.Children.Add(Ui.Boxed(Ui.Column(4, Ui.Text($"Asking about {App.Bible.Label(verse.Id)}", "Accent"), Ui.Text(verse.Text))));
            _intro.Children.Add(Ui.Text("Try asking", "Strong"));
            _intro.Children.Add(Ui.Wrap(8, (verse == null ? Suggestions : VerseSuggestions).Select(s => (UIElement)Ui.Button(s, null, () => Send(s)))));
        });
        ShowSendButton();
    }

    private void ShowSendButton()
    {
        var stop = _answering != null;
        _send.Content = Ui.Icon(stop ? Glyph.Stop : Glyph.Send, 14);
        _send.Style = Ui.Style("AccentButtonStyle");
        _send.IsEnabled = stop || (_ready && _input.Text.Trim().Length > 0);
        Ui.Named(_send, stop ? "Stop" : "Send (Enter)");
    }

    private void SendOrStop()
    {
        if (_answering != null) _answering.Cancel();
        else Send(_input.Text);
    }

    private void Send(string text)
    {
        var question = text.Trim();
        if (question.Length == 0 || _answering != null || !_ready) return;
        Ui.Run(() => Answer(question));
    }

    private async Task Answer(string question)
    {
        using var stop = _answering = new CancellationTokenSource();
        _input.Text = "";
        _intro.Visibility = Visibility.Collapsed;
        ShowSendButton();
        var asked = new Border { Style = Ui.Style("AccentCard"), Padding = new Thickness(14, 8, 14, 10), HorizontalAlignment = HorizontalAlignment.Right, MaxWidth = 560,
            Child = new TextBlock { Text = question, TextWrapping = TextWrapping.Wrap, Foreground = Ui.Resource("TextOnAccentFillColorPrimaryBrush") } };
        var answer = new RichTextBlock { IsTextSelectionEnabled = true, TextWrapping = TextWrapping.Wrap, LineHeight = 22 };
        AutomationProperties.SetLiveSetting(answer, AutomationLiveSetting.Polite);
        var waiting = Ui.Text("Looking up verses…", "Secondary");
        var progress = new ProgressBar { IsIndeterminate = true };
        var reply = Ui.Column(10, waiting, progress, answer);
        _talk.Children.Add(asked);
        _talk.Children.Add(Ui.Boxed(reply));
        ScrollToEnd();
        var full = "";
        try
        {
            var found = await App.Grounder.Ground(question, _history.Count == 0 ? _verse : 0);
            waiting.Text = $"Reading {found.Verses.Count} verses…";
            await foreach (var sofar in _assistant.Ask(question, found.Context, _history, stop.Token))
            {
                if (sofar.Length == 0 || sofar == full) continue;
                if (full.Length == 0) reply.Children.Remove(waiting);
                full = sofar;
                Write(answer, full, links: false);
                ScrollToEnd();
            }
            Finish(found);
        }
        catch (OperationCanceledException)
        {
            waiting.Text = "Stopped.";
            Write(answer, full, links: true);
        }
        catch (Exception e)
        {
            Platform.AppFolders.Log("Ask", e);
            reply.Children.Add(Ui.Text(e.Message, "Critical"));
        }
        reply.Children.Remove(progress);
        if (full.Length > 0) _history.Add((question, full));
        if (_answering == stop) _answering = null;
        ShowSendButton();
        ScrollToEnd();

        void Finish(Grounding found)
        {
            Write(answer, full, links: true);
            reply.Children.Remove(waiting);
            reply.Children.Add(Ui.Wrap(6, Sources(found, full)));
        }
    }

    private static IEnumerable<UIElement> Sources(Grounding found, string answer)
    {
        static Button Chip(string text, string glyph, Route route) => new Func<Button>(() =>
        {
            var b = Ui.Button(text, glyph, () => Go(route));
            b.Padding = new Thickness(8, 3, 10, 4);
            return b;
        })();
        foreach (var p in found.Places.Take(4)) yield return Chip(p.Name, Glyph.Pin, new AtlasRoute(Place: p.Id));
        foreach (var w in found.Words) yield return Chip($"Webster: {w}", Glyph.Dictionary, new DictionaryRoute(w));
        foreach (var s in found.Strongs) yield return Chip(BibleStore.ShowStrong(s), Glyph.Translate, new StrongsRoute(s));
        foreach (var id in App.Grounder.References(answer).Select(r => r.VerseId).Concat(found.Verses.Select(v => v.Id)).Distinct().Take(6))
            yield return Chip(App.Bible.Label(id), Glyph.Read, new ReadRoute(id));
    }

    /// <summary>Shows the light Markdown models write: bold, italic and bullets, with references as links.</summary>
    private static void Write(RichTextBlock block, string text, bool links)
    {
        block.Blocks.Clear();
        foreach (var raw in text.Split('\n'))
        {
            var line = Regex.Replace(Regex.Replace(raw, @"^#{1,6}\s*", ""), @"^\s*[-*]\s+", "•  ").TrimEnd();
            if (line.Length == 0) continue;
            var p = new Paragraph { Margin = new Thickness(line.StartsWith('•') ? 8 : 0, 0, 0, 8) };
            var last = 0;
            foreach (Match m in Regex.Matches(line, @"\*\*(.+?)\*\*|\*(.+?)\*"))
            {
                Add(line[last..m.Index], false, false);
                if (m.Groups[1].Success) Add(m.Groups[1].Value, true, false);
                else Add(m.Groups[2].Value, false, true);
                last = m.Index + m.Length;
            }
            Add(line[last..], false, false);
            block.Blocks.Add(p);

            void Add(string part, bool bold, bool italic)
            {
                var at = 0;
                if (links)
                    foreach (var r in App.Grounder.References(part))
                    {
                        p.Inlines.Add(Plain(part[at..r.Index]));
                        var link = new Hyperlink { UnderlineStyle = UnderlineStyle.None };
                        link.Inlines.Add(Plain(part.Substring(r.Index, r.Length)));
                        link.Click += (_, _) => Read(r.VerseId);
                        p.Inlines.Add(link);
                        at = r.Index + r.Length;
                    }
                p.Inlines.Add(Plain(part[at..]));

                Run Plain(string t) => new()
                {
                    Text = t, FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal,
                    FontStyle = italic ? Windows.UI.Text.FontStyle.Italic : Windows.UI.Text.FontStyle.Normal,
                };
            }
        }
    }

    private void ScrollToEnd()
    {
        _scroll.UpdateLayout();
        _scroll.ChangeView(null, _scroll.ScrollableHeight, null, disableAnimation: true);
    }

    /// <summary>For the self test: shows a finished answer without a model.</summary>
    internal async Task TestAnswer(string question, string answer)
    {
        _body.Content = _chat;
        _intro.Visibility = Visibility.Collapsed;
        var found = await App.Grounder.Ground(question, 0);
        var block = new RichTextBlock { TextWrapping = TextWrapping.Wrap, LineHeight = 22 };
        Write(block, answer, links: true);
        _talk.Children.Add(Ui.Boxed(Ui.Column(10, block, Ui.Wrap(6, Sources(found, answer)))));
    }
}
