"""The Bible atlas: places and journeys on a map that also works offline."""

from __future__ import annotations

import gzip
import json
import logging
import math
import sqlite3

import gi

gi.require_version("Shumate", "1.0")
gi.require_version("Soup", "3.0")
from gi.repository import Adw, Gdk, Gio, GLib, Gtk, Pango, PangoCairo, Shumate, Soup

from . import ui
from .bible import book_of, chapter_of, span_label, verse_of
from .paths import CACHE, data_file
from .themes import rgba

log = logging.getLogger(__name__)
TILEJSON = "https://tiles.openfreemap.org/planet"
CREDIT = "© OpenStreetMap contributors · OpenMapTiles · OpenFreeMap · Natural Earth"
# Where the map opens: Canaan, from Dan to Beersheba and over Jordan.
HOME = (31.9, 35.3, 7.4)


def style(dark):
    """One style for the bundled map and the online tiles, drawn like an old printed atlas."""
    if dark:
        land, water, river, line, sand, wood, town, road, ink, sea = ("#2a241c", "#14242e", "#2f5363", "#3a5a68", "#332b20", "#2b3021", "#3a3228", "#4a3f31", "#b9a98d", "#6d98ab")
    else:
        land, water, river, line, sand, wood, town, road, ink, sea = ("#f3e9d2", "#a9c9d3", "#7fb0c0", "#86aab4", "#f0dfb9", "#dde0b8", "#e6d8bd", "#dcc9a5", "#6b5b45", "#3d7388")
    zoom = lambda *stops: ["interpolate", ["linear"], ["zoom"], *stops]
    name = ["coalesce", ["get", "name:en"], ["get", "name_en"], ["get", "name:latin"], ["get", "name"]]
    text = lambda size, color: {"text-field": name, "text-font": ["Literata"], "text-size": size, "text-padding": 6}
    return json.dumps({"version": 8, "sources": {"v": {"type": "vector", "tiles": ["unused"], "minzoom": 0, "maxzoom": 14}}, "layers": [
        {"id": "land", "type": "background", "paint": {"background-color": land}},
        {"id": "sand", "type": "fill", "source": "v", "source-layer": "landcover", "filter": ["==", ["get", "class"], "sand"], "paint": {"fill-color": sand}},
        {"id": "green", "type": "fill", "source": "v", "source-layer": "landcover", "filter": ["match", ["get", "class"], ["wood", "grass", "farmland"], True, False],
         "paint": {"fill-color": wood, "fill-opacity": 0.6}},
        {"id": "town", "type": "fill", "source": "v", "source-layer": "landuse", "minzoom": 9, "filter": ["==", ["get", "class"], "residential"], "paint": {"fill-color": town}},
        {"id": "river", "type": "line", "source": "v", "source-layer": "waterway", "filter": ["match", ["get", "class"], ["river", "canal"], True, False],
         "paint": {"line-color": river, "line-width": zoom(4, 0.5, 8, 1.4, 12, 3)}},
        {"id": "water", "type": "fill", "source": "v", "source-layer": "water", "paint": {"fill-color": water}},
        {"id": "coast", "type": "line", "source": "v", "source-layer": "water", "filter": ["==", ["get", "class"], "lake"], "paint": {"line-color": line, "line-width": 0.7}},
        {"id": "road", "type": "line", "source": "v", "source-layer": "transportation", "minzoom": 10, "filter": ["match", ["get", "class"], ["motorway", "trunk", "primary", "secondary"], True, False],
         "paint": {"line-color": road, "line-width": zoom(10, 0.8, 14, 3)}},
        {"id": "seas", "type": "symbol", "source": "v", "source-layer": "water_name", "layout": text(13, sea), "paint": {"text-color": sea}},
        {"id": "today", "type": "symbol", "source": "v", "source-layer": "place", "minzoom": 8, "filter": ["match", ["get", "class"], ["city", "town"], True, False],
         "layout": text(11, ink), "paint": {"text-color": ink, "text-opacity": 0.55}},
    ]})


EMPTY = b"\x1a\x08\x0a\x01x\x78\x02\x28\x80\x20"  # a tile with one layer and nothing on it


