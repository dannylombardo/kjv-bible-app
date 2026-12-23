using System.Text.Json;
using KjvBible.Core;
using KjvBible.Platform;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.Web.WebView2.Core;

namespace KjvBible.Pages;

/// <summary>Every place in the Bible, and journeys to follow stop by stop, on a map.</summary>
public sealed partial class AtlasPage : AppPage
{
    private readonly WebView2 _web = new();
    private readonly Grid _map = new();
    private readonly SelectorBar _tabs = new();
    private readonly ContentControl _side = Host();
    private readonly Border _filter = new() { Visibility = Visibility.Collapsed, Margin = new Thickness(16, 0, 16, 8) };
    private readonly ListView _placeList, _journeyList;
    private readonly AutoSuggestBox _search;
    private readonly FrameworkElement _placesPanel;
    private readonly DispatcherTimer _player = new() { Interval = TimeSpan.FromSeconds(3.2) };
    private readonly Task _loading;

    private List<Place> _places = [];
    private List<Journey> _journeys = [];
    private Dictionary<int, int> _counts = [];
    private List<Place>? _only;
    private int _verse;
    private Place? _place;
    private Journey? _journey;
    private List<JourneyStop> _stops = [];
    private int _stop = -1;
    private ListView? _stopList;
    private Button? _play;
    private bool _webReady;
    private readonly List<object> _waiting = [];

    /// <summary>For the self test: what the map last reported.</summary>
    internal string MapState { get; private set; } = "starting";

    public AtlasPage()
    {
        foreach (var name in new[] { "Places", "Journeys" }) _tabs.Items.Add(new SelectorBarItem { Text = name });
        _placeList = Ui.List<Place>(p => Ui.Columns("*,Auto", Ui.Column(0, Ui.Text(p.Name, "Body", 1), Ui.Text(p.Region, "Caption", 1)),
            Ui.Text($"{_counts.GetValueOrDefault(p.Id)}", "Caption")), p => Go(new AtlasRoute(Place: p.Id)), p => $"{p.Name}, {p.Region}");
        _journeyList = Ui.List<Journey>(j => Ui.Columns("Auto,*",
            new Border { Width = 4, CornerRadius = new CornerRadius(2), Background = new SolidColorBrush(ColorOf(j)), Margin = new Thickness(0, 2, 12, 2) },
            Ui.Column(0, Ui.Text(j.Name, "Strong"), Ui.Text(j.About, "Caption"), Ui.Text(Years.Span(j.Start, j.End), "Caption"))),
            j => Go(new AtlasRoute(Journey: j.Id)), j => $"{j.Name}. {j.About}");
        _search = Ui.SearchBox("Find a place", _ => ShowList());
        _placesPanel = Ui.Rows("Auto,Auto,*", Ui.Margin(_search, 16, 4, 16, 8), _filter, _placeList);
        _tabs.SelectionChanged += (_, _) =>
        {
            if (_tabs.SelectedItem == _tabs.Items[1]) _side.Content = _journeyList;
            else if (_place == null) _side.Content = _placesPanel;
        };
        _map.Children.Add(_web);
        var side = new Border { Style = Ui.Style("Pane"), BorderThickness = new Thickness(0, 0, 1, 0),
            Child = Ui.Rows("Auto,Auto,*", Ui.Margin(Ui.Text("Atlas", "Subtitle"), 16, 16, 16, 0), Ui.Margin(_tabs, 4, 0, 4, 4), _side) };
        Content = Ui.Columns("340,*", side, _map);
        _player.Tick += (_, _) => PlayNext();
        ActualThemeChanged += (_, _) => Send(new { type = "theme", dark = Dark });
        _loading = Load();
        Ui.Run(StartMap);
    }

    private bool Dark => ActualTheme == ElementTheme.Dark;

    private static Windows.UI.Color ColorOf(Journey j) => ReadingPalette.Rgb(Convert.ToUInt32(j.Color.TrimStart('#'), 16));

    private async Task Load()
    {
        _places = await App.Bible.Places();
        _counts = await App.Bible.PlaceCounts();
        _journeys = await App.Bible.Journeys();
        _journeyList.ItemsSource = _journeys;
    }

    // ------------------------------------------------------------ The map

