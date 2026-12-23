"""Today, bookmarks and highlights, notes, and reading plans."""

from __future__ import annotations

import datetime

from gi.repository import Adw, Gio, GLib, Gtk, Pango

from . import plans, ui
from .bible import verse_of, vid
from .themes import HIGHLIGHTS


def ago(ms):
    d = datetime.date.fromtimestamp(ms / 1000)
    days = (datetime.date.today() - d).days
    if days < 7:
        return ["Today", "Yesterday"][days] if 0 <= days < 2 else d.strftime("%A")
    return d.strftime("%-d %B" if d.year == datetime.date.today().year else "%-d %B %Y")


class TodayPage(Adw.Bin):
    name = "today"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible, self.user = win, win.bible, win.user
        self.body = Adw.Bin()
        self.set_child(ui.page(ui.header(win, "Today"), self.body))
        for s in ("marks-changed", "notes-changed", "plans-changed"):
            win.user.connect(s, lambda *_: self.get_mapped() and self.fill())
        self.connect("map", lambda *_: self.fill())

    def open(self, arg=None):
        self.fill()

    def fill(self):
        w, bible, user = self.win, self.bible, self.user
        today = datetime.date.today()
        verse = bible.verse_of_the_day(today)
        hero = ui.vbox(
            ui.label(today.strftime("%A, %-d %B").upper(), "book-label", xalign=0.5),
            ui.label(verse.text, "hero-text", xalign=0.5, justify=Gtk.Justification.CENTER, selectable=True),
            ui.label(bible.label(verse.id), "heading", "dim-label", xalign=0.5),
            ui.hbox(ui.button("Read in Context", None, lambda: w.open_verse(verse.id), "pill", "suggested-action"),
                    ui.button("Copy", None, lambda: w.copy_verses([verse.id]), "pill"), spacing=10, halign=Gtk.Align.CENTER, margin_top=10),
            spacing=14, margin_top=18, margin_bottom=22)
        parts = [hero]
        view = w.reader.view
        here = vid(view.book, view.chapter, 0)
        parts.append(ui.group(None, None, ui.row("Continue reading", bible.label(here), "kjv-read-symbolic", lambda: w.go("reader", None))))

        active = [p for p in user.plans if not p.finished]
        if active:
            rows = []
            for p in active:
                day = p.next_day
                check = Gtk.CheckButton(valign=Gtk.Align.CENTER, tooltip_text="Mark as read", css_classes=["selection-mode"])
                check.connect("toggled", lambda c, p=p, day=day: c.get_active() and GLib.timeout_add(250, lambda: (user.set_day_done(p, day, True), False)[1]))
                text = "Done for today" if p.done_today else plans.reading_label(p.days[day], bible)
                note = f" · {p.behind} days behind" if p.behind > 1 else ""
                rows.append(ui.row(text, f"{p.name}, day {day + 1} of {p.total}{note}", "kjv-plan-symbolic",
                                   lambda p=p: w.go("plans", p.id), suffix=None if p.done_today else [check]))
            parts.append(ui.group("Today’s reading", None, *rows))
        else:
            parts.append(ui.group("Today’s reading", None, ui.row("Start a reading plan", "The whole Bible in a year, or a plan of your own", "kjv-plan-symbolic",
                                                                 lambda: w.go("plans", "new"))))
        if user.notes:
            parts.append(ui.group("Recent notes", None, *[
                ui.row(n.title or n.body.strip().split("\n")[0][:80], f"{bible.range_label(n.verse, n.end)} · {ago(n.updated)}" if n.verse else ago(n.updated),
                       "kjv-note-symbolic", lambda n=n: w.go("notes", n.id), lines=1) for n in user.notes[:3]]))
        recent = [v for v in bible.verses(list(user.highlights)[:4])]
        if recent:
            parts.append(ui.group("Recent highlights", None, *[
                ui.row(bible.label(v.id), v.text, on_click=lambda v=v: w.open_verse(v.id), lines=2) for v in recent]))
        self.body.set_child(ui.scrolled(ui.vbox(*parts, spacing=22), width=640))


