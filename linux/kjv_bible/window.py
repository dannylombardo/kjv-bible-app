"""The main window: the sidebar, the pages, and moving between them."""

from __future__ import annotations

import logging

from gi.repository import Adw, Gdk, Gio, GLib, Gtk

from . import APP_NAME, ui
from .bible import Reference, book_of, chapter_of, verse_of, vid
from .narrator import Narrator

log = logging.getLogger(__name__)

SIDEBAR = [
    (None, [("today", "Today", "kjv-today-symbolic"), ("reader", "Read", "kjv-read-symbolic"), ("search", "Search", "system-search-symbolic")]),
    ("My Bible", [("saved", "Bookmarks & Highlights", "kjv-bookmark-symbolic"), ("notes", "Notes", "kjv-note-symbolic"), ("plans", "Reading Plans", "kjv-plan-symbolic")]),
    ("Study", [("concordance", "Concordance", "kjv-concordance-symbolic"), ("dictionary", "Webster’s 1828", "kjv-dictionary-symbolic"), ("compare", "Compare Versions", "kjv-compare-symbolic"),
               ("defense", "Defending the KJV", "kjv-shield-symbolic"), ("timeline", "Timeline", "kjv-timeline-symbolic"), ("atlas", "Atlas", "kjv-map-symbolic"), ("ask", "Ask", "kjv-ask-symbolic")]),
]


