using System.Runtime.InteropServices;
using Microsoft.UI.Xaml;
using Windows.ApplicationModel.DataTransfer;

namespace KjvBible.Platform;

/// <summary>Opens the Windows share sheet.</summary>
public static class ShareText
{
    [ComImport, Guid("3A3DCD6C-3EAB-43DC-BCDE-45671CE800C8"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IDataTransferManagerInterop
    {
        nint GetForWindow(nint window, ref Guid id);
        void ShowShareUIForWindow(nint window);
    }

    private static readonly Guid ManagerId = new("A5CAEE9B-8708-49D1-8D36-67D25A8DA00C");

    public static void Show(FrameworkElement from, string title, string text)
    {
        try
        {
            var window = Microsoft.UI.Win32Interop.GetWindowFromWindowId(from.XamlRoot.ContentIslandEnvironment.AppWindowId);
            var interop = DataTransferManager.As<IDataTransferManagerInterop>();
            var id = ManagerId;
            var manager = WinRT.MarshalInterface<DataTransferManager>.FromAbi(interop.GetForWindow(window, ref id));
            void Fill(DataTransferManager sender, DataRequestedEventArgs e)
            {
                sender.DataRequested -= Fill;
                e.Request.Data.Properties.Title = title;
                e.Request.Data.SetText(text);
            }
            manager.DataRequested += Fill;
            interop.ShowShareUIForWindow(window);
        }
        catch (Exception e)
        {
            // Sharing can be turned off by policy; the clipboard always works.
            AppFolders.Log("Share", e);
            Ui.Copy(text);
            App.Window.Toast($"Copied {title}");
        }
    }
}
