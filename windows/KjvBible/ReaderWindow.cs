using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Windows.Graphics;

namespace KjvBible;

/// <summary>A passage in a window of its own, to keep beside other work.</summary>
public sealed partial class ReaderWindow : Window
{
    public ReaderWindow(int verseId)
    {
        SystemBackdrop = new MicaBackdrop();
        ExtendsContentIntoTitleBar = true;
        AppWindow.SetIcon(AppFolders.Asset("icon.ico"));
        var bar = new TitleBar();
        var reader = new ReaderView();
        reader.TitleChanged += r => Title = bar.Title = r.Title;
        var root = Ui.Rows("Auto,*", bar, reader);
        root.RequestedTheme = App.Settings.ElementTheme;
        Content = root;
        SetTitleBar(bar);
        var size = App.Window.AppWindow.Size;
        AppWindow.Resize(new SizeInt32(Math.Max(700, size.Width * 6 / 10), size.Height));
        void Theme() => root.RequestedTheme = App.Settings.ElementTheme;
        App.Settings.Changed += Theme;
        Closed += (_, _) => App.Settings.Changed -= Theme;
        reader.Go(verseId);
    }
}
