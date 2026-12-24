"""The player under the text while a chapter is read aloud."""

from __future__ import annotations

from gi.repository import Gtk, Pango

from . import ui
from .bible import vid
from .narrator import FASTEST, SLOWEST, VOICES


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
        self.refresh()

    def _choices(self):
        voices = Gtk.ListBox(css_classes=["boxed-list"], selection_mode=Gtk.SelectionMode.NONE)
        self.checks = {}
        first = None
        for key, (name, about) in VOICES.items():
            check = Gtk.CheckButton(group=first, active=key == self.narrator.voice, valign=Gtk.Align.CENTER)
            first = first or check
            check.connect("toggled", lambda c, key=key: c.get_active() and not self._quiet and self.narrator.set_voice(key))
            row = ui.row(name, about)
            row.add_prefix(check)
            row.set_activatable_widget(check)
            self.checks[key] = check
            voices.append(row)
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
        body = ui.vbox(ui.label("Voice", "heading"), voices, ui.hbox(ui.label("Speed", "heading", hexpand=True), self.speed_label), ui.hbox(slower, self.speed, faster),
                       spacing=10, margin_top=10, margin_bottom=10, margin_start=10, margin_end=10, width_request=270)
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
        self.checks[n.voice].set_active(True)
        self.speed.set_value(n.speed)
        self.speed_label.set_text(times(n.speed))
        self._quiet = False
        if n.phase == "off":
            return
        self.title.set_text(self.win.bible.label(vid(*n.where, 0)))
        ready = n.length > 0
        self.detail.set_text({"failed": n.problem, "loading": "Getting the audio…"}.get(n.phase, f"Verse {n.verse} · {clock(n.at)} of {clock(n.length)}"))
        self.detail.set_tooltip_text(n.problem or None)
        icon, tip = {"playing": ("media-playback-pause-symbolic", "Pause"), "paused": ("media-playback-start-symbolic", "Play"),
                     "loading": ("media-playback-stop-symbolic", "Cancel"), "failed": ("view-refresh-symbolic", "Try again")}[n.phase]
        if self.main.get_icon_name() != icon:
            self.main.set_icon_name(icon)
            self.main.set_tooltip_text(tip)
        for w in (self.back, self.ahead, self.slider):
            w.set_visible(ready)
        if ready:
            self.slider.set_range(0, n.length)
            self.slider.set_value(n.at)