class SavedPage(Adw.Bin):
    """Bookmarks and highlights."""

    name = "saved"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible, self.user = win, win.bible, win.user
        self.filter = "bookmarks"
        bar = ui.header(win, "Bookmarks & Highlights")
        choices = Gtk.Box(spacing=8, halign=Gtk.Align.CENTER, margin_top=10, margin_bottom=8)
        first = Gtk.ToggleButton(label="Bookmarks", active=True, css_classes=["chip"])
        first.connect("toggled", self._pick, "bookmarks")
        choices.append(first)
        b = Gtk.ToggleButton(label="All highlights", group=first, css_classes=["chip"])
        b.connect("toggled", self._pick, "all")
        choices.append(b)
        for i, (name, _) in enumerate(HIGHLIGHTS):
            b = Gtk.ToggleButton(group=first, tooltip_text=name, css_classes=["swatch", f"swatch{i}"], label=" ", valign=Gtk.Align.CENTER)
            b.connect("toggled", self._pick, i)
            choices.append(b)
        self.list = ui.VerseList(win)
        self.stack = Gtk.Stack()
        self.empty = ui.status("kjv-bookmark-symbolic", "Nothing Here Yet", "Select a verse while reading, then bookmark it or pick a highlight color.")
        self.stack.add_named(self.list, "list")
        self.stack.add_named(self.empty, "empty")
        self.set_child(ui.page(bar, ui.vbox(choices, self.stack, spacing=0)))
        win.user.connect("marks-changed", lambda *_: self.fill())
        self.fill()

    def _pick(self, button, which):
        if button.get_active():
            self.filter = which
            self.fill()

    def open(self, arg=None):
        self.fill()

    def fill(self):
        if self.filter == "bookmarks":
            ids = list(self.user.bookmarks)
        else:
            ids = [v for v, c in self.user.highlights.items() if self.filter in ("all", c)]
        # A whole-chapter bookmark is stored as verse 0; show it with the chapter's first verse.
        texts = {v.id: v.text for v in self.bible.verses([i if verse_of(i) else i + 1 for i in ids])}
        colors = dict(enumerate(c for _, c in HIGHLIGHTS))
        items = []
        for i in ids:
            text = ui.esc(texts.get(i if verse_of(i) else i + 1, ""))
            color = self.user.highlights.get(i) if self.filter != "bookmarks" else None
            if color is not None:
                alpha = "35%" if self.win.theme.dark else "55%"
                text = f'<span background="{colors[color % 6]}" background_alpha="{alpha}">{text}</span>'
            items.append(ui.VerseItem(i, self.bible.label(i), text))
        store = self.list.store
        store.splice(0, store.get_n_items(), items)
        self.stack.set_visible_child_name("list" if items else "empty")


class NotesPage(ui.ListDetail):
    name = "notes"

    def __init__(self, win):
        super().__init__(win, "Notes", "Search notes")
        self.user, self.bible = win.user, win.bible
        self.note = None
        self._save_id = 0
        self.side_header.pack_end(ui.button(icon="list-add-symbolic", tooltip="New note", on_click=self.new))
        self.trash = ui.button(icon="user-trash-symbolic", tooltip="Delete note", on_click=self.delete)
        self.detail_header.pack_end(self.trash)
        self.about = ui.label("", "caption", "dim-label")
        self.verse_button = ui.button("", None, lambda: self.note and win.open_verse(self.note.verse, self.note.end), "chip", halign=Gtk.Align.START)
        self.quote = ui.label("", "verse-text", "dim-label")
        self.title = Gtk.Entry(placeholder_text="Title", css_classes=["flat", "title-2"], has_frame=False)
        self.body = Gtk.TextView(wrap_mode=Gtk.WrapMode.WORD_CHAR, vexpand=True, css_classes=["reader", "note-body"], top_margin=4, pixels_below_lines=4)
        self.body.update_property([Gtk.AccessibleProperty.LABEL], ["Note text"])
        self.title.connect("changed", lambda *_: self._changed())
        self.body.get_buffer().connect("changed", lambda *_: self._changed())
        self.editor = ui.scrolled(ui.vbox(self.title, self.verse_button, self.quote, self.body, self.about, spacing=8), width=700)
        self.none = ui.status("kjv-note-symbolic", "Notes", "Write about a verse from the reader, or start a note of your own.",
                              ui.button("New Note", None, self.new, "pill", "suggested-action", halign=Gtk.Align.CENTER))
        self._nothing()
        self.user.connect("notes-changed", lambda *_: self.refresh())
        self.refresh()

    def refresh(self):
        q = self.entry.get_text().lower().strip()
        rows = []
        for n in self.user.notes:
            where = self.bible.range_label(n.verse, n.end) if n.verse else ""
            if q and q not in f"{n.title} {n.body} {where}".lower():
                continue
            title = n.title or n.body.strip().split("\n")[0][:60]
            rows.append((n.id, title, " · ".join(filter(None, (where, ago(n.updated))))))
        self.set_items(rows, self.note.id if self.note else None)

    def activated(self, key):
        self.win.go("notes", key)

    def open(self, arg=None):
        """arg: a note id, "new", or a note not saved yet."""
        if arg == "new":
            arg = self.user.new_note()
        if arg is None:
            return
        note = next((n for n in self.user.notes if n.id == arg), None) if isinstance(arg, int) else arg
        if note is None:
            return self._nothing()
        self.save()
        self.note = None  # filling the editor is not an edit
        self.title.set_text(note.title)
        self.body.get_buffer().set_text(note.body)
        has_verse = bool(note.verse)
        self.verse_button.set_visible(has_verse)
        self.quote.set_visible(has_verse)
        if has_verse:
            self.verse_button.set_label(self.bible.range_label(note.verse, note.end))
            self.quote.set_text(" ".join(v.text for v in self.bible.range(note.verse, note.end)[:4]))
        self.about.set_text(f"Edited {ago(note.updated)}" if note.title or note.body else "Saved as you type")
        self.note = note
        self.trash.set_visible(True)
        self.show_detail(self.editor, note.title or "Note")
        self.select(note.id)
        (self.body if has_verse or note.title else self.title).grab_focus()

    def _nothing(self):
        self.trash.set_visible(False)
        self.show_detail(self.none)
        self.split.set_show_content(False)

    def new(self):
        self.win.go("notes", self.user.new_note())

    def _changed(self):
        if self.note:
            if self._save_id:
                GLib.source_remove(self._save_id)
            self._save_id = GLib.timeout_add(600, self.save)

    def save(self):
        if self._save_id:
            GLib.source_remove(self._save_id)
            self._save_id = 0
        if self.note:
            b = self.body.get_buffer()
            title, body = self.title.get_text(), b.get_text(*b.get_bounds(), False)
            if (title.strip(), body.rstrip()) != (self.note.title, self.note.body):
                self.note.title, self.note.body = title, body
                self.user.save_note(self.note)
        return False

    def delete(self):
        note, self.note = self.note, None
        if not note:
            return
        self.user.delete_note(note)
        self._nothing()
        self.win.toast("Note deleted", "Undo", lambda: (self.user.save_note(note), self.win.go("notes", note.id)))


