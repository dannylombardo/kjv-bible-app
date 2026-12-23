using System.Runtime.InteropServices;

namespace KjvBible.Platform;

/// <summary>The menu on the app's taskbar button: recently read chapters, and quick ways into the app.</summary>
public static class TaskbarJumpList
{
    public const string AppId = "dannylombardo.KJVBible";

    [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
    private static extern int SetCurrentProcessExplicitAppUserModelID(string id);

    public static void SetAppId() => _ = SetCurrentProcessExplicitAppUserModelID(AppId);

    public static void Update(IEnumerable<(string Title, string Argument)> recent)
    {
        try
        {
            var list = (ICustomDestinationList)new DestinationList();
            list.SetAppID(AppId);
            var arrayId = typeof(IObjectArray).GUID;
            list.BeginList(out _, ref arrayId, out _);
            var chapters = Collection(recent);
            if (chapters != null) list.AppendCategory("Recent chapters", (IObjectArray)chapters);
            if (Collection([("Search the Bible", "search"), ("Reading plans", "plans"), ("Notes", "notes")]) is { } tasks) list.AddUserTasks((IObjectArray)tasks);
            list.CommitList();
        }
        catch (Exception e) when (e is COMException or UnauthorizedAccessException or InvalidCastException)
        {
            // Windows refuses the category when "recent items" is turned off in Settings. The app works without it.
            AppFolders.Log("Jump list", e);
        }
    }

    private static IObjectCollection? Collection(IEnumerable<(string Title, string Argument)> items)
    {
        var collection = (IObjectCollection)new ObjectCollection();
        var any = false;
        foreach (var (title, argument) in items)
        {
            var link = (IShellLinkW)new ShellLink();
            link.SetPath(Environment.ProcessPath!);
            link.SetArguments($"\"{argument}\"");
            link.SetIconLocation(Environment.ProcessPath!, 0);
            var store = (IPropertyStore)link;
            var key = new PropertyKey { Format = new Guid("F29F85E0-4FF9-1068-AB91-08002B27B3D9"), Id = 2 };
            var value = new PropVariant { Type = 31, Pointer = Marshal.StringToCoTaskMemUni(title) };
            try
            {
                store.SetValue(ref key, ref value);
                store.Commit();
            }
            finally
            {
                Marshal.FreeCoTaskMem(value.Pointer);
            }
            collection.AddObject(link);
            any = true;
        }
        return any ? collection : null;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropertyKey
    {
        public Guid Format;
        public uint Id;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct PropVariant
    {
        public ushort Type;
        private readonly ushort _r1, _r2, _r3;
        public nint Pointer;
        private readonly nint _rest;
    }

    [ComImport, Guid("77F10CF0-3DB5-4966-B520-B7C54FD35ED6")]
    private class DestinationList;

    [ComImport, Guid("2D3468C1-36A7-43B6-AC24-D3F02FD9607A")]
    private class ObjectCollection;

    [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
    private class ShellLink;

    [ComImport, Guid("6332DEBF-87B5-4670-90C0-5E57B408A49E"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface ICustomDestinationList
    {
        void SetAppID([MarshalAs(UnmanagedType.LPWStr)] string id);
        void BeginList(out uint slots, ref Guid id, [MarshalAs(UnmanagedType.IUnknown)] out object removed);
        void AppendCategory([MarshalAs(UnmanagedType.LPWStr)] string name, IObjectArray items);
        void AppendKnownCategory(int category);
        void AddUserTasks(IObjectArray tasks);
        void CommitList();
    }

    [ComImport, Guid("92CA9DCD-5622-4BBA-A805-5E9F541BD8C9"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IObjectArray
    {
        void GetCount(out uint count);
        void GetAt(uint index, ref Guid id, [MarshalAs(UnmanagedType.IUnknown)] out object item);
    }

    [ComImport, Guid("5632B1A4-E38A-400A-928A-D4CD63230295"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IObjectCollection
    {
        void GetCount(out uint count);
        void GetAt(uint index, ref Guid id, [MarshalAs(UnmanagedType.IUnknown)] out object item);
        void AddObject([MarshalAs(UnmanagedType.IUnknown)] object item);
    }

    [ComImport, Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IPropertyStore
    {
        void GetCount(out uint count);
        void GetAt(uint index, out PropertyKey key);
        void GetValue(ref PropertyKey key, out PropVariant value);
        void SetValue(ref PropertyKey key, ref PropVariant value);
        void Commit();
    }

    [ComImport, Guid("000214F9-0000-0000-C000-000000000046"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IShellLinkW
    {
        void GetPath(nint path, int size, nint find, uint flags);
        void GetIDList(out nint list);
        void SetIDList(nint list);
        void GetDescription(nint text, int size);
        void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string text);
        void GetWorkingDirectory(nint path, int size);
        void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string path);
        void GetArguments(nint text, int size);
        void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string text);
        void GetHotkey(out ushort key);
        void SetHotkey(ushort key);
        void GetShowCmd(out int command);
        void SetShowCmd(int command);
        void GetIconLocation(nint path, int size, out int index);
        void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string path, int index);
        void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string path, uint reserved);
        void Resolve(nint window, uint flags);
        void SetPath([MarshalAs(UnmanagedType.LPWStr)] string path);
    }
}