    private async Task StartMap()
    {
        try
        {
            await _loading;
            var environment = await CoreWebView2Environment.CreateWithOptionsAsync(null, Path.Combine(AppFolders.Local, "map"), new CoreWebView2EnvironmentOptions());
            await _web.EnsureCoreWebView2Async(environment);
            var core = _web.CoreWebView2;
            core.Settings.AreDefaultContextMenusEnabled = false;
            core.Settings.AreDevToolsEnabled = false;
            core.Settings.IsStatusBarEnabled = false;
            core.Settings.IsZoomControlEnabled = false;
            core.SetVirtualHostNameToFolderMapping("atlas.kjvbible", AppFolders.Asset("Map"), CoreWebView2HostResourceAccessKind.Allow);
            core.WebMessageReceived += (_, e) => OnMessage(JsonDocument.Parse(e.WebMessageAsJson).RootElement);
            // Links on the map (its credits) open in the browser.
            core.NewWindowRequested += (sender, e) =>
            {
                e.Handled = true;
                if (Uri.TryCreate(e.Uri, UriKind.Absolute, out var uri) && uri.Scheme == "https") _ = Windows.System.Launcher.LaunchUriAsync(uri);
            };
            core.NavigationStarting += (_, e) => e.Cancel = !e.Uri.StartsWith("https://atlas.kjvbible/", StringComparison.Ordinal);
            _web.Source = new Uri("https://atlas.kjvbible/map.html");
        }
        catch (Exception e)
        {
            AppFolders.Log("Map", e);
            MapState = "failed: " + e.Message;
            _map.Children.Clear();
            _map.Children.Add(Hint(Glyph.Globe, "The map could not start", "It uses Microsoft Edge WebView2, which is part of Windows 11. Places and journeys on the left still work."));
        }
    }

    private void OnMessage(JsonElement m)
    {
        switch (m.GetProperty("type").GetString())
        {
            case "ready":
                _webReady = true;
                Post(new { type = "start", dark = Dark, places = _places.Select(p => new { id = p.Id, name = p.Name, lat = p.Lat, lon = p.Lon, verses = _counts.GetValueOrDefault(p.Id) }) });
                foreach (var w in _waiting) Post(w);
                _waiting.Clear();
                break;
            case "place":
                Go(new AtlasRoute(Place: m.GetProperty("id").GetInt32()));
                break;
            case "stop":
                Pause();
                GoToStop(m.GetProperty("index").GetInt32());
                break;
            case "drawn":
                MapState = m.GetProperty("online").GetBoolean() ? "drawn, online" : "drawn, offline";
                break;
            case "error":
                MapState = "error: " + m.GetProperty("text").GetString();
                AppFolders.Log("Map page", new InvalidOperationException(MapState));
                break;
        }
    }

    private void Send(object message)
    {
        if (_webReady) Post(message);
        else _waiting.Add(message);
    }

    private void Post(object message) => _web.CoreWebView2.PostWebMessageAsJson(JsonSerializer.Serialize(message));

    // ------------------------------------------------------------ Places

    public override void Show(Route route) => Ui.Run(async () =>
    {
        await _loading;
        Pause();
        Send(new { type = "theme", dark = Dark }); // the theme may have changed while another page was open
        var atlas = (AtlasRoute)route;
        if (atlas.Journey > 0 && _journeys.FirstOrDefault(j => j.Id == atlas.Journey) is { } journey)
        {
            await OpenJourney(journey);
            return;
        }
        if (atlas.VerseId > 0)
        {
            _verse = atlas.VerseId;
            _only = await App.Bible.PlacesIn(_verse);
            _filter.Child = Ui.Boxed(Ui.Columns("*,Auto", Ui.Text($"Places in {App.Bible.Label(atlas.VerseId)}", "Strong"),
                Ui.IconButton(Glyph.Clear, "Show every place", () => Go(new AtlasRoute()))));
            _filter.Visibility = Visibility.Visible;
        }
        else if (atlas.Place == 0)
        {
            _only = null;
            _verse = 0;
            _filter.Visibility = Visibility.Collapsed;
        }
        _journey = null;
        _place = _places.FirstOrDefault(p => p.Id == atlas.Place) ?? (atlas.VerseId > 0 && _only is [var single] ? single : null);
        _tabs.SelectedItem = _tabs.Items[0];
        ShowList();
        _side.Content = _place == null ? _placesPanel : await PlaceDetails(_place);
        Send(new { type = "places", ids = _only?.Select(p => p.Id), selected = _place?.Id ?? 0, move = _place != null || _only != null });
    });

