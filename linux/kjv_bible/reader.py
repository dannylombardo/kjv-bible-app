"""The Bible text: one chapter in a text view, and the tabbed page around it."""

from __future__ import annotations

from bisect import bisect_right

from gi.repository import Adw, Gdk, Gio, GLib, GObject, Gtk, Pango

from . import ui
from .bible import book_of, chapter_of, heading_words, short_strong, verse_of, vid, year_label
from .listen import ListenBar
from .study import StudyPane, VerseActions
from .themes import HIGHLIGHTS

TEXT_KEYS = ("font", "font-size", "font-weight", "line-height", "letter-spacing", "verse-spacing", "paragraphs", "justify",
             "verse-numbers", "drop-cap", "red-letters", "italics", "strongs")


class ChapterView(Gtk.ScrolledWindow):
    """One chapter. Click a verse to select it, drag to select words, right-click for everything else."""

    __gtype_name__ = "KjvChapterView"
    __gsignals__ = {
        "selection-changed": (GObject.SignalFlags.RUN_FIRST, None, ()),
        "navigate": (GObject.SignalFlags.RUN_FIRST, None, (int,)),
    }

    def __init__(self, win, book, chapter):
        # The scroll bar never hides: its length tells how long the chapter is.
        super().__init__(hscrollbar_policy=Gtk.PolicyType.NEVER, vscrollbar_policy=Gtk.PolicyType.ALWAYS, overlay_scrolling=False, css_classes=["reader"], vexpand=True, hexpand=True)
        self.win, self.bible, self.settings, self.theme = win, win.bible, win.settings, win.theme
        self.book, self.chapter = book, chapter
        self.selected: list[int] = []
        self.reading = 0  # the verse being read aloud
        self.clicked_word = None  # (verse, Token)
        self._starts, self._words, self._press = [], [], None
        self.text = Gtk.TextView(editable=False, cursor_visible=False, wrap_mode=Gtk.WrapMode.WORD_CHAR, top_margin=28, bottom_margin=90)
        self.text.update_property([Gtk.AccessibleProperty.LABEL], ["Bible text"])
        self.set_child(self.text)
        self.buffer = self.text.get_buffer()

        click = Gtk.GestureClick(button=0, propagation_phase=Gtk.PropagationPhase.CAPTURE)
        click.connect("pressed", self._pressed)
        click.connect("released", self._released)
        self.text.add_controller(click)
        keys = Gtk.EventControllerKey(propagation_phase=Gtk.PropagationPhase.CAPTURE)
        keys.connect("key-pressed", self._key)
        self.text.add_controller(keys)
        motion = Gtk.EventControllerMotion()
        motion.connect("motion", self._motion)
        self.text.add_controller(motion)
        self.popover = None
        self.render()

    def do_size_allocate(self, width, height, baseline):
        width_left = width - self.get_vscrollbar().measure(Gtk.Orientation.HORIZONTAL, -1)[1]
        margin = max(22, (width_left - self.settings.get_int("page-width")) // 2)
        if margin != self.text.get_left_margin():
            self.text.set_left_margin(margin)
            self.text.set_right_margin(margin)
        Gtk.ScrolledWindow.do_size_allocate(self, width, height, baseline)
        if self.popover:
            self.popover.present()

    # ------------------------------------------------------------------ Drawing the chapter

    def _tag(self, **props):
        tag = self.buffer.create_tag(None, **props)
        return tag

    def _make_tags(self):
        s, t = self.settings, self.theme
        size = s.get_double("font-size")
        table = self.buffer.get_tag_table()
        old = []
        table.foreach(lambda tag: old.append(tag))
        for tag in old:
            table.remove(tag)
        em = size * Pango.SCALE
        # Line height is set in ems, but the text view wants a multiple of the font's own height, which varies a lot.
        font = Pango.FontDescription(f"{s.get_string('font')}, serif {size}")
        metrics = self.get_pango_context().get_metrics(font, None)
        dpi = self.get_settings().get_property("gtk-xft-dpi") / 1024
        natural = (metrics.get_height() or 1.4 * em * dpi / 72) / (em * dpi / 72)
        base = dict(family=f"{s.get_string('font')}, serif", weight=s.get_int("font-weight"), size_points=size)
        self.t_body = self._tag(**base, line_height=s.get_double("line-height") / natural, letter_spacing=int(em * s.get_double("letter-spacing")),
                                justification=Gtk.Justification.FILL if s.get_boolean("justify") else Gtk.Justification.LEFT)
        self.t_verse = self._tag(pixels_below_lines=s.get_int("verse-spacing"))
        self.t_book = self._tag(family="Inter, sans", weight=600, size_points=10.5, letter_spacing=3 * Pango.SCALE, foreground=t.accent,
                                justification=Gtk.Justification.CENTER)
        self.t_number = self._tag(family="Literata, serif", weight=300, size_points=40, justification=Gtk.Justification.CENTER)
        self.t_center = self._tag(justification=Gtk.Justification.CENTER, pixels_below_lines=20)
        self.t_title = self._tag(family=f"{s.get_string('font')}, serif", style=Pango.Style.ITALIC, size_points=size * 0.88, foreground=t.muted,
                                 justification=Gtk.Justification.CENTER, pixels_above_lines=2, pixels_below_lines=int(size))
        self.t_num = self._tag(scale=0.62, weight=700, rise=int(em * 0.36), foreground=t.accent)
        self.t_cap = self._tag(scale=2.3, weight=600, foreground=t.accent, line_height=0.9)
        self.t_red = self._tag(foreground=t.red)
        self.t_italic = self._tag(style=Pango.Style.ITALIC)
        self.t_strong = self._tag(scale=0.55, weight=500, rise=int(em * 0.36), foreground=t.muted)
        paragraphs = s.get_boolean("paragraphs")
        prop = "background_rgba" if paragraphs else "paragraph_background_rgba"
        self.t_marks = [self._tag(**{prop: t.highlight(i)}) for i in range(len(HIGHLIGHTS))]
        self.t_reading = self._tag(**{prop: t.tint(0.11)})
        self.t_selected = self._tag(**{prop: t.tint(0.20)})

    def render(self, keep=False):
        """Rebuilds the text. With keep, the verse at the top of the page stays there."""
        top = self.top_verse() if keep else 0
        b = self.buffer
        b.set_text("")
        self._make_tags()
        s = self.settings
        verses, markup = self.bible.chapter(self.book, self.chapter), self.bible.markup(self.book, self.chapter)
        lo = vid(self.book, self.chapter, 0)
        noted = self.win.user.noted_verses(lo, lo + 999)
        placed = self.bible.verses_with_places(self.book, self.chapter)
        show_num, drop_cap = s.get_boolean("verse-numbers"), s.get_boolean("drop-cap")
        red, italics, strongs, paragraphs = (s.get_boolean(k) for k in ("red-letters", "italics", "strongs", "paragraphs"))
        self._starts, self._words = [], []

        it = b.get_start_iter()
        add = b.insert_with_tags
        add(it, self.bible.book(self.book).name.upper() + "\n", self.t_book)
        add(it, f"{self.chapter}\n", self.t_number)
        self._insert_links(it)

        b.begin_irreversible_action()
        for v in verses:
            tokens = markup.get(v.id) or []
            title = heading_words(v)
            if title:
                add(it, "\u200e", self.t_title)  # left to right, even when the title opens with a Hebrew letter, as in Psalm 119
            for i, t in enumerate(tokens[:title]):  # a psalm's title stands above its first verse
                at = it.get_offset()
                add(it, t.word, self.t_title)
                self._words.append((at, it.get_offset(), v.id, t))
                add(it, "\n" if i == title - 1 else " ", self.t_title)
            tokens = tokens[title:]
            start = it.get_offset()
            self._starts.append((start, v.id))
            cap = drop_cap and v.verse == 1
            if show_num and not cap:
                add(it, f"{v.verse}\u2009", self.t_num)
            for i, t in enumerate(tokens):
                if i:
                    b.insert(it, " ")
                tags = []
                if red and t.red:
                    tags.append(self.t_red)
                if italics and t.italic:
                    tags.append(self.t_italic)
                at = it.get_offset()
                if cap and i == 0:
                    add(it, t.word[0], self.t_cap)
                    add(it, t.word[1:], *tags)
                else:
                    add(it, t.word, *tags)
                self._words.append((at, it.get_offset(), v.id, t))
                if strongs and t.strongs:
                    add(it, "\u2060" + "\u00a0".join(map(short_strong, t.strongs)), self.t_strong)
            if v.id in self.win.user.bookmarks:
                self._insert_mark(it, "kjv-bookmark-filled-symbolic", "Bookmarked", None, "accent")
            if v.id in noted:
                self._insert_mark(it, "kjv-note-symbolic", "Open note", lambda x=v.id: self.win.open_note_for(x))
            if v.verse in placed:
                self._insert_mark(it, "kjv-pin-symbolic", "Show the places in this verse", lambda x=v.id: self.win.go("atlas", ("verse", x)))
            b.insert(it, "  " if paragraphs else "\n")
            end = it.get_offset()
            lo_it, hi_it = b.get_iter_at_offset(start), b.get_iter_at_offset(end)
            b.apply_tag(self.t_body, lo_it, hi_it)
            if not paragraphs:
                b.apply_tag(self.t_verse, lo_it, hi_it)
            it = b.get_iter_at_offset(end)
        b.end_irreversible_action()
        self._end = it.get_offset()
        # The tags made first win least, so the body style never covers a red letter or a verse number.
        self.t_body.set_priority(0)
        self.paint()
        if top:
            self.scroll_to(top)

    def _insert_links(self, it):
        """What happened in this chapter, and the journeys that pass through it."""
        b = self.buffer
        events = self.bible.timeline_for_chapter(self.book, self.chapter)
        events = [e for e in events if e.kind == "event"] or events
        journeys = self.bible.journeys_for_chapter(self.book, self.chapter)
        if events or journeys:
            chips = []
            if events:
                e = events[0]
                chips.append(ui.chip(f"{year_label(e.start)} · {e.title}", lambda: self.win.go("timeline", e.id), "kjv-timeline-symbolic", "Show on the timeline"))
            for j in journeys[:2]:
                chips.append(ui.chip(j.name, lambda j=j: self.win.go("atlas", ("journey", j.id)), "kjv-route-symbolic", "Show the journey on the map"))
            anchor = b.create_child_anchor(it)
            box = ui.hbox(*chips, spacing=8)
            self.text.add_child_at_anchor(box, anchor)
            box.set_size_request(min(560, box.measure(Gtk.Orientation.HORIZONTAL, -1)[1]), -1)  # text views give only the minimum
        at = it.get_offset()
        b.insert(it, "\n")
        b.apply_tag(self.t_center, b.get_iter_at_offset(max(0, at - 1)), it)

    def _insert_mark(self, it, icon, tip, on_click, *classes):
        self.buffer.insert(it, "\u00a0")
        anchor = self.buffer.create_child_anchor(it)
        image = Gtk.Image(icon_name=icon, pixel_size=14, css_classes=list(classes) or ["dim-label"], tooltip_text=tip, valign=Gtk.Align.CENTER)
        if on_click:
            child = Gtk.Button(child=image, css_classes=["flat", "inline-mark"], tooltip_text=tip, cursor=Gdk.Cursor.new_from_name("pointer"))
            child.connect("clicked", lambda *_: on_click())
        else:
            child = image
        self.text.add_child_at_anchor(child, anchor)

    def _bounds(self, v):
        i = next((i for i, (_, x) in enumerate(self._starts) if x == v), None)
        if i is None:
            return None
        end = self._starts[i + 1][0] if i + 1 < len(self._starts) else self._end
        return self.buffer.get_iter_at_offset(self._starts[i][0]), self.buffer.get_iter_at_offset(end - 1)

    def paint(self):
        """Highlights and the selection, without rebuilding the text."""
        b = self.buffer
        lo, hi = b.get_bounds()
        for tag in (*self.t_marks, self.t_reading, self.t_selected):
            b.remove_tag(tag, lo, hi)
        for _, v in self._starts:
            color = self.win.user.highlights.get(v)
            if color is not None and v not in self.selected:
                b.apply_tag(self.t_marks[color % len(self.t_marks)], *self._bounds(v))
        if self.reading and (r := self._bounds(self.reading)):
            b.apply_tag(self.t_reading, *r)
        for v in self.selected:
            if r := self._bounds(v):
                b.apply_tag(self.t_selected, *r)

    def read_along(self, v):
        """Marks the verse being read aloud and keeps it in sight, unless the reader has scrolled away from it."""
        if v == self.reading:
            return
        before, self.reading = self.reading, v
        self.paint()
        if v and (not before or self._in_sight(before)) and not self._in_sight(v, whole=True):
            self.scroll_to(v)

    def _in_sight(self, v, whole=False):
        r = self._bounds(v)
        if not r:
            return False
        page = self.text.get_visible_rect()
        top, last = self.text.get_iter_location(r[0]), self.text.get_iter_location(r[1])
        if whole:
            return top.y >= page.y and last.y + last.height <= page.y + page.height
        return top.y < page.y + page.height and last.y + last.height > page.y

    # ------------------------------------------------------------------ Position

    def top_verse(self) -> int:
        if not self._starts or self.get_vadjustment().get_value() < 4:
            return 0
        _, y = self.text.window_to_buffer_coords(Gtk.TextWindowType.WIDGET, 0, 8)
        it, _ = self.text.get_line_at_y(y)
        i = bisect_right([s for s, _ in self._starts], it.get_offset()) - 1
        return self._starts[i][1] if i >= 0 else 0

    def scroll_to(self, v):
        r = self._bounds(v)
        if not r:
            return
        mark = self.buffer.create_mark(None, r[0], True)
        # Text views lay out their lines when idle, so scroll again once the heights are known.
        self.text.scroll_to_mark(mark, 0, True, 0, 0.25)
        GLib.timeout_add(60, lambda: (self.text.scroll_to_mark(mark, 0, True, 0, 0.25), self.buffer.delete_mark(mark), False)[2])

    # ------------------------------------------------------------------ Selecting

    def select(self, ids, word=None):
        self.selected = sorted(ids)
        self.clicked_word = word
        self.paint()
        self.emit("selection-changed")

    def _verse_at(self, x, y):
        """The verse and word under a point of the text view, or (None, None)."""
        bx, by = self.text.window_to_buffer_coords(Gtk.TextWindowType.WIDGET, int(x), int(y))
        ok, it = self.text.get_iter_at_location(bx, by)
        if not ok:
            # Beside or below the last word of a line: still that verse, as long as the line is really there.
            line, top = self.text.get_line_at_y(by)
            _, height = self.text.get_line_yrange(line)
            if by > top + height or not self._starts or line.get_offset() < self._starts[0][0]:
                return None, None
            it = line
        offset = it.get_offset()
        i = bisect_right([s for s, _ in self._starts], offset) - 1
        if i < 0 or offset > self._end:
            return None, None
        word = None
        if ok:
            j = bisect_right([w[0] for w in self._words], offset) - 1
            if j >= 0 and self._words[j][0] <= offset < self._words[j][1]:
                word = (self._words[j][2], self._words[j][3])
        return self._starts[i][1], word

    def _pressed(self, gesture, n, x, y):
        self._press = (x, y)
        if gesture.get_current_button() == Gdk.BUTTON_SECONDARY:
            gesture.set_state(Gtk.EventSequenceState.CLAIMED)
            v, word = self._verse_at(x, y)
            if v:
                if v not in self.selected:
                    self.select([v], word)
                self.context_menu(x, y)

    def _released(self, gesture, n, x, y):
        if gesture.get_current_button() != Gdk.BUTTON_PRIMARY or not self._press:
            return
        px, py = self._press
        self._press = None
        if abs(px - x) + abs(py - y) > 6 or n > 1:
            return  # dragging or double-clicking selects words, as in any text
        v, word = self._verse_at(x, y)
        state = gesture.get_current_event_state()
        if v is None:
            if self.selected:
                self.select([])
        elif state & Gdk.ModifierType.SHIFT_MASK and self.selected:
            a, z = sorted((self.selected[0], v))
            self.select(range(a, z + 1), word)
        elif state & Gdk.ModifierType.CONTROL_MASK:
            self.select(set(self.selected) ^ {v}, word)
        elif self.selected == [v] and (word is None or word == self.clicked_word):
            self.select([])
        else:
            self.select([v], word)

    def _motion(self, _c, x, y):
        v, _ = self._verse_at(x, y)
        self.text.set_cursor_from_name("text" if v else "default")

    def _key(self, _c, key, _code, state):
        if state & (Gdk.ModifierType.CONTROL_MASK | Gdk.ModifierType.ALT_MASK):
            return False
        adj = self.get_vadjustment()
        shift = state & Gdk.ModifierType.SHIFT_MASK
        if key == Gdk.KEY_Left:
            self.emit("navigate", -1)
        elif key == Gdk.KEY_Right:
            self.emit("navigate", 1)
        elif key == Gdk.KEY_Escape and self.selected:
            self.select([])
        elif key in (Gdk.KEY_Down, Gdk.KEY_Up) and shift:
            self._move_selection(1 if key == Gdk.KEY_Down else -1)
        elif key == Gdk.KEY_Down:
            adj.set_value(adj.get_value() + 60)
        elif key == Gdk.KEY_Up:
            adj.set_value(adj.get_value() - 60)
        elif key in (Gdk.KEY_space, Gdk.KEY_Page_Down, Gdk.KEY_Page_Up):
            up = key == Gdk.KEY_Page_Up or shift
            at_end = adj.get_value() + adj.get_page_size() >= adj.get_upper() - 2
            if not up and at_end:
                self.emit("navigate", 1)  # keep reading into the next chapter
            else:
                adj.set_value(adj.get_value() + adj.get_page_size() * (-0.9 if up else 0.9))
        elif key == Gdk.KEY_Home:
            adj.set_value(0)
        elif key == Gdk.KEY_End:
            adj.set_value(adj.get_upper())
        elif key == Gdk.KEY_Menu and self.selected:
            r = self.text.get_iter_location(self._bounds(self.selected[0])[0])
            self.context_menu(*self.text.buffer_to_window_coords(Gtk.TextWindowType.WIDGET, r.x, r.y + r.height))
        else:
            return False
        return True

    def _move_selection(self, by):
        ids = [v for _, v in self._starts]
        if not ids:
            return
        if self.selected:
            i = max(0, min(len(ids) - 1, ids.index(self.selected[0 if by < 0 else -1]) + by))
        else:
            i = ids.index(self.top_verse()) if self.top_verse() else 0
        self.select([ids[i]])
        self.text.scroll_to_iter(self._bounds(ids[i])[0], 0.12, False, 0, 0)

    def context_menu(self, x, y):
        menu = Gio.Menu()
        marks = Gio.Menu()
        item = Gio.MenuItem()
        item.set_attribute_value("custom", GLib.Variant("s", "swatches"))
        marks.append_item(item)
        menu.append_section(self.bible.selection_label(self.selected), marks)
        copy = Gio.Menu()
        copy.append("_Copy", "reader.copy")
        copy.append("_Bookmark", "reader.bookmark")
        copy.append("Write a _Note", "reader.note")
        copy.append("_Listen From Here", "reader.listen")
        menu.append_section(None, copy)
        more = Gio.Menu()
        more.append("Compare _Versions", "reader.compare")
        if self.bible.places_for(self.book, self.chapter, verse_of(self.selected[0])):
            more.append("Show on _Map", "reader.map")
        more.append("_Ask About This", "reader.ask")
        menu.append_section(None, more)
        if self.popover:
            self.popover.unparent()
        self.popover = Gtk.PopoverMenu.new_from_model_full(menu, Gtk.PopoverMenuFlags.NESTED)
        self.popover.set_has_arrow(False)
        self.popover.set_halign(Gtk.Align.START)
        self.popover.set_parent(self)
        swatches = VerseActions.swatches(self.win, lambda: self.selected, self.popover.popdown)
        swatches.set_margin_start(10)
        swatches.set_margin_end(10)
        self.popover.add_child(swatches, "swatches")
        r = Gdk.Rectangle()
        r.x, r.y = int(x), int(y)
        self.popover.set_pointing_to(r)
        self.popover.popup()


class ReaderPage(Adw.Bin):
    name = "reader"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible, self.settings = win, win.bible, win.settings
        self._quiet = False
        bar = ui.header(win)
        self.nav_button = Gtk.MenuButton(always_show_arrow=False, css_classes=["flat"], tooltip_text="Choose a chapter (Ctrl+L)")
        self.nav_label = Gtk.Label(css_classes=["title"], ellipsize=Pango.EllipsizeMode.END)
        self.nav_button.set_child(ui.hbox(self.nav_label, Gtk.Image(icon_name="pan-down-symbolic"), spacing=4))
        self.navigator = Navigator(self)
        self.nav_button.set_popover(self.navigator)
        self.prev = ui.button(icon="kjv-left-symbolic", tooltip="Previous chapter (←)", on_click=lambda: self.step(-1))
        self.next = ui.button(icon="kjv-right-symbolic", tooltip="Next chapter (→)", on_click=lambda: self.step(1))
        bar.set_title_widget(ui.hbox(self.prev, self.nav_button, self.next, spacing=2, css_classes=["flat"]))
        self.pane_toggle = Gtk.ToggleButton(icon_name="kjv-pane-symbolic", tooltip_text="Study pane (F9)")
        self.style_button = Gtk.MenuButton(icon_name="kjv-text-symbolic", tooltip_text="Text style", popover=StylePopover(win))
        self.tools = ui.Tools(bar, self.pane_toggle, self.style_button)
        self.search = ui.button(icon="system-search-symbolic", tooltip="Search the Bible (Ctrl+F)", action_name="win.search")
        bar.pack_end(self.search)
        self.listen_button = ui.button(icon="audio-headphones-symbolic", tooltip="Listen (Ctrl+Shift+L)", on_click=self.listen)
        bar.pack_start(self.listen_button)

        self.tabs = Adw.TabView()
        self.tabs.connect("notify::selected-page", lambda *_: self._tab_changed())
        self.tabs.connect("close-page", self._close_tab)
        self.tabs.connect("create-window", lambda *_: None)
        tabbar = Adw.TabBar(view=self.tabs, autohide=True)

        self.actions_bar = VerseActions(win, self.selected_verses)
        self.actions_bar.add_css_class("kjv-floating")
        self.revealer = Gtk.Revealer(child=self.actions_bar, transition_type=Gtk.RevealerTransitionType.SLIDE_UP,
                                     halign=Gtk.Align.CENTER, valign=Gtk.Align.END, margin_bottom=18, can_target=True)
        overlay = Gtk.Overlay(child=self.tabs)
        overlay.add_overlay(self.revealer)
        self.listen_bar = ListenBar(win, self.show_reading)
        self._read = None  # the chapter that was being read a moment ago
        win.narrator.connect("changed", lambda *_: self._narrated())

        self.pane = StudyPane(win, self)
        self.split = Adw.OverlaySplitView(sidebar_position=Gtk.PackType.END, sidebar=self.pane, content=overlay,
                                          min_sidebar_width=340, max_sidebar_width=390, sidebar_width_fraction=0.36)
        self.set_narrow(False)
        self.split.bind_property("show-sidebar", self.pane_toggle, "active", GObject.BindingFlags.BIDIRECTIONAL | GObject.BindingFlags.SYNC_CREATE)
        self.split.connect("notify::show-sidebar", lambda *_: self._selection_changed())
        view = ui.page(bar, self.split, tabbar)
        view.add_bottom_bar(self.listen_bar)
        view.add_bottom_bar(self.tools.row)
        self.set_child(view)

        self._add_actions()
        self._restyle_id = 0
        for key in TEXT_KEYS:
            self.settings.connect(f"changed::{key}", lambda *_: self.restyle())
        self.settings.connect("changed::page-width", lambda *_: [v.queue_allocate() for v in self.views()])
        win.theme.listeners.append(self.restyle)
        win.user.connect("marks-changed", lambda *_: self.restyle())
        win.user.connect("notes-changed", lambda *_: self.restyle())
        self._restore_tabs()

    def set_narrow(self, narrow):
        """In a narrow window the study pane slides over the text, and only when asked for."""
        self.search.set_visible(not narrow)
        self.tools.set_narrow(narrow)
        self.split.set_collapsed(narrow)
        if narrow:
            Gio.Settings.unbind(self.split, "show-sidebar")
            self.split.set_show_sidebar(False)
        else:
            self.settings.bind("study-pane", self.split, "show-sidebar", Gio.SettingsBindFlags.DEFAULT)

    # ------------------------------------------------------------------ Tabs

    def views(self):
        return [self.tabs.get_nth_page(i).get_child() for i in range(self.tabs.get_n_pages())]

    @property
    def view(self) -> ChapterView | None:
        p = self.tabs.get_selected_page()
        return p.get_child() if p else None

    def _restore_tabs(self):
        refs = [int(x) for x in self.settings.get_strv("tabs") if x.isdigit()] or [43001]
        self._quiet = True
        for r in refs[:12]:
            if (r // 1000, r % 1000) in self.bible._index:
                self.new_tab(r // 1000, r % 1000)
        if not self.tabs.get_n_pages():
            self.new_tab(43, 1)
        self._quiet = False
        i = min(self.settings.get_int("tab"), self.tabs.get_n_pages() - 1)
        self.tabs.set_selected_page(self.tabs.get_nth_page(max(0, i)))
        self._tab_changed()

    def save_tabs(self):
        self.settings.set_strv("tabs", [str(v.book * 1000 + v.chapter) for v in self.views()])
        page = self.tabs.get_selected_page()
        self.settings.set_int("tab", self.tabs.get_page_position(page) if page else 0)

    def new_tab(self, book, chapter, verses=()):
        view = ChapterView(self.win, book, chapter)
        page = self.tabs.append(view)
        page.set_title(self.bible.label(vid(book, chapter, 0)))
        view.connect("selection-changed", lambda *_: self._selection_changed())
        view.connect("navigate", lambda _v, by: self.step(by))
        self.tabs.set_selected_page(page)
        if verses:
            view.select(verses)
            view.scroll_to(verses[0])
        return view

    def _close_tab(self, tabs, page):
        if tabs.get_n_pages() == 1:
            tabs.close_page_finish(page, False)
            self.win.close()
        else:
            tabs.close_page_finish(page, True)
        return Gdk.EVENT_STOP

    def close_tab(self):
        self.tabs.close_page(self.tabs.get_selected_page())

    def _tab_changed(self):
        view = self.view
        if self._quiet or not view:
            return
        self.nav_label.set_text(self.bible.label(vid(view.book, view.chapter, 0)))
        self.prev.set_sensitive(self.bible.step(view.book, view.chapter, -1) is not None)
        self.next.set_sensitive(self.bible.step(view.book, view.chapter, 1) is not None)
        self._selection_changed()
        self._narrated()
        self.save_tabs()

    # ------------------------------------------------------------------ Moving around

    def open(self, arg=None):
        """arg: a verse id (verse 0 for a whole chapter), or a list of verse ids."""
        if arg is None:
            return
        ids = [arg] if isinstance(arg, int) else list(arg)
        self.show_chapter(book_of(ids[0]), chapter_of(ids[0]), [i for i in ids if verse_of(i)])

    def show_chapter(self, book, chapter, verses=()):
        view = self.view
        if (view.book, view.chapter) != (book, chapter):
            view.book, view.chapter = book, chapter
            view.selected, view.clicked_word, view.reading = [], None, 0
            view.render()
            view.get_vadjustment().set_value(0)
            self.tabs.get_selected_page().set_title(self.bible.label(vid(book, chapter, 0)))
        view.select(verses)
        if verses:
            view.scroll_to(verses[0])
        self._tab_changed()
        view.text.grab_focus()

    def step(self, by):
        view = self.view
        ref = self.bible.step(view.book, view.chapter, by)
        if ref:
            self.win.go("reader", vid(ref[0], ref[1], 0))

    # ------------------------------------------------------------------ Listening

    def listen(self):
        """Reads the open chapter aloud, or pauses it. A selected verse is where it starts."""
        n, view = self.win.narrator, self.view
        if n.is_at(view.book, view.chapter):
            n.toggle()
        else:
            n.play(view.book, view.chapter, verse_of(view.selected[0]) if view.selected else 0)

    def show_reading(self):
        n = self.win.narrator
        if n.where:
            self.win.go("reader", vid(*n.where, 0))
            if n.verse:
                self.view.scroll_to(vid(*n.where, n.verse))

    def _narrated(self):
        n, view = self.win.narrator, self.view
        if not view:
            return
        before, self._read = self._read, n.where
        if before and n.where and n.where != before and (view.book, view.chapter) == before:
            self.show_chapter(*n.where)  # the page turns with the reading
        here = n.is_at(view.book, view.chapter)
        playing = here and n.phase == "playing"
        icon = "media-playback-pause-symbolic" if playing else "audio-headphones-symbolic"
        if self.listen_button.get_icon_name() != icon:
            self.listen_button.set_icon_name(icon)
            self.listen_button.set_tooltip_text("Pause the reading (Ctrl+Shift+L)" if playing else "Listen (Ctrl+Shift+L)")
        for v in self.views():
            v.read_along(vid(v.book, v.chapter, n.verse) if n.is_at(v.book, v.chapter) and n.verse else 0)

    def current(self) -> int:
        """Where the reader is, for the history."""
        v = self.view
        return v.selected[0] if v.selected else (v.top_verse() or vid(v.book, v.chapter, 0))

    # ------------------------------------------------------------------ Selection

    def selected_verses(self):
        return self.view.selected if self.view else []

    def _selection_changed(self):
        view = self.view
        if not view:
            return
        self.pane.show(view)
        pane_visible = self.split.get_show_sidebar()
        self.revealer.set_reveal_child(bool(view.selected) and not pane_visible)
        self.actions_bar.refresh()
        for a in self._verse_actions:
            a.set_enabled(bool(view.selected))

    def restyle(self):
        """Redraws every tab once, however many settings changed."""
        if not self._restyle_id:
            self._restyle_id = GLib.timeout_add(30, self._do_restyle)

    def _do_restyle(self):
        self._restyle_id = 0
        for v in self.views():
            v.render(keep=True)
        self._selection_changed()
        return False

    def _add_actions(self):
        group = Gio.SimpleActionGroup()
        self._verse_actions = []
        w = self.win
        for name, fn in {
            "copy": lambda: w.copy_verses(self.selected_verses()),
            "bookmark": lambda: w.toggle_bookmark(self.selected_verses()),
            "note": lambda: w.write_note(self.selected_verses()),
            "compare": lambda: w.go("compare", self.selected_verses()[0]),
            "map": lambda: w.go("atlas", ("verse", self.selected_verses()[0])),
            "listen": lambda: w.narrator.play(self.view.book, self.view.chapter, verse_of(self.selected_verses()[0])),
            "ask": lambda: w.go("ask", self.selected_verses()[0]),
        }.items():
            a = Gio.SimpleAction.new(name, None)
            a.connect("activate", lambda _a, _p, f=fn: f())
            group.add_action(a)
            self._verse_actions.append(a)
        self.insert_action_group("reader", group)


class Navigator(Gtk.Popover):
    """Type a reference, or pick a book and then a chapter."""

    def __init__(self, reader):
        super().__init__(css_classes=["menu"])
        self.reader, self.win, self.bible = reader, reader.win, reader.bible
        self.entry = Gtk.SearchEntry(placeholder_text="John 3:16, 1 cor 13, ps 23…", hexpand=True)
        self.entry.connect("activate", self._go)
        self.entry.connect("search-changed", self._typed)
        self.books = {}
        columns = []
        for title, lo, hi in (("Old Testament", 1, 39), ("New Testament", 40, 66)):
            grid = Gtk.Grid(column_spacing=2, row_spacing=2, column_homogeneous=True, css_classes=["book-grid"])
            cols = 3
            for i, b in enumerate(self.bible.books[lo - 1 : hi]):
                btn = Gtk.ToggleButton(child=Gtk.Label(label=b.name, xalign=0, ellipsize=Pango.EllipsizeMode.END), css_classes=["flat"])
                btn.connect("clicked", lambda _b, b=b: self._pick_book(b))
                self.books[b.id] = btn
                grid.attach(btn, i % cols, i // cols, 1, 1)
            columns += [ui.label(title, "heading", "dim-label", margin_top=8, margin_start=8), grid]
        self.chapter_title = ui.label("", "title-4", margin_start=6)
        self.chapters = Gtk.FlowBox(selection_mode=Gtk.SelectionMode.NONE, css_classes=["chapter-grid"], homogeneous=True, min_children_per_line=6,
                                    max_children_per_line=6, column_spacing=2, row_spacing=2, valign=Gtk.Align.START)
        right = ui.vbox(self.chapter_title, Gtk.ScrolledWindow(child=self.chapters, hscrollbar_policy=Gtk.PolicyType.NEVER, vexpand=True, width_request=290))
        body = ui.hbox(ui.vbox(*columns, spacing=4), Gtk.Separator(orientation=Gtk.Orientation.VERTICAL), right, spacing=12)
        box = ui.vbox(self.entry, Gtk.ScrolledWindow(child=body, propagate_natural_height=True, propagate_natural_width=True, max_content_height=560, max_content_width=860),
                      spacing=8, margin_top=8, margin_bottom=8, margin_start=8, margin_end=8)
        self.set_child(box)
        self.connect("show", self._shown)

    def _shown(self, *_):
        self.entry.set_text("")
        self._pick_book(self.bible.book(self.reader.view.book))
        self.entry.grab_focus()

    def _pick_book(self, book):
        for i, b in self.books.items():
            b.set_active(i == book.id)
        self.chapter_title.set_text(book.name)
        self.chapters.remove_all()
        view = self.reader.view
        for c in range(1, book.chapters + 1):
            here = (book.id, c) == (view.book, view.chapter)
            b = ui.button(str(c), None, lambda c=c: self._open(vid(book.id, c, 0)), "suggested-action" if here else "flat")
            self.chapters.append(b)

    def _typed(self, entry):
        ref = self.bible.parse(entry.get_text())
        if ref:
            self._pick_book(self.bible.book(ref.book))
        entry.remove_css_class("error")

    def _go(self, entry):
        ref = self.bible.parse(entry.get_text())
        if ref:
            self.popdown()
            self.win.open_reference(ref)
        elif entry.get_text().strip():
            self.popdown()
            self.win.go("search", entry.get_text().strip())

    def _open(self, v):
        self.popdown()
        self.win.go("reader", v)


class StylePopover(Gtk.Popover):
    """The settings you reach for while reading; the rest are in Preferences."""

    def __init__(self, win):
        super().__init__()
        s = win.settings

        def switch(title, key):
            w = Adw.SwitchRow(title=title)
            s.bind(key, w, "active", Gio.SettingsBindFlags.DEFAULT)
            return w

        from .preferences import font_row, palette_picker, spin_row

        rows = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        rows.append(font_row(win))
        rows.append(spin_row(s, "Size", "font-size", 9, 48, 0.5, 1))
        rows.append(spin_row(s, "Line height", "line-height", 1.1, 2.6, 0.05, 2))
        rows.append(switch("Paragraphs", "paragraphs"))
        rows.append(switch("Strong's numbers", "strongs"))
        more = ui.button("All Reading Preferences", None, None, "flat", action_name="app.preferences")
        more.connect("clicked", lambda *_: self.popdown())
        body = ui.vbox(palette_picker(win), rows, more, spacing=12, margin_top=10, margin_bottom=10, margin_start=10, margin_end=10)
        self.set_child(Adw.Clamp(child=body, maximum_size=382))
