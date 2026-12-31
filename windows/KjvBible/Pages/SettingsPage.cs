using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;

namespace KjvBible.Pages;

public sealed partial class SettingsPage : AppPage
{
    private static readonly (string Title, string Text)[] Credits =
    [
        ("King James Version", "Public domain."),
        ("Hebrew, Greek, lexicons and places", "STEP Bible (STEPBible.org), data by Tyndale House Cambridge, CC BY 4.0. The Greek shown is the Textus Receptus wording that underlies the KJV."),
        ("Cross references and place locations", "OpenBible.info, CC BY."),
        ("Strong's numbers on KJV words", "Public domain, aligned from github.com/kaiserlik/kjv."),
        ("Words of Christ in red", "Public domain markup from the eBible.org KJV, via github.com/seven1m/open-bibles."),
        ("Comparison versions", "Berean Standard Bible (2023) and American Standard Version (1901), both public domain."),
        ("Timeline", "Theographic Bible Metadata by Robert Rouse, CC BY-SA 4.0, following Ussher's chronology. Eras, prophets, book dates and journeys compiled for this app."),
        ("Webster's 1828 dictionary", "Public domain. Parsed edition from github.com/kayson-argyle/websters_1828."),
        ("Study assistant", "llama.cpp and LLamaSharp (MIT) running Qwen models by Alibaba (Apache 2.0) from Hugging Face."),
        ("Audio", "Chapters read by the voices Heart, Michael and George of the Kokoro speech model (Apache 2.0), downloaded in the app."),
        ("Maps", "OpenFreeMap, © OpenMapTiles, © OpenStreetMap contributors. Offline map: Natural Earth, public domain. Drawn with MapLibre GL JS (BSD 3-Clause)."),
        ("Fonts", "IM Fell English, Texturina, Literata, Lora, EB Garamond, Crimson Pro, Nunito, Inter and Atkinson Hyperlegible, SIL Open Font License."),
    ];

    private static readonly (string Keys, string Does)[] Shortcuts =
    [
        ("Ctrl+E or Ctrl+F", "Search, or type a verse to go to it"), ("Left / Right", "Previous or next chapter"), ("Ctrl+T, Ctrl+W, Ctrl+Tab", "New tab, close tab, next tab"),
        ("Ctrl+Up / Ctrl+Down", "Pick the verse above or below (add Shift to extend)"), ("Ctrl+D", "Bookmark"), ("Ctrl+N", "Add a note"),
        ("Ctrl+Shift+C", "Copy the picked verses with their reference"), ("Ctrl+Plus, Ctrl+Minus, Ctrl+0", "Text size (or Ctrl and the mouse wheel)"),
        ("F9", "Show or hide the study pane"), ("F11", "Full screen"), ("Alt+Left / Alt+Right", "Back and forward (or the mouse's side buttons)"),
    ];

    public override void Show(Route route)
    {
        var theme = new ComboBox { MinWidth = 180 };
        foreach (var t in new[] { "Use Windows setting", "Light", "Dark" }) theme.Items.Add(t);
        var keys = new[] { "system", "light", "dark" };
        theme.SelectedIndex = Math.Max(0, Array.IndexOf(keys, App.Settings.Theme));
        theme.SelectionChanged += (_, _) => App.Settings.Update(s => s.Theme = keys[theme.SelectedIndex]);

        Content = Ui.Page(Ui.Column(4,
            Ui.Text("Settings", "Title"),
            Ui.Text("Appearance", "Section"),
            Setting("App theme", "Applies to the whole window", theme),
            Setting("Word cards", "Rest the mouse on a word to see its Hebrew or Greek", Switch("Word cards", App.Settings.WordCards, (s, v) => s.WordCards = v)),
            Setting("Transliteration", "Show how Hebrew and Greek words sound", Switch("Transliteration", App.Settings.Transliteration, (s, v) => s.Transliteration = v)),
            Ui.Text("Reading", "Section"),
            Ui.Boxed(new StylePanel()),
            Setting("Start over", "Put the reading style back the way it came", Ui.Button("Reset reading style", null, () =>
            {
                App.Settings.ResetReading();
                Show(route);
            })),
            Ui.Text("Keyboard shortcuts", "Section"),
            Ui.Boxed(Ui.Column(8, Shortcuts.Select(s => (UIElement)Ui.Columns("260,*", Ui.Text(s.Keys, "Strong"), Ui.Text(s.Does))).ToArray())),
            Ui.Text("Your data", "Section"),
            Setting("Bookmarks, notes and plans", AppFolders.UserDatabase, Ui.Button("Open folder", null,
                () => _ = Windows.System.Launcher.LaunchFolderPathAsync(Path.GetDirectoryName(AppFolders.UserDatabase)))),
            Ui.Text("About", "Section"),
            Ui.Boxed(Ui.Column(12, [Ui.Text($"KJV Bible for Windows {typeof(App).Assembly.GetName().Version?.ToString(3)}", "Strong"),
                Ui.Text("Everything works offline. The detailed street and terrain map, and downloading a voice or an assistant model, use the internet."),
                .. Credits.Select(c => (UIElement)Ui.Column(0, Ui.Text(c.Title, "Strong"), Ui.Text(c.Text, "Secondary")))]))), 860);
    }

    private static Border Setting(string title, string about, FrameworkElement control)
    {
        control.VerticalAlignment = VerticalAlignment.Center;
        AutomationProperties.SetName(control, title);
        return Ui.Boxed(Ui.Columns("*,Auto", Ui.Margin(Ui.Column(0, Ui.Text(title), Ui.Text(about, "Caption")), 0, 0, 16, 0), control));
    }

    private static ToggleSwitch Switch(string name, bool value, Action<Settings, bool> set)
    {
        var s = new ToggleSwitch { IsOn = value, MinWidth = 0 };
        s.Toggled += (_, _) => App.Settings.Update(x => set(x, s.IsOn));
        return s;
    }
}
