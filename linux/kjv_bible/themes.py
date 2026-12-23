"""Color palettes, bundled typefaces and the generated style sheet."""

import ctypes
import ctypes.util

from gi.repository import Adw, Gdk, GLib, Gtk

from .paths import DATA, data_file

# name: (label, light accent, light page, light ink, dark accent, dark page, dark ink)
PALETTES = {
    "system": ("Follow System", None, None, None, None, None, None),
    "parchment": ("Parchment", "#8a5a1f", "#fbf5ec", "#2b2118", "#e3b66f", "#17130f", "#ede1cf"),
    "sepia": ("Sepia", "#7b4b2a", "#f4e9d8", "#3b2a1e", "#e0a981", "#1e1813", "#e6d6c1"),
    "paper": ("Paper", "#3f51b5", "#ffffff", "#1b1b1f", "#b9c3ff", "#121316", "#e4e1e6"),
    "ocean": ("Ocean", "#006a80", "#f4fbfd", "#151d20", "#7dd3ee", "#0e1517", "#dde4e6"),
    "forest": ("Forest", "#2e6b3a", "#f6fbf2", "#181d17", "#95d69a", "#101510", "#dfe4da"),
    "royal": ("Royal", "#6343a8", "#fdf8ff", "#1d1b20", "#d0bcff", "#141218", "#e6e0e9"),
    "rose": ("Rose", "#9c4057", "#fff8f7", "#22191b", "#ffb1c2", "#191113", "#f0dee1"),
    "gold": ("Gold", "#8b6b00", "#fff9ee", "#1f1b13", "#f0c14b", "#16130b", "#eae1d4"),
    "slate": ("Slate", "#455a64", "#f7f9fa", "#191c1e", "#b0c8d4", "#111416", "#e0e3e5"),
    "midnight": ("Midnight", "#2e5aac", "#f9f9ff", "#191c20", "#adc6ff", "#0b1020", "#dce2f7"),
}

FONTS = [
    ("Literata", "Designed for long reading"),
    ("Lora", "Warm, calligraphic serif"),
    ("EB Garamond", "Classic book typeface"),
    ("Crimson Pro", "Elegant old-style serif"),
    ("IM FELL English", "English printing of the 1600s"),
    ("Texturina", "Blackletter, like the 1611 KJV"),
    ("Inter", "Clean modern sans"),
    ("Nunito", "Soft, rounded sans"),
    ("Atkinson Hyperlegible", "Maximum legibility"),
]

HIGHLIGHTS = [("Yellow", "#ffe066"), ("Green", "#9be59b"), ("Blue", "#8ec9ff"), ("Pink", "#ffa8c5"), ("Orange", "#ffc078"), ("Purple", "#c9b3ff")]


def load_fonts():
    """Makes the bundled typefaces available to this app only, without installing them. Call before the first window."""
    folder = DATA / "fonts"
    if not folder.is_dir():
        folder = DATA.parent.parent / "app/src/main/res/font"  # source checkout
    try:
        fc = ctypes.CDLL(ctypes.util.find_library("fontconfig") or "libfontconfig.so.1")
        fc.FcConfigAppFontAddDir.argtypes = [ctypes.c_void_p, ctypes.c_char_p]
        fc.FcConfigAppFontAddDir(None, str(folder).encode())
    except (OSError, AttributeError):
        pass  # the reader falls back to the system serif


def rgba(text: str) -> Gdk.RGBA:
    c = Gdk.RGBA()
    c.parse(text)
    return c


def _rgb(h):
    return [int(h[i : i + 2], 16) for i in (1, 3, 5)]


def mix(a, b, t):
    return "#" + "".join(f"{round(x + (y - x) * t):02x}" for x, y in zip(_rgb(a), _rgb(b)))