    private void ShowList()
    {
        var q = _search.Text.Trim();
        _placeList.ItemsSource = (_only ?? _places).Where(p => p.Name.Contains(q, StringComparison.OrdinalIgnoreCase) || p.Region.Contains(q, StringComparison.OrdinalIgnoreCase))
            .OrderByDescending(p => q.Length > 0 && p.Name.StartsWith(q, StringComparison.OrdinalIgnoreCase)).ToList();
    }

    private async Task<UIElement> PlaceDetails(Place p)
    {
        var verses = await App.Bible.PlaceVerses(p.Id);
        var list = Ui.List<Verse>(v => Ui.Column(0, Ui.Text(App.Bible.Label(v.Id), "Accent"), Ui.Text(v.Text, "Body", 3)), v => Read(v.Id), v => $"{App.Bible.Label(v.Id)}. {v.Text}");
        list.Header = Ui.Margin(Ui.Column(8,
            Ui.Link(_verse > 0 ? $"Places in {App.Bible.Label(_verse)}" : "All places", () => Go(new AtlasRoute(VerseId: _verse))),
            Ui.Text(p.Name, "Subtitle"),
            p.Region.Length > 0 ? Ui.Text(p.Region, "Secondary") : null,
            p.Description.Length > 0 ? Ui.Selectable(p.Description) : null,
            Ui.Text(verses.Count == 1 ? "1 verse" : $"{verses.Count} verses", "Section")), 12, 4, 12, 4);
        list.ItemsSource = verses;
        return list;
    }

    // ------------------------------------------------------------ Journeys

    private async Task OpenJourney(Journey j)
    {
        var stops = await App.Bible.JourneyStops(j.Id);
        (_journey, _stops, _stop, _place) = (j, stops, -1, null);
        _tabs.SelectedItem = _tabs.Items[1];
        _stopList = Ui.List<JourneyStop>(s => Ui.Columns("30,*,Auto",
            Ui.Text($"{_stops.IndexOf(s) + 1}", "Strong"),
            Ui.Column(0, Ui.Text(s.Name, "Strong"), s.Note.Length > 0 ? Ui.Text(s.Note, "Secondary") : null),
            s.Verse > 0 ? Ui.Link(App.Bible.ShortLabel(s.Verse), () => Read(s.Verse)) : null),
            s =>
            {
                Pause();
                GoToStop(_stops.IndexOf(s));
            }, s => $"{s.Name}. {s.Note}");
        _stopList.SelectionMode = ListViewSelectionMode.Single;
        _play = Ui.Button("Follow the journey", Glyph.Play, TogglePlay, accent: true);
        _stopList.Header = Ui.Margin(Ui.Column(8,
            Ui.Link("All journeys", () => _side.Content = _journeyList),
            Ui.Text(j.Name, "Subtitle"), Ui.Text(Years.Span(j.Start, j.End), "Secondary"), Ui.Text(j.About),
            Ui.Row(8, _play, Ui.IconButton(Glyph.Previous, "Previous stop", () => Step(-1)), Ui.IconButton(Glyph.Next, "Next stop", () => Step(1))),
            Ui.Text($"{stops.Count} stops", "Section")), 12, 4, 12, 4);
        _stopList.ItemsSource = stops;
        _side.Content = _stopList;
        Send(new { type = "journey", journey = new { id = j.Id, color = j.Color, stops = stops.Select(s => new { name = s.Name, lat = s.Lat, lon = s.Lon }) } });
    }

    private void Step(int by)
    {
        Pause();
        GoToStop(Math.Clamp(_stop + by, 0, _stops.Count - 1));
    }

    private void GoToStop(int index)
    {
        if (_stopList == null || index < 0 || index >= _stops.Count) return;
        _stop = index;
        _stopList.SelectedIndex = index;
        _stopList.ScrollIntoView(_stops[index]);
        Send(new { type = "stop", index, animate = true });
    }

    private void TogglePlay()
    {
        if (_player.IsEnabled)
        {
            Pause();
            return;
        }
        GoToStop(_stop >= _stops.Count - 1 ? 0 : _stop + 1);
        _player.Start();
        _play!.Content = Ui.Row(8, Ui.Icon(Glyph.Pause, 14), Ui.Text("Pause"));
    }

    private void PlayNext()
    {
        if (_stop < _stops.Count - 1) GoToStop(_stop + 1);
        else Pause();
    }

    private void Pause()
    {
        _player.Stop();
        if (_play != null) _play.Content = Ui.Row(8, Ui.Icon(Glyph.Play, 14), new TextBlock { Text = "Follow the journey" });
    }
}
