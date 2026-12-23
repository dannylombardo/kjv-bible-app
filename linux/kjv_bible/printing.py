"""Prints a chapter, set like a book page."""

from gi.repository import Gtk, Pango, PangoCairo

from .bible import heading_words, vid
from .ui import esc


def print_chapter(win, book, chapter):
    bible, s = win.bible, win.settings
    title = bible.label(vid(book, chapter, 0))
    marks = bible.markup(book, chapter)
    parts = []
    for v in bible.chapter(book, chapter):
        words = [f"<i>{esc(t.word)}</i>" if t.italic and s.get_boolean("italics") else esc(t.word) for t in marks.get(v.id, [])] or [esc(v.text)]
        n = heading_words(v)
        if n:  # a psalm's title goes above its first verse
            parts.append(f"<i>{' '.join(map(esc, v.text.split()[:n]))}</i>")
            words = words[n:]
        parts.append(f'<span size="60%" rise="3000" weight="bold">{v.verse}</span>\u2009{" ".join(words)}')
    state = {}
    op = Gtk.PrintOperation(job_name=title, embed_page_setup=True)
    page = Gtk.PageSetup()
    for side in (page.set_top_margin, page.set_bottom_margin, page.set_left_margin, page.set_right_margin):
        side(20, Gtk.Unit.MM)
    op.set_default_page_setup(page)

    def begin(op, ctx):
        layout = ctx.create_pango_layout()
        size = min(14, max(9, s.get_double("font-size") * 0.75))
        layout.set_font_description(Pango.FontDescription(f"{s.get_string('font')}, serif {size}"))
        layout.set_width(int(ctx.get_width() * Pango.SCALE))
        layout.set_justify(True)
        layout.set_spacing(int(size * 0.3 * Pango.SCALE))
        layout.set_markup((" " if s.get_boolean("paragraphs") else "\n").join(parts), -1)
        head = ctx.create_pango_layout()
        head.set_font_description(Pango.FontDescription("Literata 20"))
        head.set_text(title)
        top = head.get_pixel_size()[1] + 16
        pages, start, room = [], 0, ctx.get_height() - top
        it, i, y0 = layout.get_iter(), 0, 0
        while True:
            _, r = it.get_line_extents()
            bottom = (r.y + r.height) / Pango.SCALE
            if bottom - y0 > room:
                pages.append((start, i, y0))
                start, y0, room = i, r.y / Pango.SCALE, ctx.get_height()
            i += 1
            if not it.next_line():
                break
        pages.append((start, i, y0))
        state.update(layout=layout, head=head, top=top, pages=pages)
        op.set_n_pages(len(pages))

    def draw(_op, ctx, n):
        cr = ctx.get_cairo_context()
        first, last, y0 = state["pages"][n]
        shift = 0
        if n == 0:
            PangoCairo.show_layout(cr, state["head"])
            shift = state["top"]
        it, i = state["layout"].get_iter(), 0
        while True:
            if first <= i < last:
                _, r = it.get_line_extents()
                cr.move_to(r.x / Pango.SCALE, it.get_baseline() / Pango.SCALE - y0 + shift)
                PangoCairo.show_layout_line(cr, it.get_line_readonly())
            i += 1
            if not it.next_line():
                break

    op.connect("begin-print", begin)
    op.connect("draw-page", draw)
    try:
        op.run(Gtk.PrintOperationAction.PRINT_DIALOG, win)
    except Exception as e:  # GLib.Error from the print system
        win.toast(f"Could not print: {e}")
