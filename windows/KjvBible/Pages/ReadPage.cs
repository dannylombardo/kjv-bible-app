using KjvBible.Core;
using KjvBible.Platform;
using KjvBible.Reader;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace KjvBible.Pages;

/// <summary>The reader: passages open in tabs, like documents.</summary>
public sealed partial class ReadPage : AppPage
{
    private readonly TabView _tabs = new()
    {
        TabWidthMode = TabViewWidthMode.SizeToContent, CanReorderTabs = true, CanDragTabs = true, IsAddTabButtonVisible = true,
        VerticalAlignment = VerticalAlignment.Stretch, Background = new SolidColorBrush(Microsoft.UI.Colors.Transparent),
    };
    private bool _restored;

    public ReadPage()
    {
        Content = _tabs;
        _tabs.AddTabButtonClick += (_, _) => NewTab();
        _tabs.TabCloseRequested += (_, e) => Close(e.Tab);
        _tabs.TabDroppedOutside += (_, e) =>
        {
            // Dragging a tab off the window opens the passage in its own window.
            new ReaderWindow(((ReaderView)e.Tab.Content).Position).Activate();
            Close(e.Tab);
        };
        _tabs.SelectionChanged += (_, _) => { if (_tabs.SelectedItem != null) Remember(); };
    }

    // Until the tab strip is on screen, it knows the selected tab only by its number.
    public ReaderView Active => (ReaderView)((TabViewItem)(_tabs.SelectedItem ?? _tabs.TabItems[Math.Max(_tabs.SelectedIndex, 0)])).Content;
    public int CurrentVerse => Active.Position;

    public override void Show(Route route)
    {
        var (verse, newTab) = ((ReadRoute)route).VerseId is var id && id > 0 ? (id, ((ReadRoute)route).NewTab) : (0, false);
        if (!_restored)
        {
            _restored = true;
            var saved = App.Settings.Tabs.Where(v => App.Bible.Book(Ref.Book(v)) != null).ToList();
            var active = Math.Clamp(App.Settings.ActiveTab, 0, Math.Max(0, saved.Count - 1));
            foreach (var v in saved) Add(v, select: false);
            if (saved.Count == 0) Add(App.Settings.LastVerse, select: true);
            else _tabs.SelectedItem = _tabs.TabItems[active];
        }
        if (verse == 0) return;
        if (newTab) Add(verse, select: true);
        else Active.Go(verse);
    }

    private void Add(int verse, bool select)
    {
        var view = new ReaderView();
        var tab = new TabViewItem { Header = App.Bible.Label(Ref.ChapterOf(verse)), Content = view, IconSource = new FontIconSource { Glyph = Glyph.Read } };
        view.TitleChanged += v =>
        {
            tab.Header = v.Title;
            Remember();
        };
        _tabs.TabItems.Add(tab);
        // Verse 1 is the top of the chapter; anything further is where the reader left off.
        view.Go(Ref.Number(verse) <= 1 ? Ref.Verse(Ref.Book(verse), Ref.Chapter(verse), 0) : verse);
        if (select) _tabs.SelectedItem = tab;
    }

    public void NewTab() => Add(Ref.Verse(Active.Chapter.Book, Active.Chapter.Chapter, 0), select: true);

    public void CloseTab() => Close((TabViewItem)_tabs.SelectedItem);

    private void Close(TabViewItem tab)
    {
        if (_tabs.TabItems.Count == 1) Active.Go(Ref.Verse(Active.Chapter.Book, Active.Chapter.Chapter, 0));
        else _tabs.TabItems.Remove(tab);
        Remember();
    }

    public void NextTab(int by)
    {
        var n = _tabs.TabItems.Count;
        _tabs.SelectedIndex = (_tabs.SelectedIndex + by + n) % n;
    }

    /// <summary>Saves the open tabs, the place to continue from and the recent chapters.</summary>
    public void Remember()
    {
        if (_tabs.SelectedItem == null || Active.Chapter.Book == 0) return;
        var s = App.Settings;
        s.Tabs = _tabs.TabItems.Cast<TabViewItem>().Select(t => (ReaderView)t.Content).Where(v => v.Chapter.Book > 0).Select(v => v.Position).ToList();
        s.ActiveTab = _tabs.SelectedIndex;
        s.LastVerse = Active.Position;
        var chapter = Ref.Verse(Active.Chapter.Book, Active.Chapter.Chapter, 0);
        var changed = s.Recent.FirstOrDefault() != chapter;
        if (changed) s.Recent = [chapter, .. s.Recent.Where(r => r != chapter).Take(7)];
        s.Save();
        if (changed) TaskbarJumpList.Update(s.Recent.Select(r => (App.Bible.Label(r), $"read/{r}")).ToList());
    }
}
