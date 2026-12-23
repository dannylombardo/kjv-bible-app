using KjvBible.Platform;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.Windows.AppLifecycle;

namespace KjvBible;

public static class Program
{
    [STAThread]
    private static void Main()
    {
        WinRT.ComWrappersSupport.InitializeComWrappers();
        TaskbarJumpList.SetAppId();

        // One running copy: a second launch (a jump list item, a kjvbible: link) opens in the first one's window.
        var instance = AppInstance.FindOrRegisterForKey("main");
        if (!instance.IsCurrent)
        {
            var args = AppInstance.GetCurrent().GetActivatedEventArgs();
            Task.Run(() => instance.RedirectActivationToAsync(args).AsTask()).Wait();
            return;
        }
        instance.Activated += (_, e) => App.OnRedirected(e);

        Application.Start(start =>
        {
            SynchronizationContext.SetSynchronizationContext(new DispatcherQueueSynchronizationContext(DispatcherQueue.GetForCurrentThread()));
            var app = new App();
            GC.KeepAlive(app);
        });
    }
}
