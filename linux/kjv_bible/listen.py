"""The player under the text while a chapter is read aloud."""

from __future__ import annotations

from gi.repository import Gtk, Pango

from . import ui
from .bible import vid
from .narrator import FASTEST, FILES, SLOWEST, VOICES, ready


def clock(seconds):
    return f"{int(seconds) // 60}:{int(seconds) % 60:02}"


def times(speed):
    return f"{speed:g}×"


class ListenBar(Gtk.Revealer):
    def __init__(self, win, show_reading):
        super().__init__(transition_type=Gtk.RevealerTransitionType.SLIDE_UP)
        self.win, self.narrator = win, win.narrator
        n = self.narrator
        self._quiet = False
        self.title = ui.label("", "heading", wrap=False, ellipsize=Pango.EllipsizeMode.END)
        self.detail = ui.label("", "caption", "dim-label", "numeric", wrap=False, ellipsize=Pango.EllipsizeMode.END)
        about = Gtk.Button(child=ui.vbox(self.title, self.detail, spacing=0), css_classes=["flat"], tooltip_text="Show the verse being read")
        about.connect("clicked", lambda *_: show_reading())
        self.back = ui.button(icon="media-skip-backward-symbolic", tooltip="Previous verse", on_click=lambda: n.step(-1))
        self.main = ui.button(None, "media-playback-start-symbolic", n.toggle, "circular", "suggested-action")
        self.ahead = ui.button(icon="media-skip-forward-symbolic", tooltip="Next verse", on_click=lambda: n.step(1))
        self.slider = Gtk.Scale(hexpand=True, width_request=60)
        self.slider.set_range(0, 1)
        self.slider.update_property([Gtk.AccessibleProperty.LABEL], ["Position in the chapter"])
        self.slider.connect("change-value", self._dragged)
        self.choice = Gtk.MenuButton(css_classes=["flat"], tooltip_text="Voice and speed", popover=self._choices(), direction=Gtk.ArrowType.UP, always_show_arrow=False)
        close = ui.button(icon="window-close-symbolic", tooltip="Stop reading aloud", on_click=n.stop)
        self.set_child(ui.hbox(about, self.back, self.main, self.ahead, self.slider, self.choice, close, spacing=4, css_classes=["listen-bar"]))
        n.connect("changed", lambda *_: self.refresh())
        n.connect("voices", lambda *_: self.show_voices())
        n.connect("choose", lambda *_: self.choice.popup())
        self.refresh()

    def show_voices(self):
        """One row per voice: downloaded ones can be picked, the others downloaded."""
        n = self.narrator
        moving = {key: f"{d.done / 1e6:.0f} of {d.total / 1e6:.0f} MB" if d.done < d.total else "Almost ready…" for key, d in n.downloads.items() if not d.error}
        shown = [(ready(key), key in moving, key in n.downloads) for key in VOICES]
        if shown == self._shown:  # only a download moved on; its Cancel button stays where it is
            for key, text in moving.items():
                self.rows[key].set_subtitle(text)
            return
        self._shown = shown
        self.rows = {}
        self.voices.remove_all()
        self.checks = {}
        first = None
        for key, (name, about) in VOICES.items():
            d, have = n.downloads.get(key), ready(key)
            check = Gtk.CheckButton(group=first, active=have and key == n.voice, sensitive=have, valign=Gtk.Align.CENTER)
            first = first or check
            check.connect("toggled", lambda c, key=key: c.get_active() and not self._quiet and n.set_voice(key))
            if have:
                button = ui.button(None, "user-trash-symbolic", lambda key=key: n.delete(key), "flat", valign=Gtk.Align.CENTER, tooltip=f"Delete {name}")
            elif key in moving:
                about = moving[key]
                button = ui.button("Cancel", None, lambda key=key: n.cancel(key), valign=Gtk.Align.CENTER)
            else:
                about = f"{about} · {FILES[key].size}"
                if d:
                    about = f"The download stopped: {d.error}. It will continue where it left off."
                button = ui.button("Resume" if d else "Download", None, lambda key=key: n.download(key), valign=Gtk.Align.CENTER)
            row = ui.row(name, about, suffix=[button])
            row.add_prefix(check)
            if have:
                row.set_activatable_widget(check)
                self.checks[key] = check
            self.rows[key] = row
            self.voices.append(row)

    def _choices(self):
        self._shown = None
        self.voices = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        self.show_voices()
        self.speed = Gtk.Scale(hexpand=True, digits=1, draw_value=False)
        self.speed.set_range(SLOWEST, FASTEST)
        self.speed.set_increments(0.1, 0.1)
        self.speed.add_mark(1, Gtk.PositionType.BOTTOM, None)
        self.speed.update_property([Gtk.AccessibleProperty.LABEL], ["Reading speed"])
        self.speed.connect("value-changed", lambda s: self._quiet or self.narrator.set_speed(s.get_value()))
        self.speed_label = ui.label("", "numeric", wrap=False, xalign=1)
        change = lambda by: self.narrator.set_speed(self.narrator.speed + by)  # noqa: E731
        slower = ui.button(icon="list-remove-symbolic", tooltip="Slower", on_click=lambda: change(-0.1))
        faster = ui.button(icon="list-add-symbolic", tooltip="Faster", on_click=lambda: change(0.1))
        body = ui.vbox(ui.label("Voice", "heading"), self.voices, ui.label("Each voice is downloaded once and then works offline.", "caption", "dim-label"), ui.hbox(ui.label("Speed", "heading", hexpand=True), self.speed_label), ui.hbox(slower, self.speed, faster),
                       spacing=10, margin_top=10, margin_bottom=10, margin_start=10, margin_end=10, width_request=360)
        return Gtk.Popover(child=body)

    def _dragged(self, _scale, _scroll, value):
        self.narrator.seek(value)
        return True

    def refresh(self):
        n = self.narrator
        self.set_reveal_child(n.phase != "off")
        self._quiet = True
        name = VOICES[n.voice][0]
        self.choice.set_label(f"{name} {times(n.speed)}")
        if n.voice in self.checks:
            self.checks[n.voice].set_active(True)
        self.speed.set_value(n.speed)
        self.speed_label.set_text(times(n.speed))
        self._quiet = False
        if n.phase == "off":
            return
        self.title.set_text(self.win.bible.label(vid(*n.where, 0)))
        ready = n.length > 0
        self.detail.set_text(n.problem if n.phase == "failed" else f"Verse {n.verse} · {clock(n.at)} of {clock(n.length)}")
        self.detail.set_tooltip_text(n.problem or None)
        icon, tip = {"playing": ("media-playback-pause-symbolic", "Pause"), "paused": ("media-playback-start-symbolic", "Play"),
                     "failed": ("view-refresh-symbolic", "Try again")}[n.phase]
        if self.main.get_icon_name() != icon:
            self.main.set_icon_name(icon)
            self.main.set_tooltip_text(tip)
        for w in (self.back, self.ahead, self.slider):
            w.set_visible(ready)
        if ready:
            self.slider.set_range(0, n.length)
            self.slider.set_value(n.at)
