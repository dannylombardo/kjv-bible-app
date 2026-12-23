"""Preferences, and the reading controls the style popover shares with it."""

from __future__ import annotations

import subprocess

from gi.repository import Adw, Gio, Gtk

from . import ui
from .paths import IN_FLATPAK
from .themes import FONTS, PALETTES

BIND = Gio.SettingsBindFlags.DEFAULT
TIMER = "kjv-bible-verse.timer"


def palette_picker(win):
    """Swatches that each show the palette's own page, ink and accent."""
    s = win.settings
    box = ui.WrapBox(spacing=8)
    first = None
    for key, (name, la, lp, li, da, dp, di) in PALETTES.items():
        b = Gtk.ToggleButton(css_classes=["palette"], tooltip_text=name, active=s.get_string("palette") == key)
        sample = Gtk.DrawingArea(content_width=74, content_height=54)
        sample.set_draw_func(_draw_palette, key)
        sample.set_overflow(Gtk.Overflow.HIDDEN)
        b.set_child(sample)
        b.update_property([Gtk.AccessibleProperty.LABEL], [name])
        if first:
            b.set_group(first)
        first = first or b
        b.connect("toggled", lambda b, k=key: b.get_active() and s.get_string("palette") != k and s.set_string("palette", k))
        s.connect("changed::palette", lambda _s, _k, b=b, k=key: b.set_active(s.get_string("palette") == k))
        win.theme.listeners.append(sample.queue_draw)
        b.connect("destroy", lambda _b, d=sample: d.queue_draw in win.theme.listeners and win.theme.listeners.remove(d.queue_draw))
        box.append(b)
    return box


def _draw_palette(area, cr, w, h, key):
    from .themes import rgba

    dark = Adw.StyleManager.get_default().get_dark()
    _, la, lp, li, da, dp, di = PALETTES[key]
    if la is None:
        la, lp, li, da, dp, di = "#3584e4", "#ffffff", "#2e3436", "#78aeed", "#1e1e1e", "#ffffff"
    accent, page, ink = (rgba(da), rgba(dp), rgba(di)) if dark else (rgba(la), rgba(lp), rgba(li))
    r = 11
    cr.new_sub_path()
    for x, y, a in ((w - r, r, -1.5708), (w - r, h - r, 0), (r, h - r, 1.5708), (r, r, 3.1416)):
        cr.arc(x, y, r, a, a + 1.5708)
    cr.close_path()
    cr.clip()
    cr.set_source_rgba(page.red, page.green, page.blue, 1)
    cr.paint()
    cr.set_source_rgba(accent.red, accent.green, accent.blue, 1)
    cr.rectangle(0, 0, w, 9)
    cr.fill()
    cr.select_font_face("Literata")
    cr.set_font_size(21)
    cr.set_source_rgba(ink.red, ink.green, ink.blue, 1)
    cr.move_to(11, 38)
    cr.show_text("Aa")
    if key == "system":
        cr.set_font_size(9)
        cr.move_to(38, 38)
        cr.show_text("Auto")


def spin_row(s, title, key, lo, hi, step, digits, subtitle=""):
    r = Adw.SpinRow.new_with_range(lo, hi, step)
    r.set_title(title)
    r.set_subtitle(subtitle)
    r.set_digits(digits)
    s.bind(key, r, "value", BIND)
    return r


def switch_row(s, title, key, subtitle=""):
    r = Adw.SwitchRow(title=title, subtitle=subtitle)
    s.bind(key, r, "active", BIND)
    return r


def font_row(win):
    """The bundled typefaces, each shown in itself, and every other font on the computer."""
    s = win.settings
    names = [f for f, _ in FONTS]
    system = sorted({f.get_name() for f in win.get_pango_context().list_families()} - set(names) if win.get_pango_context() else [], key=str.lower)
    names += system
    about = dict(FONTS)
    row = Adw.ComboRow(title="Typeface", model=Gtk.StringList.new(names), enable_search=True, expression=Gtk.PropertyExpression.new(Gtk.StringObject, None, "string"))
    f = Gtk.SignalListItemFactory()
    f.connect("setup", lambda _f, i: i.set_child(ui.vbox(ui.label("", wrap=False), ui.label("", "caption", "dim-label", wrap=False), spacing=0, margin_top=3, margin_bottom=3)))

    def bind(_f, i):
        name = i.get_item().get_string()
        top = i.get_child().get_first_child()
        top.set_markup(f'<span font_family="{ui.esc(name)}" size="large">{ui.esc(name)}</span>')
        top.get_next_sibling().set_text(about.get(name, "Installed on this computer"))

    f.connect("bind", bind)
    row.set_list_factory(f)
    if s.get_string("font") in names:
        row.set_selected(names.index(s.get_string("font")))
    row.connect("notify::selected", lambda *_: names[row.get_selected()] != s.get_string("font") and s.set_string("font", names[row.get_selected()]))
    return row