class Theme:
    """Applies the chosen palette to the whole window and tells pages which inks to use."""

    def __init__(self, settings):
        self.settings = settings
        self.style = Adw.StyleManager.get_default()
        self.provider = Gtk.CssProvider()
        self.listeners = []
        display = Gdk.Display.get_default()
        base = Gtk.CssProvider()
        base.load_from_path(str(data_file("style.css")))
        Gtk.StyleContext.add_provider_for_display(display, base, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)
        Gtk.StyleContext.add_provider_for_display(display, self.provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION + 1)
        for key in ("theme", "palette", "pure-black"):
            settings.connect(f"changed::{key}", lambda *_: self.apply())
        self.style.connect("notify::dark", lambda *_: self.apply())
        if self.style.find_property("accent-color"):
            self.style.connect("notify::accent-color", lambda *_: self.apply())
        self.apply()

    @property
    def dark(self):
        return self.style.get_dark()

    @property
    def accent(self) -> str:
        name = self.settings.get_string("palette")
        _, light, _, _, dark, _, _ = PALETTES.get(name, PALETTES["system"])
        if light is None:
            if self.style.find_property("accent-color-rgba"):
                c = self.style.get_accent_color().to_standalone_rgba(self.dark)
                return "#%02x%02x%02x" % tuple(round(v * 255) for v in (c.red, c.green, c.blue))
            return "#78aeed" if self.dark else "#1c71d8"
        return dark if self.dark else light

    @property
    def red(self) -> str:
        """Red-letter ink that reads well on the page."""
        return "#ff8a80" if self.dark else "#b3261e"

    @property
    def muted(self) -> str:
        return "#9a9996" if self.dark else "#6f6b66"

    def highlight(self, index: int) -> Gdk.RGBA:
        c = rgba(HIGHLIGHTS[index % len(HIGHLIGHTS)][1])
        c.alpha = 0.30 if self.dark else 0.50
        return c

    def tint(self, alpha=0.14) -> Gdk.RGBA:
        c = rgba(self.accent)
        c.alpha = alpha
        return c

    def apply(self):
        self.style.set_color_scheme([Adw.ColorScheme.DEFAULT, Adw.ColorScheme.FORCE_LIGHT, Adw.ColorScheme.FORCE_DARK][
            self.settings.get_enum("theme")])
        css = self._palette_css(self.settings.get_string("palette"), self.dark)
        self.provider.load_from_data(css, -1) if Gtk.get_minor_version() < 12 else self.provider.load_from_string(css)
        for fn in list(self.listeners):
            fn()

    def _palette_css(self, name, dark):
        label, la, lp, li, da, dp, di = PALETTES.get(name, PALETTES["system"])
        colors = {}
        if la is not None:
            accent, page, ink = (da, dp, di) if dark else (la, lp, li)
            if dark:
                colors = {"window_bg_color": mix(page, accent, 0.05), "view_bg_color": page, "headerbar_bg_color": mix(page, accent, 0.05),
                          "sidebar_bg_color": mix(page, accent, 0.09), "secondary_sidebar_bg_color": mix(page, accent, 0.06),
                          "card_bg_color": mix(page, accent, 0.10), "popover_bg_color": mix(page, accent, 0.12),
                          "dialog_bg_color": mix(page, accent, 0.09), "accent_fg_color": mix(accent, "#000000", 0.75)}
            else:
                colors = {"window_bg_color": mix(page, accent, 0.05), "view_bg_color": page, "headerbar_bg_color": mix(page, accent, 0.05),
                          "sidebar_bg_color": mix(page, accent, 0.10), "secondary_sidebar_bg_color": mix(page, accent, 0.06),
                          "card_bg_color": mix(page, "#ffffff", 0.6), "popover_bg_color": mix(page, "#ffffff", 0.5),
                          "dialog_bg_color": mix(page, accent, 0.05), "accent_fg_color": "#ffffff"}
            colors |= {"accent_color": accent, "accent_bg_color": accent, "sidebar_backdrop_color": colors["sidebar_bg_color"],
                       "secondary_sidebar_backdrop_color": colors["secondary_sidebar_bg_color"], "headerbar_backdrop_color": colors["window_bg_color"]}
            for part in ("window", "view", "headerbar", "sidebar", "secondary_sidebar", "card", "popover", "dialog"):
                colors[f"{part}_fg_color"] = ink
        if dark and self.settings.get_boolean("pure-black"):
            colors |= {k: "#000000" for k in ("window_bg_color", "view_bg_color", "headerbar_bg_color", "sidebar_bg_color",
                                              "secondary_sidebar_bg_color", "sidebar_backdrop_color", "headerbar_backdrop_color",
                                              "secondary_sidebar_backdrop_color")}
        return "\n".join(f"@define-color {k} {v};" for k, v in colors.items())


def idle(fn, *args):
    """Runs fn once when the main loop is free."""
    GLib.idle_add(lambda: (fn(*args), GLib.SOURCE_REMOVE)[1])