class BundledTiles(Shumate.DataSource):
    """Hands the map the small set of tiles that ships with the app."""

    __gtype_name__ = "KjvBundledTiles"

    def __init__(self):
        super().__init__(min_zoom_level=0, max_zoom_level=7)
        self.db = sqlite3.connect(f"file:{data_file('basemap.db')}?mode=ro&immutable=1", uri=True, check_same_thread=False)

    def do_start_request(self, x, y, zoom, _cancellable):
        row = self.db.execute("SELECT data FROM tiles WHERE z=? AND x=? AND y=?", (zoom, x, y)).fetchone()
        request = Shumate.DataSourceRequest.new(x, y, zoom)
        request.emit_data(GLib.Bytes.new(gzip.decompress(row[0]) if row else EMPTY), True)
        return request


def mercator(lat, lon):
    lat = max(-85, min(85, lat))
    return (lon + 180) / 360, (1 - math.log(math.tan(math.radians(lat)) + 1 / math.cos(math.radians(lat))) / math.pi) / 2


class Pins(Gtk.DrawingArea):
    """Place names, pins and journey lines over the map. Names give way to each other, the most mentioned place first."""

    def __init__(self, atlas):
        super().__init__(can_target=False, hexpand=True, vexpand=True)
        self.atlas = atlas
        self.places, self.stops, self.color, self.progress = [], [], None, 1.0
        self.selected = None
        self.hits = []
        self.set_draw_func(self._draw)

    def _draw(self, _a, cr, w, h):
        vp = self.atlas.viewport
        dark = self.atlas.win.theme.dark
        self.hits = []
        cx, cy = mercator(vp.get_latitude(), vp.get_longitude())
        size = vp.get_reference_map_source().get_tile_size() * 2 ** vp.get_zoom_level()
        at = lambda lat, lon: ((lambda m: (w / 2 + (m[0] - cx) * size, h / 2 + (m[1] - cy) * size))(mercator(lat, lon)))
        ink, halo = (rgba("#f6ead6"), rgba("#1a1510")) if dark else (rgba("#2b2118"), rgba("#fbf5e8"))
        taken = []
        layout = self.create_pango_layout("")

        def name(text, x, y, bold, force=False, italic=False):
            font = Pango.FontDescription(f"Literata {'Italic' if italic else ''} {'Bold' if bold else ''} {10.5 if bold else 9.5}")
            layout.set_font_description(font)
            layout.set_text(text)
            tw, th = layout.get_pixel_size()
            for tx, ty in ((x + 9, y - th / 2), (x - 9 - tw, y - th / 2), (x - tw / 2, y - th - 8), (x - tw / 2, y + 8)):
                box = (tx - 2, ty, tx + tw + 2, ty + th)
                if all(box[2] < o[0] or box[0] > o[2] or box[3] < o[1] or box[1] > o[3] for o in taken):
                    break
            else:
                if not force:
                    return False
                tx, ty = x + 9, y - th / 2
                box = (tx - 2, ty, tx + tw + 2, ty + th)
            taken.append(box)
            cr.move_to(tx, ty)
            PangoCairo.layout_path(cr, layout)
            cr.set_source_rgba(halo.red, halo.green, halo.blue, 0.9)
            cr.set_line_width(3.5)
            cr.set_line_join(1)
            cr.stroke_preserve()
            cr.set_source_rgba(ink.red, ink.green, ink.blue, 1)
            cr.fill()
            return True

        def dot(x, y, r, color, text=None):
            cr.arc(x, y + 1, r + 1.5, 0, 2 * math.pi)
            cr.set_source_rgba(0, 0, 0, 0.25)
            cr.fill()
            cr.arc(x, y, r + 1.5, 0, 2 * math.pi)
            cr.set_source_rgba(1, 1, 1, 1)
            cr.fill()
            cr.arc(x, y, r, 0, 2 * math.pi)
            cr.set_source_rgba(color.red, color.green, color.blue, 1)
            cr.fill()
            if text:
                layout.set_font_description(Pango.FontDescription("Inter Bold 7.5"))
                layout.set_text(text)
                tw, th = layout.get_pixel_size()
                cr.set_source_rgba(1, 1, 1, 1)
                cr.move_to(x - tw / 2, y - th / 2)
                PangoCairo.show_layout(cr, layout)

        if self.stops:
            color = rgba(self.color)
            points = [at(s.lat, s.lon) for s in self.stops]
            self._route(cr, points, color)
            reached = self.progress * (len(points) - 1) + 1e-6
            shown = {}
            for i, (s, p) in enumerate(zip(self.stops, points)):
                if i <= reached:
                    shown.setdefault((round(p[0] / 6), round(p[1] / 6)), []).append((i, s, p))
                    taken.append((p[0] - 9, p[1] - 9, p[0] + 9, p[1] + 9))
            for group in shown.values():
                i, s, (x, y) = group[-1]
                sel = self.selected == ("stop", i)
                name(s.name, x, y, sel, force=sel)
                dot(x, y, 10 if sel else 8.5, color, str(group[0][0] + 1) if len(group) == 1 or not sel else str(i + 1))
                self.hits.append((x, y, ("stop", i)))
            return

        red = rgba("#b3261e")
        few = len(self.places) <= 60
        zoom = vp.get_zoom_level()
        drawn = 0
        limit = 1e9 if few or zoom >= 9 else 14 + max(0, zoom - 4) * 26
        for p in self.places:
            sel = self.selected == ("place", p.id)
            x, y = at(p.lat, p.lon)
            if not (-40 < x < w + 40 and -20 < y < h + 20) or (drawn >= limit and not sel):
                continue
            if name(p.name, x, y, sel, force=sel) or few or zoom >= 9:
                drawn += 1
                taken.append((x - 5, y - 5, x + 5, y + 5))
                dot(x, y, 6 if sel else 3.8, red)
                self.hits.append((x, y, ("place", p.id)))

    def _route(self, cr, points, color):
        upto = self.progress * (len(points) - 1)
        for i in range(len(points) - 1):
            part = min(1.0, upto - i)
            if part <= 0:
                break
            (x0, y0), (x1, y1) = points[i], points[i + 1]
            dx, dy = x1 - x0, y1 - y0
            # A slight bow, so a journey out and back shows as two lines.
            mx, my = (x0 + x1) / 2 - dy * 0.10, (y0 + y1) / 2 + dx * 0.10
            q = lambda t: ((1 - t) ** 2 * x0 + 2 * t * (1 - t) * mx + t * t * x1, (1 - t) ** 2 * y0 + 2 * t * (1 - t) * my + t * t * y1)
            for width, c in ((6, (1, 1, 1, 0.75)), (3, (color.red, color.green, color.blue, 1))):
                cr.move_to(x0, y0)
                n = max(2, int(24 * part))
                for k in range(1, n + 1):
                    cr.line_to(*q(part * k / n))
                cr.set_source_rgba(*c)
                cr.set_line_width(width)
                cr.set_line_cap(1)
                cr.stroke()
            if math.hypot(dx, dy) > 46 and part > 0.6:
                (ax, ay), (bx, by) = q(0.5), q(0.56)
                a = math.atan2(by - ay, bx - ax)
                cr.move_to(bx + 5 * math.cos(a), by + 5 * math.sin(a))
                for s in (2.5, -2.5):
                    cr.line_to(bx + 8 * math.cos(a + s), by + 8 * math.sin(a + s))
                cr.close_path()
                cr.set_source_rgba(color.red, color.green, color.blue, 1)
                cr.fill()


