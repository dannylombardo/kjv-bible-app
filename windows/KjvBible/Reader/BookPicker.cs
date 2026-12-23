using KjvBible.Core;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Windows.System;

namespace KjvBible.Reader;

/// <summary>Picks a chapter: type a reference, or click a book and then a chapter.</summary>
public static class BookPicker
{
    public static Flyout Create(Func<ChapterRef> current, Action<int> go)
    {
        var body = new Grid { Width = 640 };
        var flyout = new Flyout { Content = body, ShouldConstrainToRootBounds = false };
        flyout.FlyoutPresenterStyle = new Style(typeof(FlyoutPresenter))
        {
            Setters = { new Setter(FrameworkElement.MaxWidthProperty, 720), new Setter(FrameworkElement.MaxHeightProperty, 760) },
        };

        void Pick(int verseId)
        {
            flyout.Hide();
            go(verseId);
        }

        flyout.Opening += (_, _) => ShowBooks();

        void ShowBooks()
        {
            var here = current();
            var box = new TextBox { PlaceholderText = "Type a passage, such as Romans 8 or ps 23:1" };
            AutomationProperties.SetName(box, "Go to a passage");
            box.KeyDown += (_, e) =>
            {
                if (e.Key != VirtualKey.Enter || App.Bible.ParseReference(box.Text) is not { } id) return;
                e.Handled = true;
                Pick(id);
            };
            var grids = new[] { ("Old Testament", 0), ("New Testament", 1) }.Select(t => Ui.Column(4, Ui.Text(t.Item1, "Caption"),
                new CardGrid(116, App.Bible.Books.Where(b => b.Testament == t.Item2).Select(b => Cell(b.Name, b.Id == here.Book, () =>
                {
                    if (b.Chapters == 1) Pick(Ref.Verse(b.Id, 1, 0));
                    else ShowChapters(b);
                }))) { Spacing = 2 })).ToArray();
            Show(Ui.Column(12, box, grids[0], grids[1]));
            box.Loaded += (_, _) => box.Focus(FocusState.Programmatic);
        }

        void ShowChapters(Book book)
        {
            var here = current();
            var back = Ui.IconButton(Glyph.Previous, "All books", ShowBooks);
            Show(Ui.Column(12, Ui.Row(8, back, Ui.Text(book.Name, "Subtitle")),
                new CardGrid(52, Enumerable.Range(1, book.Chapters).Select(c =>
                    Cell(c.ToString(), here == new ChapterRef(book.Id, c), () => Pick(Ref.Verse(book.Id, c, 0))))) { Spacing = 4 }));
        }

        void Show(UIElement content)
        {
            body.Children.Clear();
            body.Children.Add(content);
            Ui.FadeIn(content);
        }

        return flyout;
    }

    private static Button Cell(string text, bool current, Action click)
    {
        var b = new Button
        {
            Content = new TextBlock { Text = text, TextTrimming = TextTrimming.CharacterEllipsis },
            Style = Ui.Style(current ? "AccentButtonStyle" : "QuietButton"),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = text.Length <= 3 ? HorizontalAlignment.Center : HorizontalAlignment.Left,
            Padding = new Thickness(8, 6, 8, 6),
        };
        AutomationProperties.SetName(b, text);
        b.Click += (_, _) => click();
        return b;
    }
}