class PlansPage(ui.ListDetail):
    name = "plans"

    def __init__(self, win):
        super().__init__(win, "Reading Plans")
        self.user, self.bible = win.user, win.bible
        self.plan = None
        self.side_header.pack_end(ui.button(icon="list-add-symbolic", tooltip="New plan", on_click=lambda: win.go("plans", "new")))
        self.trash = ui.button(icon="user-trash-symbolic", tooltip="Delete plan", on_click=self.delete)
        self.detail_header.pack_end(self.trash)
        self.user.connect("plans-changed", lambda *_: self.refresh(True))
        self.refresh()

    def refresh(self, keep=False):
        rows = []
        for p in self.user.plans:
            bar = Gtk.LevelBar(value=p.done_count / max(1, p.total))
            for offset in ("low", "high", "full"):
                bar.remove_offset_value(offset)
            state = "Finished" if p.finished else f"{p.behind} days behind" if p.behind > 1 else "Done for today" if p.done_today else f"Day {p.next_day + 1} of {p.total}"
            r = Gtk.ListBoxRow(child=ui.vbox(ui.label(p.name, wrap=False, ellipsize=Pango.EllipsizeMode.END), bar, ui.label(state, "caption", "dim-label"),
                                             spacing=5, margin_top=8, margin_bottom=8))
            r.key = p.id
            rows.append(r)
        self.set_items(rows, self.plan.id if self.plan else None)
        if keep and self.plan and self.plan in self.user.plans:
            self._fill()

    def activated(self, key):
        self.win.go("plans", key)

    def open(self, arg=None):
        plan = next((p for p in self.user.plans if p.id == arg), None)
        if arg is None and self.user.plans:
            plan = self.plan if self.plan in self.user.plans else self.user.plans[0]
        self.plan = plan
        self.trash.set_visible(plan is not None)
        if plan:
            self.select(plan.id)
            self._fill(scroll=True)
        else:
            self.list.unselect_all()
            self._chooser()

    def _fill(self, scroll=False):
        p, user = self.plan, self.user
        done = f"{p.done_count} of {p.total} days read"
        if not p.finished:
            last = p.date_of(p.total - 1)
            done += f", finishing {last.strftime('%-d %B %Y')}"
        parts = [ui.label(p.name, "title-1"), ui.label(p.about, "dim-label") if p.about else None,
                 Gtk.ProgressBar(fraction=p.done_count / max(1, p.total), margin_top=8), ui.label(done, "caption", "dim-label")]
        if p.behind > 1:
            parts.append(ui.group(None, None, ui.row(f"{p.behind} days behind", "Move the schedule so the next unread day is today",
                                                     suffix=[ui.button("Catch Up", None, lambda: user.catch_up(p), valign=Gtk.Align.CENTER)])))
        store = Gio.ListStore(item_type=ui.VerseItem)
        store.splice(0, 0, [ui.VerseItem(i, plans.reading_label(d, self.bible), "") for i, d in enumerate(p.days)])
        factory = Gtk.SignalListItemFactory()

        def setup(_f, item):
            check = Gtk.CheckButton(valign=Gtk.Align.CENTER)
            item.set_child(ui.hbox(check, ui.vbox(ui.label("", wrap=False, ellipsize=Pango.EllipsizeMode.END), ui.label("", "caption", "dim-label"), spacing=0), spacing=12,
                                   margin_top=6, margin_bottom=6, margin_start=6))
            check.connect("toggled", lambda c: getattr(c, "day", None) is not None and self._toggle(c.day, c.get_active()))

        def bind(_f, item):
            i = item.get_item().vid
            check = item.get_child().get_first_child()
            check.day = None
            check.set_active(i in p.done)
            check.day = i
            text = check.get_next_sibling()
            text.get_first_child().set_text(item.get_item().title)
            when = p.date_of(i)
            now = " · Today" if i == p.scheduled else ""
            text.get_last_child().set_text(f"Day {i + 1} · {when.strftime('%a %-d %b')}{now}")

        factory.connect("setup", setup)
        factory.connect("bind", bind)
        old = getattr(self, "days", None)
        at = 0 if scroll or not old else old.get_vadjustment().get_value()
        self.days_view = Gtk.ListView(model=Gtk.NoSelection(model=store), factory=factory, single_click_activate=True, css_classes=["verses"])
        self.days_view.connect("activate", lambda _v, i: p.days[i] and self.win.go("reader", vid(*p.days[i][0], 0)))
        self.days = Gtk.ScrolledWindow(vexpand=True, hscrollbar_policy=Gtk.PolicyType.NEVER, child=Adw.ClampScrollable(maximum_size=700, child=self.days_view))
        head = Adw.Clamp(maximum_size=700, child=ui.vbox(*parts, spacing=6, margin_start=18, margin_end=18, margin_bottom=10))
        self.show_detail(ui.vbox(head, self.days, spacing=0), p.name)
        if scroll:
            if p.next_day > 2 and Gtk.get_minor_version() >= 12:
                GLib.idle_add(lambda: (self.days_view.scroll_to(min(p.next_day, p.total - 1), Gtk.ListScrollFlags.NONE, None), False)[1])
        elif at:
            GLib.idle_add(lambda: (self.days.get_vadjustment().set_value(at), False)[1])

    def _toggle(self, day, on):
        # Keep the list as it is: only the numbers above it change, once the check mark has been seen.
        GLib.idle_add(lambda: (self.user.set_day_done(self.plan, day, on), False)[1])

    def _chooser(self):
        ready = ui.group("Ready-made plans", None, *[
            ui.row(name, about, suffix=[ui.button("Start", None, lambda k=key, n=name, a=about: self._start(n.replace("&amp;", "&"), a, plans.build(k, self.bible)), valign=Gtk.Align.CENTER)])
            for key, name, about in plans.TEMPLATES])
        name = Adw.EntryRow(title="Name", text="My reading plan")
        books = [b.name for b in self.bible.books]
        first, last = Adw.ComboRow(title="From", model=Gtk.StringList.new(books), enable_search=True), Adw.ComboRow(title="To", model=Gtk.StringList.new(books), enable_search=True)
        for r in (first, last):
            r.set_expression(Gtk.PropertyExpression.new(Gtk.StringObject, None, "string"))
        first.set_selected(39)
        last.set_selected(65)
        days = Adw.SpinRow.new_with_range(1, 1189, 1)
        days.set_title("Days")
        days.set_value(90)
        days.set_subtitle("Chapters are shared out so each day is about the same length")
        make = ui.button("Create", None, None, "suggested-action", valign=Gtk.Align.CENTER)

        def create():
            lo, hi = sorted((first.get_selected() + 1, last.get_selected() + 1))
            chapters = [c for c in self.bible.chapters if lo <= c[0] <= hi]
            split = plans.spread(chapters, lambda c: self.bible.sizes[c], int(days.get_value()))
            span = self.bible.book(lo).name + (f" to {self.bible.book(hi).name}" if hi > lo else "")
            self._start(name.get_text().strip() or span, f"{span} in {len(split)} days.", split)

        make.connect("clicked", lambda *_: create())
        own = ui.group("Your own plan", None, name, first, last, days, suffix=make)
        self.show_detail(ui.scrolled(ui.vbox(ui.label("Start a Plan", "title-1"), ready, own, spacing=22), width=620), "New plan")

    def _start(self, name, about, days):
        plan = self.user.add_plan(name, about, days)
        self.win.go("plans", plan.id)

    def delete(self):
        plan, self.plan = self.plan, None
        if plan:
            self.user.delete_plan(plan)
            self.open()
            self.win.toast("Plan deleted", "Undo", lambda: (self.user.restore_plan(plan), self.win.go("plans", plan.id)))
