"""The application: one process, one or more windows, and the command line."""

from __future__ import annotations

import logging
import os
import sys
import textwrap
import urllib.parse

import gi

gi.require_version("Gdk", "4.0")
gi.require_version("Gtk", "4.0")
gi.require_version("Adw", "1")
gi.require_version("PangoCairo", "1.0")
from gi.repository import Adw, Gdk, Gio, GLib, Gtk

from . import APP_ID, APP_NAME
from .bible import Bible, vid
from .paths import DATA, OLD_APP

log = logging.getLogger(__name__)


def version():
    try:
        return (DATA / "VERSION").read_text().strip()
    except OSError:
        return "development"


def get_settings():
    source = Gio.SettingsSchemaSource.get_default()
    if not (source and source.lookup(APP_ID, True)):
        source = Gio.SettingsSchemaSource.new_from_directory(str(DATA), source, False)  # source checkout
    return Gio.Settings.new_full(source.lookup(APP_ID, True), None, None)


def from_link(text) -> str:
    """The passage in a link such as kjv:John%203:16; anything else is left alone."""
    if not text.lower().startswith("kjv:"):
        return text
    return urllib.parse.unquote(text[4:]).strip("/").replace("+", " ")


def _unpack(options) -> dict:
    """GVariantDict has no way to list itself, so ask for each option by name."""
    out = {}
    for name in ("print", "search", "daily", "notify", "ask", "version", GLib.OPTION_REMAINING):
        value = options.lookup_value(name, None)
        if value is not None:
            out[name] = value.unpack()
    return out


