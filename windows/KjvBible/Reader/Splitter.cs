using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Windows.System;

namespace KjvBible.Reader;

/// <summary>The edge between two panes, dragged with the mouse or moved with the arrow keys.</summary>
public sealed partial class Splitter : UserControl
{
    public Splitter(Action<double> move, Action done)
    {
        Content = new Grid { Width = 6, Background = new Microsoft.UI.Xaml.Media.SolidColorBrush(Microsoft.UI.Colors.Transparent) };
        ProtectedCursor = InputSystemCursor.Create(InputSystemCursorShape.SizeWestEast);
        IsTabStop = true;
        AutomationProperties.SetName(this, "Resize the study pane");
        double last = 0;
        PointerPressed += (_, e) =>
        {
            last = e.GetCurrentPoint(null).Position.X;
            CapturePointer(e.Pointer);
        };
        PointerMoved += (_, e) =>
        {
            if (PointerCaptures is not { Count: > 0 }) return;
            var x = e.GetCurrentPoint(null).Position.X;
            move(x - last);
            last = x;
        };
        PointerReleased += (_, e) =>
        {
            ReleasePointerCapture(e.Pointer);
            done();
        };
        KeyDown += (_, e) =>
        {
            if (e.Key is not (VirtualKey.Left or VirtualKey.Right)) return;
            e.Handled = true;
            move(e.Key == VirtualKey.Left ? -20 : 20);
            done();
        };
    }
}
