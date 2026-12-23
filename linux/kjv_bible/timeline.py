"""The Bible timeline: a chart you can pan and zoom, and sortable tables."""

from __future__ import annotations

import math

from gi.repository import Adw, Gdk, Gio, GLib, GObject, Gtk, Pango, PangoCairo

from . import ui
from .bible import ETERNITY, FUTURE, span_label, year_label
from .themes import rgba

FIRST = -4010.0
# The chart squeezes the church age (AD 100 to the Lord's coming, length unknown) into a short shaded gap,
# then lays out the prophesied future in years after his coming.
GAP_START, GAP = 100.0, 220.0
FUTURE_X = GAP_START + GAP


def to_x(year):
    if year <= GAP_START:
        return year
    if year < FUTURE:
        return GAP_START + (year - GAP_START) / (FUTURE - GAP_START) * GAP
    return FUTURE_X + year - FUTURE


def from_x(x):
    if x <= GAP_START:
        return x
    return FUTURE if x < FUTURE_X else FUTURE + x - FUTURE_X


LAST = to_x(ETERNITY) + 5
KINDS = {"era": "Era", "event": "Event", "person": "Lifetime", "judah": "King of Judah", "israel": "King of Israel", "united": "King of all Israel",
         "prophet": "Prophet", "dispensation": "Dispensation", "book": "Book of the Bible"}
RIGHT, EVIL = "#2e7d32", "#c62828"
ERA_COLORS = ["#8d6e4a", "#5c8a72", "#b98a2f", "#a65a3a", "#c27b2c", "#4f7f8f", "#7a5aa6", "#a0465a", "#5b6b7a", "#6f8f3f", "#8a8378", "#b3261e", "#2f6fb0", "#6b8e9f",
              "#7d3b3b", "#c29a2b", "#4a7fc1"]


def length_label(t):
    y = t.end - t.start
    if t.end >= ETERNITY - 1:
        return "for ever"
    if t.start < FUTURE - 1 <= t.end:
        return ""
    if y >= 1.5:
        return f"{round(y)} years"
    if y >= 0.95:
        return "1 year"
    return f"{round(y * 12)} months" if y >= 1.5 / 12 else ""


def pack(items, gap, extent):
    """Puts bars into rows so none overlap: {id: row}."""
    ends, out = [], {}
    for t in sorted(items, key=lambda t: extent(t)[0]):
        s, e = extent(t)
        row = next((i for i, x in enumerate(ends) if x + gap <= s), len(ends))
        ends[row : row + 1] = [e]
        out[t.id] = row
    return out