class AtlasPage(ui.ListDetail):
    name = "atlas"

    def __init__(self, win):
        super().__init__(win, "Atlas", "Find a place", width=280)
        self.bible = win.bible
        counts = dict(self.bible.db.execute("SELECT place,count(*) FROM place_refs GROUP BY place"))
        self.counts = counts
        self.all = sorted(self.bible.places, key=lambda p: -counts.get(p.id, 0))
        self.mode, self.context, self.journey, self._play = "places", None, None, None
        switch = Gtk.Box(css_classes=["linked"], homogeneous=True, margin_bottom=6)
        self.b_places = Gtk.ToggleButton(label="Places", active=True)
        self.b_journeys = Gtk.ToggleButton(label="Journeys", group=self.b_places)
        self.b_places.connect("toggled", self._mode)
        switch.append(self.b_places)
        switch.append(self.b_journeys)
        self.side_extra.append(switch)

        self.map = Shumate.Map(hexpand=True, vexpand=True, go_to_duration=900)
        self.map.update_property([Gtk.AccessibleProperty.LABEL], ["Map of the Bible lands"])
        self.viewport = self.map.get_viewport()
        self.viewport.set_min_zoom_level(3)
        self.viewport.set_max_zoom_level(14)
        self.layers = []
        self.online_url = None
        self.pins = Pins(self)
        self.pins.places = self.all
        for p in ("latitude", "longitude", "zoom-level"):
            self.viewport.connect(f"notify::{p}", lambda *_: self.pins.queue_draw())
        click = Gtk.GestureClick(propagation_phase=Gtk.PropagationPhase.CAPTURE)
        click.connect("pressed", lambda _g, _n, x, y: setattr(self, "_press", (x, y)))
        click.connect("released", self._clicked)
        self.map.add_controller(click)
        motion = Gtk.EventControllerMotion()
        motion.connect("motion", lambda _c, x, y: self.map.set_cursor_from_name("pointer" if self._hit(x, y) else "grab"))
        self.map.add_controller(motion)
        over = Gtk.Overlay(child=self.map)
        over.add_overlay(self.pins)
        tools = ui.vbox(ui.button(None, "zoom-in-symbolic", lambda: self.map.zoom_in(), "circular", tooltip="Zoom in"),
                        ui.button(None, "zoom-out-symbolic", lambda: self.map.zoom_out(), "circular", tooltip="Zoom out"),
                        ui.button(None, "go-home-symbolic", self._home, "circular", tooltip="Back to Canaan"),
                        spacing=4, css_classes=["kjv-floating"], halign=Gtk.Align.END, valign=Gtk.Align.START, margin_end=14, margin_top=14)
        over.add_overlay(tools)
        over.add_overlay(ui.label(CREDIT, "map-credit", halign=Gtk.Align.END, valign=Gtk.Align.END, wrap=False, can_target=False))
        self.sheet = Gtk.Revealer(transition_type=Gtk.RevealerTransitionType.SLIDE_UP, valign=Gtk.Align.END, halign=Gtk.Align.START, margin_start=14, margin_bottom=14)
        over.add_overlay(self.sheet)
        self.title = Adw.WindowTitle(title="Bible Lands")
        self.detail_header.set_show_title(True)
        self.detail_header.set_title_widget(self.title)
        self.show_detail(over)
        self.split.set_show_content(False)
        self.viewport.set_zoom_level(HOME[2])
        self.map.center_on(*HOME[:2])
        self._bundled = BundledTiles()
        self._rebuild()
        win.theme.listeners.append(self._rebuild)
        self._find_online()
        self.refresh()

    # ------------------------------------------------------------------ Map layers

    def _renderer(self, name, source, dark):
        r = Shumate.VectorRenderer.new(f"kjv-{name}-{'dark' if dark else 'light'}", style(dark))
        r.set_data_source("v", source)
        r.set_license(CREDIT)
        return r

    def _rebuild(self):
        dark = self.win.theme.dark
        state = (dark, self.online_url)
        if getattr(self, "_built", None) == state:
            return self.pins.queue_draw()
        self._built = state
        for layer in self.layers:
            self.map.remove_layer(layer)
        self.layers = []
        sources = [("bundled", self._bundled, 7)]
        if self.online_url:
            sources.append(("online", Shumate.TileDownloader.new(self.online_url), 14))
        for name, source, max_zoom in sources:
            try:
                r = self._renderer(name, source, dark)
                r.set_max_zoom_level(max_zoom)
                self.viewport.set_reference_map_source(r) if name == "bundled" else None
                layer = Shumate.MapLayer.new(r, self.viewport)
                self.map.add_layer(layer)
                self.layers.append(layer)
            except GLib.Error:
                log.exception("map layer %s", name)
        self.viewport.set_max_zoom_level(14)

    def _find_online(self):
        """Tile addresses change weekly, so ask for the current one; offline, use the last one, whose tiles are cached."""
        saved = CACHE / "tiles.txt"
        self._session = Soup.Session(user_agent="KJV-Bible-Linux", timeout=15)

        def use(url):
            if url and url != self.online_url:
                self.online_url = url
                self._rebuild()

        def done(session, result):
            try:
                url = json.loads(session.send_and_read_finish(result).get_data())["tiles"][0]
                saved.parent.mkdir(parents=True, exist_ok=True)
                saved.write_text(url)
                use(url)
            except (GLib.Error, ValueError, KeyError, IndexError, TypeError, OSError) as e:
                log.info("Online map tiles unavailable: %s", e)
                if saved.exists():
                    use(saved.read_text().strip())

        self._session.send_and_read_async(Soup.Message.new("GET", TILEJSON), GLib.PRIORITY_DEFAULT, None, done)

    def _home(self):
        self.map.go_to_full(*HOME)

    def _fit(self, points, max_zoom=10.5):
        if not points:
            return
        if not self.map.get_width():  # not on screen yet
            GLib.timeout_add(150, lambda: (self._fit(points, max_zoom), False)[1])
            return
        xs, ys = zip(*(mercator(a, b) for a, b in points))
        lat, lon = (max(p[0] for p in points) + min(p[0] for p in points)) / 2, (max(p[1] for p in points) + min(p[1] for p in points)) / 2
        w, h = max(300, self.map.get_width()), max(300, self.map.get_height())
        tile = self.viewport.get_reference_map_source().get_tile_size()
        zoom = min(math.log2(w * 0.72 / tile / max(1e-7, max(xs) - min(xs))), math.log2(h * 0.62 / tile / max(1e-7, max(ys) - min(ys))), max_zoom)
        self.map.go_to_full(lat, lon, max(3.2, zoom))

    # ------------------------------------------------------------------ List

    def _mode(self, *_):
        self.mode = "places" if self.b_places.get_active() else "journeys"
        self.entry.set_placeholder_text("Find a place" if self.mode == "places" else "Find a journey")
        if self.mode == "places":
            self._show_places(self.all, "Bible Lands")
        self.refresh()

    def refresh(self):
        q = self.entry.get_text().strip().lower()
        if self.mode == "places":
            hits = [p for p in self.bible.places if q in p.name.lower()] if q else self.all[:250]
            hits.sort(key=lambda p: (not p.name.lower().startswith(q), -self.counts.get(p.id, 0)))
            self.set_items([(("place", p.id), p.name, f"{self.counts.get(p.id, 0)} verses" + (f" · {p.region}" if p.region not in ("", None, p.name) else "")) for p in hits[:400]])
        else:
            self.set_items([(("journey", j.id), j.name, f"{span_label(j.start, j.end)} · {j.about}") for j in self.bible.journeys if q in (j.name + j.about).lower()])

    def activated(self, key):
        self.win.go("atlas", key)

    def open(self, arg=None):
        if arg is None:
            return
        kind, value = arg
        self._stop()
        self.split.set_show_content(True)
        if kind == "journey":
            self.b_journeys.set_active(True)
            self.select(arg)
            self._journey(next(j for j in self.bible.journeys if j.id == value))
        elif kind == "place":
            p = self.bible.place(value)
            self.b_places.set_active(True)
            if p not in self.pins.places:
                self._show_places(self.all, "Bible Lands")
            self.select(arg)
            self._place(p, move=True)
        else:  # ("verse" or "chapter", verse id): only the places named there
            verse = verse_of(value) if kind == "verse" else 0
            places = self.bible.places_for(book_of(value), chapter_of(value), verse)
            self.b_places.set_active(True)
            self._show_places(places, self.bible.label(value if verse else value // 1000 * 1000))
            self._fit([(p.lat, p.lon) for p in places], 8.5)
            if len(places) == 1:
                self._place(places[0], move=False)

    def _show_places(self, places, title):
        self.journey = None
        self.pins.stops, self.pins.places, self.pins.selected = [], places, None
        self.title.set_title(title)
        self.title.set_subtitle("" if places is self.all else f"{len(places)} place{'s' if len(places) != 1 else ''}")
        self.sheet.set_reveal_child(False)
        self.pins.queue_draw()

    # ------------------------------------------------------------------ Picking

    def _hit(self, x, y):
        near = [(math.hypot(x - a, y - b), key) for a, b, key in self.pins.hits]
        best = min(near, default=(99, None))
        return best[1] if best[0] < 16 else None

    def _clicked(self, _g, n, x, y):
        px, py = self._press
        if n > 1 or abs(px - x) + abs(py - y) > 6:
            return
        key = self._hit(x, y)
        if key and key[0] == "place":
            self._place(self.bible.place(key[1]), move=False)
        elif key:
            self._stop()
            self._stop_card(key[1])
        elif not self.journey:
            self.pins.selected = None
            self.sheet.set_reveal_child(False)
            self.pins.queue_draw()

    def _card(self, *kids):
        body = Gtk.ScrolledWindow(hscrollbar_policy=Gtk.PolicyType.NEVER, propagate_natural_height=True, max_content_height=330,
                                  child=ui.vbox(*kids, spacing=8, margin_top=14, margin_bottom=14, margin_start=16, margin_end=16))
        frame = Gtk.Frame(child=body, css_classes=["background", "card"], width_request=340, overflow=Gtk.Overflow.HIDDEN)
        self.sheet.set_child(frame)
        self.sheet.set_reveal_child(True)

    def _place(self, p, move):
        self.pins.selected = ("place", p.id)
        self.pins.queue_draw()
        self.select(("place", p.id))
        if move:
            self.map.go_to_full(p.lat, p.lon, max(8.2, min(10, self.viewport.get_zoom_level())))
        verses = self.bible.place_verses(p.id)
        chips = ui.WrapBox(*[ui.chip(self.bible.label(v, short=True), lambda v=v: self.win.open_verse(v)) for v in verses[:18]], spacing=5)
        close = ui.button(None, "window-close-symbolic", lambda: self._show_places(self.pins.places, self.title.get_title()), "flat", "circular", tooltip="Close")
        self._card(ui.hbox(ui.label(p.name, "title-3", hexpand=True), close), ui.label(p.description, selectable=True) if p.description else None,
                   ui.label(f"{len(verses)} verses" if len(verses) != 1 else "1 verse", "caption-heading", "dim-label"), chips,
                   ui.label(f"and {len(verses) - 18} more", "caption", "dim-label") if len(verses) > 18 else None)

    # ------------------------------------------------------------------ Journeys

    def _journey(self, j):
        self.journey = j
        self.pins.stops, self.pins.color, self.pins.progress = self.bible.journey_stops(j.id), j.color, 1.0
        self.pins.selected = None
        self.title.set_title(j.name)
        self.title.set_subtitle(span_label(j.start, j.end))
        self._fit([(s.lat, s.lon) for s in self.pins.stops])
        self._card(ui.label(j.name, "title-3"), ui.label(j.about), ui.label(f"{len(self.pins.stops)} stops", "caption", "dim-label"),
                   ui.hbox(ui.button("Follow the Journey", "media-playback-start-symbolic", self._start_play, "suggested-action"),
                           ui.button("Step by Step", None, lambda: self._stop_card(0))))
        self.pins.queue_draw()

    def _stop_card(self, i, follow=False):
        stops = self.pins.stops
        i = max(0, min(len(stops) - 1, i))
        s = stops[i]
        self.pins.selected = ("stop", i)
        self.pins.queue_draw()
        self.map.go_to_full(s.lat, s.lon, max(6.5, self.viewport.get_zoom_level()))
        verse = self.bible.verse(s.verse)
        nav = ui.hbox(ui.button(None, "kjv-left-symbolic", lambda: (self._stop(), self._stop_card(i - 1)), tooltip="Previous stop", sensitive=i > 0),
                      ui.button(None, "media-playback-stop-symbolic" if self._play else "media-playback-start-symbolic", self._stop_here if self._play else self._start_play, tooltip="Stop" if self._play else "Follow the journey"),
                      ui.button(None, "kjv-right-symbolic", lambda: (self._stop(), self._stop_card(i + 1)), tooltip="Next stop", sensitive=i < len(stops) - 1),
                      ui.label(f"Stop {i + 1} of {len(stops)}", "caption", "dim-label", hexpand=True, xalign=1))
        self._card(ui.label(s.name, "title-3"), ui.label(s.note),
                   ui.group(None, None, ui.row(self.bible.label(s.verse), verse.text, lines=3, on_click=lambda: self.win.open_verse(s.verse))) if verse else None, nav)

    def _start_play(self):
        self._stop()
        n = len(self.pins.stops)
        self.pins.progress = 0
        self._play = Adw.TimedAnimation.new(self.map, 0, n - 1, 2600 * max(1, n - 1), Adw.CallbackAnimationTarget.new(self._tick))
        self._play.set_easing(Adw.Easing.LINEAR)
        self._play.connect("done", lambda *_: self._finished())
        self._at_stop = -1
        self._play.play()

    def _tick(self, value):
        n = len(self.pins.stops)
        if n < 2 or not self._play:
            return
        # Rest at each stop, then travel.
        whole = int(value)
        self.pins.progress = min(1.0, (whole + max(0.0, min(1.0, (value - whole - 0.35) / 0.6))) / (n - 1))
        if whole != self._at_stop:
            self._at_stop = whole
            self._stop_card(whole)
        self.pins.queue_draw()

    def _finished(self):
        self._play = None
        if self.pins.stops:
            self.pins.progress = 1.0
            self._stop_card(len(self.pins.stops) - 1)

    def _stop(self):
        play, self._play = self._play, None
        if play:
            play.pause()
        self.pins.progress = 1.0
        self.pins.queue_draw()

    def _stop_here(self):
        at = self._at_stop
        self._stop()
        self._stop_card(at)