class Window(Adw.ApplicationWindow):
    def __init__(self, app):
        super().__init__(application=app, title=APP_NAME)
        self.app, self.bible, self.user, self.settings, self.theme, self.assistant = app, app.bible, app.user, app.settings, app.theme, app.assistant
        self.set_default_size(self.settings.get_int("window-width"), self.settings.get_int("window-height"))
        self.set_size_request(360, 400)
        if self.settings.get_boolean("window-maximized"):
            self.maximize()
        self.history, self.where = [], ("today", None)
        self.pages = {}

        self.sidebar = Gtk.ListBox(css_classes=["navigation-sidebar"])
        self.sidebar.connect("row-activated", lambda _l, r: self.go(r.key))
        titles = {}
        for title, items in SIDEBAR:
            for key, name, icon in items:
                r = Gtk.ListBoxRow(child=ui.hbox(Gtk.Image(icon_name=icon), ui.label(name, wrap=False), spacing=12, margin_top=2, margin_bottom=2))
                r.key = key
                titles.setdefault(items[0][0], title)
                self.sidebar.append(r)
        self.sidebar.set_header_func(lambda r, _b: r.set_header(
            ui.label(titles[r.key], "caption-heading", "dim-label", margin_start=12, margin_top=14, margin_bottom=4) if titles.get(r.key) else None))
        menu = Gio.Menu()
        for section in ([("New _Tab", "win.new-tab"), ("New _Window", "app.new-window")], [("_Print Chapter…", "win.print")],
                        [("_Preferences", "app.preferences"), ("_Keyboard Shortcuts", "win.shortcuts"), (f"_About {APP_NAME}", "app.about")]):
            m = Gio.Menu()
            for text, action in section:
                m.append(text, action)
            menu.append_section(None, m)
        bar = Adw.HeaderBar()
        bar.pack_end(Gtk.MenuButton(icon_name="open-menu-symbolic", menu_model=menu, primary=True, tooltip_text="Main menu"))
        side = ui.page(bar, Gtk.ScrolledWindow(child=self.sidebar, hscrollbar_policy=Gtk.PolicyType.NEVER, vexpand=True))
        self.stack = Gtk.Stack(hhomogeneous=False, vhomogeneous=False, transition_type=Gtk.StackTransitionType.CROSSFADE, transition_duration=160)
        self.split = Adw.NavigationSplitView(sidebar=Adw.NavigationPage(title=APP_NAME, child=side), content=Adw.NavigationPage(title="Read", child=self.stack),
                                             min_sidebar_width=200, max_sidebar_width=240, sidebar_width_fraction=0.2)
        self.toasts = Adw.ToastOverlay(child=self.split)
        self.set_content(self.toasts)

        medium = Adw.Breakpoint.new(Adw.BreakpointCondition.parse("max-width: 1000sp"))
        medium.add_setter(self.split, "collapsed", True)
        self.add_breakpoint(medium)
        narrow = Adw.Breakpoint.new(Adw.BreakpointCondition.parse("max-width: 720sp"))
        narrow.add_setter(self.split, "collapsed", True)
        narrow.connect("apply", lambda *_: self._narrow(True))
        narrow.connect("unapply", lambda *_: self._narrow(False))
        self.add_breakpoint(narrow)
        self.narrow = False

        self._actions()
        self.narrator = Narrator(self.bible, self.settings)
        self.reader = self.page("reader")
        self.connect("close-request", self._closing)
        back = Gtk.GestureClick(button=8, propagation_phase=Gtk.PropagationPhase.CAPTURE)
        back.connect("pressed", lambda *_: self.back())
        self.add_controller(back)

    # ------------------------------------------------------------------ Pages

    def page(self, name):
        """Pages are built the first time they are opened, so the window appears at once."""
        if name not in self.pages:
            if name == "reader":
                from .reader import ReaderPage as cls
            elif name == "timeline":
                from .timeline import TimelinePage as cls
            elif name == "atlas":
                cls = _atlas()
            elif name == "ask":
                from .ask import AskPage as cls
            elif name in ("today", "saved", "notes", "plans"):
                from . import library

                cls = {"today": library.TodayPage, "saved": library.SavedPage, "notes": library.NotesPage, "plans": library.PlansPage}[name]
            else:
                from . import studies

                cls = {"search": studies.SearchPage, "concordance": studies.ConcordancePage, "dictionary": studies.DictionaryPage,
                       "compare": studies.ComparePage, "defense": studies.DefensePage}[name]
            p = cls(self)
            self.pages[name] = p
            self.stack.add_named(p, name)
            if hasattr(p, "set_narrow"):
                p.set_narrow(self.narrow)
        return self.pages[name]

    def _narrow(self, on):
        self.narrow = on
        for p in self.pages.values():
            if hasattr(p, "set_narrow"):
                p.set_narrow(on)

    def go(self, name, arg=None, remember=True):
        """Opens a page. Every move is remembered for the Back button."""
        here = self.where
        if here[0] == "reader":
            here = ("reader", self.reader.current())
        if remember and (name, arg) != here and not (name == here[0] and arg is None):
            self.history = (self.history + [here])[-100:]
        if here[0] == "notes" and "notes" in self.pages:
            self.pages["notes"].save()
        p = self.page(name)
        self.where = (name, arg)
        self.stack.set_visible_child(p)
        p.open(arg)
        i = 0
        while r := self.sidebar.get_row_at_index(i):
            if r.key == name:
                self.sidebar.select_row(r)
                self.split.get_content().set_title(r.get_child().get_last_child().get_text())
            i += 1
        self.split.set_show_content(True)
        self.lookup_action("back").set_enabled(bool(self.history))
        if name == "reader":
            self.reader.view.text.grab_focus()

    def back(self):
        if self.history:
            name, arg = self.history.pop()
            self.go(name, arg, remember=False)
            self.lookup_action("back").set_enabled(bool(self.history))

    def open_verse(self, v, end=0):
        ids = [x.id for x in self.bible.range(v, end)] if end > v else v
        self.go("reader", ids)

    def open_reference(self, ref: Reference):
        self.open_verse(ref.id, vid(ref.book, ref.chapter, ref.end) if ref.end else 0)

    def open_note_for(self, verse):
        notes = self.user.notes_for(verse)
        if notes:
            self.go("notes", notes[0].id)

    # ------------------------------------------------------------------ Things done to verses

    def toast(self, text, button=None, action=None):
        t = Adw.Toast(title=text, timeout=4)
        if button:
            t.set_button_label(button)
            t.connect("button-clicked", lambda *_: action())
        self.toasts.add_toast(t)

    def copy_verses(self, ids):
        if not ids:
            return
        verses = self.bible.verses(ids)
        text = f"{' '.join(v.text for v in verses)}\n— {self.bible.selection_label(ids)} KJV"
        self.get_clipboard().set(text)
        self.toast(f"Copied {self.bible.selection_label(ids)}")

    def toggle_bookmark(self, ids):
        if ids:
            on = self.user.toggle_bookmarks(ids)
            self.toast("Bookmarked" if on else "Bookmark removed", "Undo", lambda ids=list(ids): self.user.toggle_bookmarks(ids))

    def write_note(self, ids):
        if ids:
            self.go("notes", self.user.new_note(min(ids), max(ids) if len(ids) > 1 else 0))

    # ------------------------------------------------------------------ Actions

    def _actions(self):
        def add(name, fn, *accels):
            a = Gio.SimpleAction.new(name, None)
            a.connect("activate", lambda *_: fn())
            self.add_action(a)
            if accels:
                self.app.set_accels_for_action(f"win.{name}", accels)
            return a

        add("back", self.back, "<Alt>Left").set_enabled(False)
        add("search", self._search, "<Control>f")
        add("go-to", self._go_to, "<Control>l", "<Control>g")
        add("new-tab", self._new_tab, "<Control>t")
        add("close-tab", self._close_tab, "<Control>w")
        add("study-pane", lambda: self.reader.split.set_show_sidebar(not self.reader.split.get_show_sidebar()), "F9")
        add("fullscreen", lambda: self.unfullscreen() if self.is_fullscreen() else self.fullscreen(), "F11")
        add("print", self._print, "<Control>p")
        add("copy", self._copy)
        add("bookmark", lambda: self.toggle_bookmark(self.reader.selected_verses() if self.where[0] == "reader" else []), "<Control>d")
        add("new-note", lambda: self.write_note(self.reader.selected_verses()) if self.reader.selected_verses() and self.where[0] == "reader" else self.go("notes", "new"), "<Control>n")
        add("bigger", lambda: self._size(1), "<Control>plus", "<Control>equal", "<Control>KP_Add")
        add("smaller", lambda: self._size(-1), "<Control>minus", "<Control>KP_Subtract")
        add("reset-size", lambda: self.settings.reset("font-size"), "<Control>0")
        add("strongs", lambda: self.settings.set_boolean("strongs", not self.settings.get_boolean("strongs")), "<Control><Shift>s")
        add("listen", self._listen, "<Control><Shift>l")
        add("shortcuts", self._shortcuts, "<Control>question")
        for i, key in enumerate(["today", "reader", "saved", "notes", "plans", "concordance", "timeline", "atlas", "ask"]):
            add(f"page-{key}", lambda key=key: self.go(key), f"<Alt>{i + 1}")
        # Ctrl+C copies selected words if there are any, or the selected verses.
        keys = Gtk.EventControllerKey(propagation_phase=Gtk.PropagationPhase.CAPTURE)
        keys.connect("key-pressed", self._key)
        self.add_controller(keys)

    def _key(self, _c, key, _code, state):
        if key in (Gdk.KEY_c, Gdk.KEY_C) and state & Gdk.ModifierType.CONTROL_MASK and self.where[0] == "reader" and self.get_focus() is self.reader.view.text:
            return self._copy()
        return False

    def _copy(self):
        view = self.reader.view
        if not view.buffer.get_has_selection() and view.selected:
            self.copy_verses(view.selected)
            return True
        return False

    def _size(self, by):
        s = self.settings
        s.set_double("font-size", max(9, min(48, s.get_double("font-size") + by)))

    def _search(self):
        p = self.pages.get(self.where[0])
        if isinstance(p, ui.ListDetail) and p.entry:
            p.focus_search()
        else:
            self.go("search")

    def _go_to(self):
        self.go("reader")
        self.reader.nav_button.popup()

    def _new_tab(self):
        v = self.reader.view
        self.go("reader")
        self.reader.new_tab(v.book, v.chapter)

    def _close_tab(self):
        if self.where[0] == "reader":
            self.reader.close_tab()
        else:
            self.go("reader")

    def _listen(self):
        self.go("reader")
        self.reader.listen()

    def _print(self):
        from .printing import print_chapter

        v = self.reader.view
        print_chapter(self, v.book, v.chapter)

    def _shortcuts(self):
        def shortcut(accel, title):
            return f"""<child><object class="GtkShortcutsShortcut"><property name="accelerator">{ui.esc(accel)}</property><property name="title">{ui.esc(title)}</property></object></child>"""

        groups = {
            "Reading": [("Left Right", "Previous or next chapter"), ("space", "Next page"), ("<Shift>Up <Shift>Down", "Move the verse selection"), ("Escape", "Clear the selection"),
                        ("<Control><Shift>l", "Listen, or pause"), ("<Control>c", "Copy the selected verses"), ("<Control>d", "Bookmark"), ("<Control>n", "Write a note"), ("<Control>plus <Control>minus", "Text size"), ("<Control><Shift>s", "Strong’s numbers")],
            "Finding": [("<Control>l", "Go to a verse"), ("<Control>f", "Search"), ("<Alt>Left", "Back")],
            "Window": [("<Control>t", "New tab"), ("<Control>w", "Close tab"), ("<Control>Tab", "Next tab"), ("F9", "Study pane"), ("F11", "Full screen"), ("<Control>p", "Print"), ("<Control>comma", "Preferences")],
        }
        body = "".join(f"""<child><object class="GtkShortcutsGroup"><property name="title">{t}</property>{''.join(shortcut(*x) for x in items)}</object></child>""" for t, items in groups.items())
        ui_xml = f"""<interface><object class="GtkShortcutsWindow" id="w"><property name="modal">1</property><child><object class="GtkShortcutsSection">{body}</object></child></object></interface>"""
        w = Gtk.Builder.new_from_string(ui_xml, -1).get_object("w")
        w.set_transient_for(self)
        w.present()

    def _closing(self, *_):
        s = self.settings
        s.set_boolean("window-maximized", self.is_maximized())
        if not self.is_maximized() and not self.is_fullscreen():
            w, h = self.get_default_size()
            s.set_int("window-width", max(360, w))
            s.set_int("window-height", max(400, h))
        self.reader.save_tabs()
        if "notes" in self.pages:
            self.pages["notes"].save()
        self.assistant.stop()
        self.narrator.stop()
        return False


def _atlas():
    try:
        from .atlas import AtlasPage

        return AtlasPage
    except (ImportError, ValueError):  # libshumate's bindings are not installed
        log.exception("The map is unavailable")

        class NoMap(Adw.Bin):
            def __init__(self, win):
                super().__init__(child=ui.page(ui.header(win, "Atlas"), ui.status(
                    "kjv-map-symbolic", "The Map Needs One More Package", "Install gir1.2-shumate-1.0 (Debian, Ubuntu) or libshumate (Fedora, Arch), then restart the app.")))

            def open(self, arg=None):
                pass

        return NoMap