class Chart(Gtk.DrawingArea):
    __gsignals__ = {"picked": (GObject.SignalFlags.RUN_FIRST, None, (int,))}
    AXIS, STRIP, GAP_Y = 30, 34, 26

    def __init__(self, win, items):
        super().__init__(hexpand=True, vexpand=True, focusable=True, has_tooltip=True)
        self.win, self.items = win, items
        self.update_property([Gtk.AccessibleProperty.LABEL], ["Bible timeline chart. The same items are in the Events, Kings and Books tables."])
        self.start, self.scale, self.top, self.selected = FIRST, 0.0, 0.0, None
        self.hits, self._anim, self._drag, self._pointer = [], None, None, (0, 0)
        kinds = lambda *k: [t for t in items if t.kind in k]
        self.eras = kinds("era")
        people, prophets, books = kinds("person"), kinds("prophet"), kinds("book")
        zero = {t.id: 0 for t in items}  # one row; None is packed into rows as it is drawn
        self.lanes = [("ERAS", self.eras, zero, 28), ("DISPENSATIONS", kinds("dispensation"), zero, 26), ("PATRIARCHS", people, None, 22),
                      ("EVENTS", kinds("event"), None, 22), ("KINGS OF JUDAH", kinds("united", "judah"), zero, 26), ("KINGS OF ISRAEL", kinds("israel"), zero, 26),
                      ("PROPHETS", prophets, None, 22), ("BOOKS   ■ written   ▬ takes place", books, None, 22)]
        self.packed, self._packed_scale = {}, None
        self.rows = {name: 6 if name == "EVENTS" else 1 for name, *_ in self.lanes}
        self.height = 0
        self.set_draw_func(self._draw)
        self.connect("resize", self._resized)
        self.connect("query-tooltip", self._tip)

        scroll = Gtk.EventControllerScroll(flags=Gtk.EventControllerScrollFlags.BOTH_AXES | Gtk.EventControllerScrollFlags.KINETIC)
        scroll.connect("scroll", self._scroll)
        scroll.connect("decelerate", self._fling)
        self.add_controller(scroll)
        drag = Gtk.GestureDrag()
        drag.connect("drag-begin", self._drag_begin)
        drag.connect("drag-update", self._drag_update)
        drag.connect("drag-end", self._drag_end)
        self.add_controller(drag)
        zoom = Gtk.GestureZoom()
        zoom.connect("begin", lambda *_: setattr(self, "_zoom0", self.scale))
        zoom.connect("scale-changed", lambda g, f: self.zoom_at(self._zoom0 * f / self.scale, g.get_bounding_box_center()[1]))
        self.add_controller(zoom)
        motion = Gtk.EventControllerMotion()
        motion.connect("motion", self._motion)
        self.add_controller(motion)
        keys = Gtk.EventControllerKey()
        keys.connect("key-pressed", self._key)
        self.add_controller(keys)
        win.theme.listeners.append(self.queue_draw)

    # ------------------------------------------------------------------ View

    def _pack(self):
        """Names take the same room at any zoom, so which bars can share a row changes with it."""
        if self._packed_scale == self.scale:
            return
        self._packed_scale = self.scale
        for name, ts, rows, _ in self.lanes:
            if rows is None and name != "EVENTS":
                self.packed[name] = pack(ts, 8 / self.scale, self._extent)
                self.rows[name] = max(self.packed[name].values()) + 1
        self.height = 16 + sum(self.GAP_Y + self.rows[n] * h for n, _, _, h in self.lanes)

    def _extent(self, t):
        lo, hi = to_x(t.start), to_x(t.end)
        need = self._measure(t.title, weight=400 if t.kind == "book" else 600)
        if t.kind == "book":
            hi = max(hi, to_x(t.w_end), lo + 4 / self.scale, to_x(t.w_start) + 9 / self.scale) + (need + 5) / self.scale
            lo = min(lo, to_x(t.w_start))
        elif (hi - lo) * self.scale < need + 12:
            hi = max(hi, lo + 6 / self.scale) + (need + 5) / self.scale
        return lo, hi

    def _min_scale(self):
        return max(1, self.get_width()) / (LAST - FIRST)

    def _clamp(self):
        w = max(1, self.get_width())
        self.scale = max(self._min_scale(), min(w / 3, self.scale))
        self.start = max(FIRST, min(LAST - w / self.scale, self.start))
        self._pack()
        self.top = max(0, min(self.height - (self.get_height() - self.AXIS - self.STRIP), self.top))
        self.queue_draw()

    def _resized(self, *_):
        if not self.scale:
            self.scale = self._min_scale()
            GLib.idle_add(lambda: (self.zoom_to(-2000, 110, animate=False) if not self.selected else self.show_item(self.selected), False)[1])
        self._clamp()

    def zoom_at(self, factor, x):
        year = self.start + x / self.scale
        self.scale *= factor
        self._clamp()
        self.start = year - x / self.scale
        self._clamp()

    def zoom_to(self, a, b, animate=True):
        w = self.get_width()
        if w <= 1:
            return
        pad = (b - a) * 0.05 + 1
        scale = max(self._min_scale(), min(w / 3, w / (b - a + 2 * pad)))
        start = (a + b) / 2 - w / scale / 2
        if self._anim:
            self._anim.pause()
        if not animate:
            self.scale, self.start = scale, start
            return self._clamp()
        s0, x0 = self.scale, self.start + w / self.scale / 2
        x1 = start + w / scale / 2

        def step(t):
            self.scale = math.exp(math.log(s0) + (math.log(scale) - math.log(s0)) * t)
            self.start = x0 + (x1 - x0) * t - w / self.scale / 2
            self._clamp()

        self._anim = Adw.TimedAnimation.new(self, 0, 1, 550, Adw.CallbackAnimationTarget.new(step))
        self._anim.play()

    def show_item(self, t):
        self.selected = t
        a, b = to_x(t.start), to_x(t.end)
        room = max(12, (b - a) * 0.6)
        if self.get_width() > 1 and self.scale:
            self.zoom_to(a - room, b + room)
            y = 0
            for name, ts, rows, h in self.lanes:
                if t in ts:
                    self.top = y - 60
                y += self.GAP_Y + self.rows[name] * h
        self._clamp()

    # ------------------------------------------------------------------ Input

    def _scroll(self, c, dx, dy):
        state = c.get_current_event_state()
        unit = 1 if c.get_unit() == Gdk.ScrollUnit.SURFACE else 60
        if state & Gdk.ModifierType.CONTROL_MASK:
            self.zoom_at(math.exp(-dy * (0.01 if unit == 1 else 0.18)), self._pointer[0])
        else:
            if state & Gdk.ModifierType.SHIFT_MASK and not dx:
                dx, dy = dy, 0
            self.start += dx * unit / self.scale
            self.top += dy * unit
            self._clamp()
        return True

    def _fling(self, _c, vx, vy):
        self._glide(vx, vy)

    def _glide(self, vx, vy):
        if abs(vx) + abs(vy) < 60:
            return
        state = [vx, vy, None]

        def tick(_w, clock):
            now = clock.get_frame_time() / 1e6
            dt = min(0.05, now - state[2]) if state[2] else 0.016
            state[2] = now
            self.start += state[0] * dt / self.scale
            self.top += state[1] * dt
            self._clamp()
            decay = math.exp(-4 * dt)
            state[0], state[1] = state[0] * decay, state[1] * decay
            return abs(state[0]) + abs(state[1]) > 8 and self._drag is None

        self.add_tick_callback(tick)

    def _drag_begin(self, _g, x, y):
        self.grab_focus()
        self._drag = (self.start, self.top, x, y, [])

    def _drag_update(self, g, dx, dy):
        s, t, x, y, track = self._drag
        if y < self.STRIP:  # the overview: drag the window along it
            self.start = FIRST + (x + dx) / self.get_width() * (LAST - FIRST) - self.get_width() / self.scale / 2
        else:
            self.start, self.top = s - dx / self.scale, t - dy
            track.append((GLib.get_monotonic_time() / 1e6, dx, dy))
        self._clamp()

    def _drag_end(self, _g, dx, dy):
        _, _, x, y, track = self._drag
        self._drag = None
        if abs(dx) + abs(dy) < 5:
            return self._click(x, y)
        now = GLib.get_monotonic_time() / 1e6
        recent = [t for t in track if now - t[0] < 0.1]
        if len(recent) > 1 and recent[-1][0] > recent[0][0]:
            (t0, x0, y0), (t1, x1, y1) = recent[0], recent[-1]
            self._glide((x0 - x1) / (t1 - t0), (y0 - y1) / (t1 - t0))

    def _click(self, x, y):
        if y < self.STRIP:
            year = FIRST + x / self.get_width() * (LAST - FIRST)
            era = next((e for e in self.eras if to_x(e.start) <= year < to_x(e.end)), None)
            if era:
                self.zoom_to(to_x(era.start), to_x(era.end))
            return
        t = self._at(x, y)
        self.selected = t
        self.queue_draw()
        self.emit("picked", t.id if t else 0)

    def _at(self, x, y):
        if y < self.STRIP + self.AXIS:
            return None
        near = [(max(x0 - x, x - x1, 0), t) for x0, y0, x1, y1, t in self.hits if y0 <= y <= y1 and x0 - 5 <= x <= x1 + 5]
        return min(near, key=lambda n: n[0])[1] if near else None

    def _motion(self, _c, x, y):
        self._pointer = (x, y)
        over = y < self.STRIP or self._at(x, y)
        self.set_cursor_from_name("pointer" if over else "grab")

    def _tip(self, _w, x, y, _kb, tip):
        t = self._at(x, y)
        if not t:
            return False
        tip.set_markup(f"<b>{ui.esc(t.title)}</b>\n{span_label(t.start, t.end)}")
        return True

    def _key(self, _c, key, _code, _state):
        w = self.get_width()
        if key in (Gdk.KEY_Left, Gdk.KEY_Right):
            self.start += (1 if key == Gdk.KEY_Right else -1) * w * 0.15 / self.scale
        elif key in (Gdk.KEY_Up, Gdk.KEY_Down):
            self.top += 60 if key == Gdk.KEY_Down else -60
        elif key in (Gdk.KEY_plus, Gdk.KEY_equal, Gdk.KEY_KP_Add):
            self.zoom_at(1.4, w / 2)
        elif key in (Gdk.KEY_minus, Gdk.KEY_KP_Subtract):
            self.zoom_at(1 / 1.4, w / 2)
        elif key == Gdk.KEY_Home:
            self.zoom_to(FIRST + 6, LAST - 5)
        else:
            return False
        self._clamp()
        return True

    # ------------------------------------------------------------------ Drawing

    def _text(self, cr, text, x, y, color, alpha=1.0, size=9.0, weight=400, width=None):
        layout = self._layout
        d = self._font
        d.set_size(int(size * Pango.SCALE))
        d.set_weight(weight)
        layout.set_font_description(d)
        layout.set_width(int(width * Pango.SCALE) if width else -1)
        layout.set_text(text)
        cr.set_source_rgba(color.red, color.green, color.blue, alpha)
        cr.move_to(x, y)
        PangoCairo.show_layout(cr, layout)
        return layout.get_pixel_size()[0]

    def _measure(self, text, size=9.0, weight=400):
        if not self._layout:
            self._layout, self._font = self.create_pango_layout(""), Pango.FontDescription("Inter")
        key = (text, size, weight)
        if key not in self._widths:
            d = self._font
            d.set_size(int(size * Pango.SCALE))
            d.set_weight(weight)
            self._layout.set_font_description(d)
            self._layout.set_width(-1)
            self._layout.set_text(text)
            self._widths[key] = self._layout.get_pixel_size()[0]
        return self._widths[key]

    _widths: dict = {}
    _layout = None

    def _bar(self, cr, x0, y, x1, h, color, alpha, r=4):
        w = max(x1 - x0, 2)
        r = min(r, w / 2, h / 2)
        cr.new_sub_path()
        cr.arc(x0 + w - r, y + r, r, -math.pi / 2, 0)
        cr.arc(x0 + w - r, y + h - r, r, 0, math.pi / 2)
        cr.arc(x0 + r, y + h - r, r, math.pi / 2, math.pi)
        cr.arc(x0 + r, y + r, r, math.pi, 1.5 * math.pi)
        cr.close_path()
        cr.set_source_rgba(color.red, color.green, color.blue, alpha)
        cr.fill()

    def _draw(self, _a, cr, w, h):
        self._layout = self.create_pango_layout("")
        self._layout.set_ellipsize(Pango.EllipsizeMode.END)
        self._font = Pango.FontDescription("Inter")
        fg, accent = self.get_color(), rgba(self.win.theme.accent)
        dark = self.win.theme.dark
        white = rgba("#ffffff")
        X = lambda d: (d - self.start) * self.scale
        self.hits = []
        body = self.STRIP + self.AXIS

        # The church age, whose length nobody knows
        g0, g1 = X(GAP_START), X(FUTURE_X)
        if g1 > 0 and g0 < w:
            cr.set_source_rgba(accent.red, accent.green, accent.blue, 0.07)
            cr.rectangle(g0, self.STRIP, g1 - g0, h)
            cr.fill()
        self._axis(cr, w, h, fg, X)

        cr.save()
        cr.rectangle(0, body, w, h - body)
        cr.clip()
        y = body - self.top + 4
        for name, items, rows, rh in self.lanes:
            lane_h = self.GAP_Y + self.rows[name] * rh
            if y + lane_h > body and y < h:
                self._text(cr, name, 12, y + 7, accent, size=7.5, weight=700)
                self._lane(cr, name, items, rows, rh, y + self.GAP_Y - 2, w, fg, white, dark, X)
            y += lane_h
        cr.restore()
        self._overview(cr, w, fg)

    def _lane(self, cr, name, items, rows, rh, y0, w, fg, white, dark, X):
        kind = items[0].kind
        rows = rows or self.packed.get(name)
        if rows is None:
            return self._events(cr, items, rh, y0, w, fg, X)
        for i, t in enumerate(items):
            lo, hi = to_x(t.start), to_x(t.end)
            if kind == "book":
                lo, hi = min(lo, to_x(t.w_start)), max(hi, to_x(t.w_end))
            x0, x1 = X(lo), X(hi)
            label_room = 160 if kind in ("book", "prophet", "person") else 0
            if x1 + label_room < 0 or x0 > w:
                continue
            y = y0 + rows[t.id] * rh
            chosen = t is self.selected
            if kind == "book":
                a, b = X(to_x(t.start)), X(to_x(t.end))
                self._bar(cr, a, y + rh / 2 - 3, max(b, a + 4), 5, rgba("#5b8def"), 0.85, 2)
                wa, wb = X(to_x(t.w_start)), X(to_x(t.w_end))
                self._bar(cr, wa, y + 4, max(wb, wa + 9), rh - 9, rgba("#c0841a"), 0.95, 2)
                tx = max(x1, wa + 9, a + 4) + 5
                tw = self._text(cr, t.title, tx, y + 3, fg, 0.9 if not chosen else 1, weight=700 if chosen else 400)
                self.hits.append((x0, y, tx + tw, y + rh, t))
                continue
            if kind == "era":
                color = rgba(ERA_COLORS[i % len(ERA_COLORS)])
            elif kind == "dispensation":
                color = rgba("#4f6d8f" if i % 2 else "#6b8fb5")
            elif t.tag in ("right", "evil"):
                color = rgba(RIGHT if t.tag == "right" else EVIL)
            elif kind in ("judah", "israel", "united"):
                color = rgba("#8a8378")
            else:
                color = rgba("#8a6d3b" if kind == "person" else "#6a4c93")
            if kind == "prophet":
                x1 = max(x1, x0 + 6)
            pad = 1.5
            self._bar(cr, x0 + 0.5, y + pad, max(x1 - 0.5, x0 + 2), rh - 2 * pad - 1, color, 1 if chosen else 0.88)
            if chosen:
                cr.set_source_rgba(fg.red, fg.green, fg.blue, 0.9)
                cr.set_line_width(2)
                cr.rectangle(x0, y + pad - 0.5, max(x1 - x0, 3), rh - 2 * pad)
                cr.stroke()
            # The name stays on screen while its bar is only partly visible.
            left, right = max(x0, 0), min(x1, w)
            need = self._measure(t.title, weight=600)
            ty = y + (rh - 15) / 2 - 0.5
            fits = x1 - x0 >= need + 12
            if right - left > (min(need, 40) + 12 if fits else 52) and (fits or not label_room):
                self._text(cr, t.title, left + 6, ty, white, weight=600, width=right - left - 10)
                self.hits.append((x0, y, x1, y + rh, t))
            elif label_room and not fits:
                tw = self._text(cr, t.title, x1 + 5, ty, fg, 0.9)
                self.hits.append((x0, y, x1 + 5 + tw, y + rh, t))
            else:
                self.hits.append((x0, y, x1, y + rh, t))

    def _events(self, cr, items, rh, y0, w, fg, X):
        """Dots with names, as many as fit: the rest appear as you zoom in."""
        free = [-1e9] * self.rows["EVENTS"]
        accent = rgba(self.win.theme.accent)
        for t in items:
            x = X(to_x(t.start))
            if x < -220 or x > w + 10:
                continue
            need = self._measure(t.title) + 22
            row = next((i for i, end in enumerate(free) if end <= x - 4), None)
            chosen = t is self.selected
            if row is None:
                if not chosen:
                    continue
                row = len(free) - 1
            free[row] = x + need
            y = y0 + row * rh
            x1 = X(to_x(t.end))
            if x1 - x > 6:
                self._bar(cr, x, y + rh - 4, x1, 2, accent, 0.5, 1)
            cr.arc(x + 4, y + rh / 2, 5.5 if chosen else 3.5, 0, 2 * math.pi)
            cr.set_source_rgba(accent.red, accent.green, accent.blue, 1)
            cr.fill()
            self._text(cr, t.title, x + 13, y + 3, fg, 1 if chosen else 0.88, weight=700 if chosen else 400)
            self.hits.append((x, y, x + need - 8, y + rh, t))

    def _axis(self, cr, w, h, fg, X):
        years = w / self.scale
        step = next((s for s in (1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000) if s * self.scale > 78), 1000)
        cr.set_line_width(1)

        def tick(x, text):
            cr.set_source_rgba(fg.red, fg.green, fg.blue, 0.10)
            cr.move_to(round(x) + 0.5, self.STRIP + 22)
            cr.line_to(round(x) + 0.5, h)
            cr.stroke()
            self._text(cr, text, x + 4, self.STRIP + 7, fg, 0.7, 8.5)

        # BC years count down to 1 with no year 0, so label from the year number itself.
        lo, hi = self.start, self.start + years
        n = math.ceil(max(1, 1 - min(hi, 0)) / step) * step
        while 1 - n >= lo:
            tick(X(1 - n), f"{n:,} BC".replace(",", "") if n else "")
            n += step
        n = max(1, math.ceil(max(lo, 1) / step) * step)
        if lo <= 1 <= hi and step > 1:
            tick(X(1), "AD 1")
        while n <= min(hi, GAP_START):
            if n > 1 or step == 1:
                tick(X(n), f"AD {n}")
            n += step
        if hi > GAP_START and lo < FUTURE_X:
            a, b = max(X(GAP_START), 0), min(X(FUTURE_X), w)
            if b - a > 90:
                self._text(cr, "The church age", a + 8, self.STRIP + 7, rgba(self.win.theme.accent), 1, 8.5, 600)
        if hi > FUTURE_X:
            n = 0
            while FUTURE_X + n <= hi:
                if FUTURE_X + n >= lo:
                    tick(X(FUTURE_X + n), "The Lord’s coming" if n == 0 and step * self.scale > 60 else f"+{n} years")
                n += step

    def _overview(self, cr, w, fg):
        """All of history in one strip, with the part you are looking at framed."""
        k = w / (LAST - FIRST)
        for i, e in enumerate(self.eras):
            c = rgba(ERA_COLORS[i % len(ERA_COLORS)])
            x0, x1 = (to_x(e.start) - FIRST) * k, (to_x(e.end) - FIRST) * k
            cr.set_source_rgba(c.red, c.green, c.blue, 0.85)
            cr.rectangle(x0, 0, max(1, x1 - x0 - 1), self.STRIP - 8)
            cr.fill()
            if x1 - x0 > 46:
                self._text(cr, e.title, x0 + 6, 6, rgba("#ffffff"), 1, 8, 600, x1 - x0 - 10)
        a, b = (self.start - FIRST) * k, (self.start + w / self.scale - FIRST) * k
        cr.set_source_rgba(fg.red, fg.green, fg.blue, 0.95)
        cr.set_line_width(2)
        cr.rectangle(a + 1, 1, max(4, b - a - 2), self.STRIP - 10)
        cr.stroke()


