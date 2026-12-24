using KjvBible.Core;
using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;

namespace KjvBible;

public partial class App : Application
{
    public static BibleStore Bible { get; private set; } = null!;
    public static UserStore User { get; private set; } = null!;
    public static Settings Settings { get; private set; } = null!;
    public static Grounder Grounder { get; private set; } = null!;
    private static Narrator? _narrator;
    /// <summary>The audio Bible, made when it is first needed.</summary>
    public static Narrator Narrator => _narrator ??= new Narrator();
    public static MainWindow Window { get; private set; } = null!;

    /// <summary>Routes opened from the taskbar, a kjvbible: link or a second launch go to the open window.</summary>
    internal static DispatcherQueue? Queue { get; private set; }

    private bool _started;

    public App()
    {
#if !CHECK_ONLY
        InitializeComponent();
#endif
        UnhandledException += (_, e) =>
        {
            AppFolders.Log("Unhandled", e.Exception);
            // Once the window is up, one page's mistake should not cost the user the rest of the app.
            e.Handled = _started;
        };
        TaskScheduler.UnobservedTaskException += (_, e) => AppFolders.Log("Task", e.Exception);
    }

    protected override void OnLaunched(LaunchActivatedEventArgs args)
    {
        Queue = DispatcherQueue.GetForCurrentThread();
        LegacyImport.Run();
        Settings = Settings.Load();
        Bible = new BibleStore(AppFolders.Asset("bible.db"));
        User = new UserStore(AppFolders.UserDatabase);
        Grounder = new Grounder(Bible);
        Window = new MainWindow();
        Window.Activate();
        Window.Open(Environment.GetCommandLineArgs().Skip(1).ToArray());
        _started = true;
        SelfTest.RunIfAsked();
    }

    /// <summary>Called on a background thread when another launch was handed to this one.</summary>
    internal static void OnRedirected(AppActivationArguments e)
    {
        var args = e.Data is Windows.ApplicationModel.Activation.ILaunchActivatedEventArgs launch
            ? CommandLine.Split(launch.Arguments).Skip(1).ToArray() : [];
        Queue?.TryEnqueue(() =>
        {
            Window.BringToFront();
            Window.Open(args);
        });
    }
}