def _systemctl(*args):
    return subprocess.run(["systemctl", "--user", *args], capture_output=True, text=True, timeout=10)


def daily_row(win):
    """The morning notification is an ordinary systemd user timer, so it works with the app closed."""
    if IN_FLATPAK:
        return None
    try:
        state = _systemctl("is-enabled", TIMER).stdout.strip()
    except (OSError, subprocess.TimeoutExpired):
        return None
    if state not in ("enabled", "disabled"):
        return None  # not installed, or no systemd here
    row = Adw.SwitchRow(title="Verse of the day", subtitle="A notification each morning, even when the app is closed", active=state == "enabled")

    def changed(*_):
        result = _systemctl("enable" if row.get_active() else "disable", "--now", TIMER)
        if result.returncode:
            win.toast("Could not change the notification")

    row.connect("notify::active", changed)
    return row


def dialog(win):
    s = win.settings
    d = Adw.PreferencesDialog(title="Preferences", search_enabled=True)
    look = Adw.PreferencesPage(title="Appearance", icon_name="kjv-palette-symbolic")
    theme = Adw.ComboRow(title="Style", model=Gtk.StringList.new(["Follow system", "Light", "Dark"]), selected=s.get_enum("theme"))
    theme.connect("notify::selected", lambda *_: s.set_enum("theme", theme.get_selected()))
    look.add(ui.group("Window", None, theme, switch_row(s, "Black background", "pure-black", "In dark style, for OLED screens")))
    g = Adw.PreferencesGroup(title="Colors", description="“Auto” uses your desktop’s own colors and accent.")
    g.add(palette_picker(win))
    look.add(g)
    row = daily_row(win)
    if row:
        look.add(ui.group("Notifications", None, row))
    d.add(look)

    text = Adw.PreferencesPage(title="Reading", icon_name="kjv-text-symbolic")
    text.add(ui.group("Type", None, font_row(win), spin_row(s, "Size", "font-size", 9, 48, 0.5, 1), spin_row(s, "Weight", "font-weight", 300, 800, 50, 0),
                      spin_row(s, "Line height", "line-height", 1.1, 2.6, 0.05, 2), spin_row(s, "Letter spacing", "letter-spacing", -0.02, 0.2, 0.01, 2)))
    text.add(ui.group("Page", None, spin_row(s, "Column width", "page-width", 400, 1400, 20, 0), spin_row(s, "Space between verses", "verse-spacing", 0, 32, 1, 0),
                      switch_row(s, "Paragraphs", "paragraphs", "Run the verses together"), switch_row(s, "Justify", "justify")))
    text.add(ui.group("Text", None, switch_row(s, "Words of Christ in red", "red-letters"), switch_row(s, "Italics", "italics", "Words the translators supplied"),
                      switch_row(s, "Verse numbers", "verse-numbers"), switch_row(s, "Large first letter", "drop-cap"), switch_row(s, "Strong’s numbers", "strongs")))
    reset = Adw.ActionRow(title="Reset reading style", activatable=True)

    def do_reset(*_):
        from .reader import TEXT_KEYS

        for k in (*TEXT_KEYS, "page-width"):
            s.reset(k)
        d.close()

    reset.connect("activated", do_reset)
    text.add(ui.group(None, None, reset))
    d.add(text)

    ask = Adw.PreferencesPage(title="Assistant", icon_name="kjv-ask-symbolic")
    holder = {"group": None}

    def refresh():
        if holder["group"]:
            ask.remove(holder["group"])
        holder["group"] = ui.group("Models", "They run on this computer. Nothing you ask is sent anywhere.", *_models(win, refresh))
        ask.add(holder["group"])

    ask.add(ui.group(None, None, switch_row(s, "Use the graphics card", "assistant-gpu", "Faster on a recent card; falls back to the processor")))
    refresh()
    d.add(ask)
    return d


def _models(win, refresh):
    from .ask import model_rows

    return model_rows(win, refresh)