class Row(GObject.Object):
    def __init__(self, item, passage):
        super().__init__()
        self.item, self.passage = item, passage


class TimelinePage(Adw.Bin):
    name = "timeline"

    def __init__(self, win):
        super().__init__()
        self.win, self.bible = win, win.bible
        items = self.bible.timeline
        self.by_id = {t.id: t for t in items}
        bar = ui.header(win)
        self.stack = Adw.ViewStack()
        self.chart = Chart(win, items)
        self.chart.connect("picked", lambda _c, i: self.detail(self.by_id.get(i)))
        tools = ui.hbox(ui.button(None, "zoom-out-symbolic", lambda: self.chart.zoom_at(1 / 1.6, self.chart.get_width() / 2), "circular", tooltip="Zoom out (−)"),
                        ui.button(None, "zoom-in-symbolic", lambda: self.chart.zoom_at(1.6, self.chart.get_width() / 2), "circular", tooltip="Zoom in (+)"),
                        ui.button(None, "zoom-fit-best-symbolic", lambda: self.chart.zoom_to(FIRST + 6, LAST - 5), "circular", tooltip="All of history (Home)"),
                        spacing=4, css_classes=["kjv-floating"], halign=Gtk.Align.END, valign=Gtk.Align.END, margin_end=16, margin_bottom=16)
        over = Gtk.Overlay(child=self.chart)
        over.add_overlay(tools)
        self.stack.add_titled_with_icon(over, "chart", "Chart", "kjv-timeline-symbolic")
        self.stack.add_titled_with_icon(self._table([t for t in items if t.kind in ("event", "person")]), "events", "Events", "view-list-symbolic")
        self.stack.add_titled_with_icon(self._table([t for t in items if t.kind in ("united", "judah", "israel", "prophet")], reign=True), "kings", "Kings", "kjv-crown-symbolic")
        self.stack.add_titled_with_icon(self._table([t for t in items if t.kind == "book"], book=True), "books", "Books", "kjv-read-symbolic")
        self.bar, self.switcher = bar, Adw.ViewSwitcher(stack=self.stack, policy=Adw.ViewSwitcherPolicy.WIDE)
        bar.set_title_widget(self.switcher)
        self.bottom = Adw.ViewSwitcherBar(stack=self.stack)
        self.panel = Adw.Bin()
        self.split = Adw.OverlaySplitView(sidebar_position=Gtk.PackType.END, show_sidebar=False, sidebar=self.panel, content=self.stack,
                                          min_sidebar_width=290, max_sidebar_width=360)
        view = ui.page(bar, self.split)
        view.add_bottom_bar(self.bottom)
        self.set_child(view)

    def set_narrow(self, narrow):
        self.split.set_collapsed(narrow)
        self.bottom.set_reveal(narrow)
        self.bar.set_title_widget(Adw.WindowTitle(title="Timeline") if narrow else self.switcher)

    def open(self, arg=None):
        t = self.by_id.get(arg)
        if t:
            self.stack.set_visible_child_name("chart")
            self.chart.show_item(t)
            self.detail(t)

    def _table(self, items, reign=False, book=False):
        store = Gio.ListStore(item_type=Row)
        store.splice(0, 0, [Row(t, self.bible.label(t.verse) if t.verse else "") for t in items])
        view = Gtk.ColumnView(css_classes=["data-table"], single_click_activate=True, show_row_separators=True)

        def column(title, text, key, expand=False, css=None):
            f = Gtk.SignalListItemFactory()

            def setup(_f, i):
                i.set_child(ui.label("", wrap=False, ellipsize=Pango.EllipsizeMode.END, margin_top=3, margin_bottom=3))

            def bind(_f, i):
                lab = i.get_child()
                lab.set_text(text(i.get_item()))
                if css:
                    lab.set_css_classes(css(i.get_item().item))

            f.connect("setup", setup)
            f.connect("bind", bind)
            c = Gtk.ColumnViewColumn(title=title, factory=f, expand=expand, resizable=True)

            def compare(a, b, _d):
                x, y = key(a), key(b)
                return (x > y) - (x < y)

            c.set_sorter(Gtk.CustomSorter.new(compare, None))
            view.append_column(c)
            return c

        if book:
            column("Book", lambda r: r.item.title, lambda r: int(r.item.tag), True)
            first = column("Written", lambda r: span_label(r.item.w_start, r.item.w_end), lambda r: r.item.w_start)
            column("Takes place", lambda r: span_label(r.item.start, r.item.end), lambda r: r.item.start)
            column("Writer", lambda r: r.item.note, lambda r: r.item.note)
        else:
            first = column("Date", lambda r: span_label(r.item.start, r.item.end), lambda r: (r.item.start, r.item.id))
            column("Name" if reign else "Event", lambda r: r.item.title, lambda r: r.item.title, True)
            if reign:
                column("Role", lambda r: KINDS[r.item.kind], lambda r: r.item.kind)
                column("In the sight of the LORD", lambda r: {"right": "Did right", "evil": "Did evil"}.get(r.item.tag, ""), lambda r: r.item.tag,
                       css=lambda t: {"right": ["success"], "evil": ["error"]}.get(t.tag, []))
            column("Passage", lambda r: r.passage, lambda r: r.item.verse)
        model = Gtk.SortListModel(model=store, sorter=view.get_sorter())
        view.set_model(Gtk.NoSelection(model=model))
        view.sort_by_column(first, Gtk.SortType.ASCENDING)
        view.connect("activate", lambda _v, i: self.detail(model.get_item(i).item))
        return Gtk.ScrolledWindow(child=view, vexpand=True)

    def detail(self, t):
        if self.split.get_width():
            self.split.set_show_sidebar(t is not None)
        else:  # sliding it in before the page has a size confuses the split view
            GLib.idle_add(lambda: (self.split.set_show_sidebar(t is not None), False)[1], priority=GLib.PRIORITY_LOW)
        if t is None:
            return
        w, bible = self.win, self.bible
        length = length_label(t)
        kids = [ui.hbox(ui.label(KINDS[t.kind], "caption-heading", "accent", hexpand=True), ui.button(None, "window-close-symbolic", lambda: self.detail(None), "flat", "circular", tooltip="Close")),
                ui.label(t.title, "title-2"),
                ui.label(span_label(t.start, t.end) + (f" · {length}" if length and t.kind != "book" else ""), "dim-label")]
        if t.tag in ("right", "evil"):
            kids.append(ui.label("Did that which was right in the sight of the LORD" if t.tag == "right" else "Did evil in the sight of the LORD", "badge", "good" if t.tag == "right" else "bad", halign=Gtk.Align.START))
        if t.kind == "book":
            kids.append(ui.group(None, "Traditional dates. Book dates are approximate.", ui.row(span_label(t.w_start, t.w_end), "Written"),
                                 ui.row(span_label(t.start, t.end), "Takes place"), ui.row(t.note, "Writer")))
        elif t.note:
            kids.append(ui.label(t.note, "verse-text"))
        verse = bible.verse(t.verse) if t.verse else None
        if verse:
            kids.append(ui.group(None, None, ui.row(bible.label(verse.id), verse.text, lines=6, on_click=lambda: w.open_verse(verse.id))))
        buttons = ui.WrapBox(spacing=8)
        if t.place:
            buttons.append(ui.button("Show on Map", "kjv-pin-symbolic", lambda: w.go("atlas", ("place", t.place))))
        if self.stack.get_visible_child_name() != "chart":
            buttons.append(ui.button("Show on Chart", "kjv-timeline-symbolic", lambda: w.go("timeline", t.id)))
        kids.append(buttons)
        if t.start < FUTURE:
            kids.append(ui.label("Dates after Ussher, as printed in older KJV Bibles.", "caption", "dim-label", margin_top=10))
        self.panel.set_child(Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, child=ui.vbox(*kids, spacing=10, margin_top=10, margin_bottom=24, margin_start=14, margin_end=14)))