class Application(Adw.Application):
    def __init__(self):
        super().__init__(application_id=APP_ID, flags=Gio.ApplicationFlags.HANDLES_COMMAND_LINE | Gio.ApplicationFlags.HANDLES_OPEN)
        self._bible = self.user = None
        self.search = None
        add = self.add_main_option
        add("print", ord("p"), GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Print the passage in the terminal and exit", None)
        add("search", ord("s"), GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Search for the words instead of opening a passage", None)
        add("daily", 0, GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Show the verse of the day", None)
        add("notify", 0, GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Send the verse of the day as a notification and exit", None)
        add("ask", ord("a"), GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Ask the study assistant", None)
        add("version", ord("v"), GLib.OptionFlags.NONE, GLib.OptionArg.NONE, "Show the version", None)
        add(GLib.OPTION_REMAINING, 0, GLib.OptionFlags.NONE, GLib.OptionArg.STRING_ARRAY, "", "[PASSAGE or WORDS]")
        self.set_option_context_summary('Open a passage:   kjv-bible John 3:16\nPrint it:         kjv-bible -p "Psalm 23"\nSearch:           kjv-bible -s faith hope charity')

    @property
    def bible(self) -> Bible:
        self._bible = self._bible or Bible()
        return self._bible

    # ------------------------------------------------------------------ Command line

    def do_handle_local_options(self, options):
        """What the terminal alone can answer needs no window."""
        opts = _unpack(options)
        words = " ".join(opts.get(GLib.OPTION_REMAINING, []))
        if "version" in opts:
            print(APP_NAME, version())
            return 0
        if "print" in opts:
            return self._print(words, "search" in opts, "daily" in opts)
        return -1

    def _print(self, words, search, daily):
        b = self.bible
        width = min(88, os.get_terminal_size().columns) if sys.stdout.isatty() else 0
        ref = None if search else b.parse(words)
        if daily or not words:
            v = b.verse_of_the_day()
            lines = [(b.label(v.id), v.text)]
        elif ref:
            print(b.range_label(ref.id, vid(ref.book, ref.chapter, ref.end)) if ref.end else b.label(ref.id))
            lines = [(str(v.verse), v.text) for v in b.passage(ref)]
        else:
            lines = [(b.label(v.id), v.text) for v in b.search(words)]
            if not lines:
                print("No verses found.", file=sys.stderr)
                return 1
        try:
            for name, text in lines:
                line = f"{name}  {text}"
                print(textwrap.fill(line, width, subsequent_indent="    ") if width else line)
        except BrokenPipeError:  # piped into head
            os.dup2(os.open(os.devnull, os.O_WRONLY), 1)
        return 0

    def do_command_line(self, command):
        opts = _unpack(command.get_options_dict())
        words = from_link(" ".join(opts.get(GLib.OPTION_REMAINING, [])))
        if "notify" in opts:
            self._notify()
            return 0
        self.activate()
        win = self.window
        if "daily" in opts:
            win.go("today")
        elif "ask" in opts:
            win.go("ask", words or None)
        elif words:
            self._look_up(words, "search" in opts)
        elif "search" in opts:
            win.go("search")
        return 0

    def _look_up(self, words, search=False):
        ref = None if search else self.bible.parse(words)
        self.window.open_reference(ref) if ref else self.window.go("search", words)

    def do_open(self, files, _n, _hint):
        """Links the desktop hands over."""
        self.activate()
        for f in files:
            self._look_up(from_link(f.get_uri()))

    def _notify(self):
        v = self.bible.verse_of_the_day()
        n = Gio.Notification.new(self.bible.label(v.id))
        n.set_body(v.text)
        n.set_default_action_and_target("app.open-verse", GLib.Variant("i", v.id))
        self.send_notification("verse-of-the-day", n)
        # Leave time for the message to reach the notification service before exiting.
        self.hold()
        GLib.timeout_add(800, lambda: (self.release(), False)[1])

    # ------------------------------------------------------------------ Life of the app

    def do_dbus_register(self, connection, path):
        from .desktop_search import DesktopSearch

        self.search = DesktopSearch(self, connection, path)
        return True

    def do_dbus_unregister(self, connection, path):
        if self.search:
            self.search.unregister(connection)
            self.search = None

    def do_startup(self):
        from .themes import load_fonts

        load_fonts()
        Adw.Application.do_startup(self)
        self.set_inactivity_timeout(20_000)  # started only for a desktop search
        for name, fn, accels in (("quit", self._quit, ["<Control>q"]), ("about", self._about, []), ("preferences", self._preferences, ["<Control>comma"]),
                                 ("new-window", self.new_window, ["<Control><Shift>n"]), ("today", lambda: self._page("today"), []), ("search", lambda: self._page("search"), []), ("ask", lambda: self._page("ask"), [])):
            a = Gio.SimpleAction.new(name, None)
            a.connect("activate", lambda _a, _p, fn=fn: fn())
            self.add_action(a)
            if accels:
                self.set_accels_for_action(f"app.{name}", accels)
        a = Gio.SimpleAction.new("open-verse", GLib.VariantType.new("i"))
        a.connect("activate", lambda _a, p: self.open_verse(p.get_int32()))
        self.add_action(a)

    def _prepare(self):
        """Loads what only windows need."""
        if self.user:
            return
        from .assistant import Assistant
        from .themes import Theme
        from .user import UserData

        self.settings = get_settings()
        import_settings(self.settings)
        self.user = UserData()
        self.theme = Theme(self.settings)
        self.assistant = Assistant(self.bible, self.settings)
        icons = Gtk.IconTheme.get_for_display(Gdk.Display.get_default())
        icons.add_search_path(str(DATA / "icons"))
        Gtk.Window.set_default_icon_name(APP_ID)

    @property
    def window(self):
        return self.get_active_window()

    def new_window(self):
        from .window import Window

        self._prepare()
        win = Window(self)
        first = len(self.get_windows()) == 1
        win.go("reader", remember=False)
        win.present()
        if first and self.user.imported:
            win.toast("Your bookmarks, highlights, notes and plans were brought over")
        return win

    def do_activate(self):
        win = self.window or self.new_window()
        win.present()

    def _page(self, name):
        self.activate()
        self.window.go(name)

    def open_verse(self, v):
        self.activate()
        self.window.open_verse(v)

    def open_search(self, text):
        self.activate()
        self.window.go("search", text)

    def _quit(self):
        for w in self.get_windows():
            w.close()

    def _preferences(self):
        from .preferences import dialog

        dialog(self.window).present(self.window)

    def _about(self):
        d = Adw.AboutDialog(application_name=APP_NAME, application_icon=APP_ID, version=version(), developer_name="Daniel Lombardo",
                            website="https://github.com/dannylombardo/kjv-bible-app", comments="The King James Bible with the Hebrew and Greek underneath it, study tools, maps and an offline assistant.",
                            license_type=Gtk.License.UNKNOWN)
        d.add_legal_section("Bible data", None, Gtk.License.CUSTOM, GLib.markup_escape_text(self.bible.attribution))
        d.add_legal_section("Map", None, Gtk.License.CUSTOM, "© OpenStreetMap contributors, © OpenMapTiles, tiles by OpenFreeMap.\nOffline map: Natural Earth, public domain.")
        d.add_legal_section("Typefaces", "Literata, Lora, EB Garamond, Crimson Pro, IM FELL English, Texturina, Inter, Nunito and Atkinson Hyperlegible", Gtk.License.CUSTOM, "SIL Open Font License 1.1")
        d.add_legal_section("Audio Bible", None, Gtk.License.CUSTOM, "Chapters read by the voices Heart, Michael and George of the Kokoro speech model (Apache 2.0), downloaded in the app.")
        d.add_legal_section("Study assistant", None, Gtk.License.CUSTOM, "LiteRT-LM by Google, Apache License 2.0")
        d.present(self.window)


def import_settings(settings, folders=OLD_APP):
    """Once: the reading style chosen in the earlier Linux build."""
    if settings.get_boolean("imported"):
        return
    settings.set_boolean("imported", True)
    file = next((f for o in folders if (f := o / "datastore/settings.preferences_pb.properties").is_file()), None)
    if not file:
        return
    old = {}
    for line in file.read_text(encoding="latin-1").splitlines():
        key, sep, value = line.partition("=")
        value = value.replace("\\:", ":")
        if sep and value[1:2] == ":" and not line.startswith("#"):
            old[key] = value[2:]
    try:
        fonts = {"fell": "IM FELL English", "texturina": "Texturina", "literata": "Literata", "lora": "Lora", "garamond": "EB Garamond", "crimson": "Crimson Pro", "inter": "Inter",
                 "nunito": "Nunito", "atkinson": "Atkinson Hyperlegible", "serif": "Serif", "sans": "Sans", "mono": "Monospace"}
        if old.get("font") in fonts:
            settings.set_string("font", fonts[old["font"]])
        if "palette" in old:
            from .themes import PALETTES

            settings.set_string("palette", old["palette"] if old["palette"] in PALETTES else "system")
        if "font_size" in old:
            settings.set_double("font-size", max(9, min(48, round(float(old["font_size"]) * 0.75 * 2) / 2)))  # pixels to points
        if "line_height" in old:
            settings.set_double("line-height", max(1.1, min(2.6, float(old["line_height"]))))
        if "font_weight" in old:
            settings.set_int("font-weight", max(300, min(800, int(old["font_weight"]))))
        if "theme_mode" in old:
            settings.set_enum("theme", {"LIGHT": 1, "DARK": 2}.get(old["theme_mode"], 0))
        if "layout" in old:
            settings.set_boolean("paragraphs", old["layout"] == "PARAGRAPH")
        for a, b in {"justify": "justify", "verse_numbers": "verse-numbers", "pure_black": "pure-black", "drop_cap": "drop-cap", "show_strongs": "strongs", "show_italics": "italics", "red_letters": "red-letters"}.items():
            if a in old:
                settings.set_boolean(b, old[a] == "true")
        if "last_book" in old:
            settings.set_strv("tabs", [str(int(old["last_book"]) * 1000 + int(old.get("last_chapter", 1)))])
    except ValueError:
        log.exception("Could not read the earlier settings")


def main():
    logging.basicConfig(level=os.environ.get("KJV_BIBLE_LOG", "WARNING"), format="%(name)s: %(message)s")
    GLib.set_application_name(APP_NAME)
    return Application().run(sys.argv)
