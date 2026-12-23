"""Opens every screen of the real app and saves a picture of each. Exits with 1 if anything complains.

xvfb-run -s "-screen 0 1240x820x24" dbus-run-session -- python3 linux/tools/tour.py OUT_FOLDER [NAME...]
"""

import logging
import os
import sys
import tempfile
import traceback
from pathlib import Path

os.environ["GSETTINGS_BACKEND"] = "memory"
os.environ["XDG_DATA_HOME"] = tempfile.mkdtemp()
source = Path(__file__).resolve().parent.parent
sys.path.insert(0, os.environ.get("KJV_APP") or str(source))

from kjv_bible import plans  # noqa: E402
from kjv_bible.application import Application  # noqa: E402
from gi.repository import GLib, Graphene, Gtk  # noqa: E402

out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
only = set(sys.argv[2:])
problems = []


def failed(kind, value, tb):
    problems.append(repr(value))
    traceback.print_exception(kind, value, tb)


class Complaints(logging.Handler):
    def emit(self, record):
        problems.append(record.getMessage())


sys.excepthook = failed
logging.getLogger().addHandler(Complaints(logging.ERROR))
app = Application()
app.set_application_id(None)


def seed(win):
    u, b = app.user, app.bible
    u.toggle_bookmarks([43003016])
    u.toggle_bookmarks([19023001, 45008028])
    u.set_highlight([43001001, 43001002], 0)
    u.set_highlight([19023001], 2)
    u.set_highlight([43003016], 4)
    n = u.new_note(43001001, 43001003)
    n.title, n.body = "The Word was in the beginning", "Compare with Genesis 1:1.\n\nJohn opens with the same words as Moses, and names the Word as the maker of all things."
    u.save_note(n)
    p = u.add_plan("Bible in a Year", "Genesis to Revelation in 365 days", plans.build("year", b), plans.today() - 6)
    for day in range(5):
        u.set_day_done(p, day, True)


def place(win, name):
    return next(p.id for p in win.bible.places if p.name == name)


def event(win, name):
    return next(t.id for t in win.bible.timeline if t.title.startswith(name))


def look(win, **settings):
    for key, value in settings.items():
        app.settings[key.replace("_", "-")] = value


def streets(win):
    """Close enough that only the online tiles have anything to draw."""
    win.go("atlas")
    atlas = win.pages["atlas"]
    GLib.timeout_add(1500, lambda: atlas.map.go_to_full(31.775, 35.23, 12.5))
    GLib.timeout_add(9000, lambda: print("online tiles:", atlas.online_url, flush=True))


STEPS = [
    ("today", lambda w: w.go("today")),
    ("reader", lambda w: w.go("reader", 43001000)),
    ("study", lambda w: w.open_verse(43003016)),
    ("search", lambda w: w.go("search", "faith hope")),
    ("saved", lambda w: w.go("saved")),
    ("notes", lambda w: w.go("notes", app.user.notes[0].id)),
    ("plan", lambda w: w.go("plans", app.user.plans[0].id)),
    ("concordance", lambda w: w.go("concordance", ("word", "charity"))),
    ("strongs", lambda w: w.go("concordance", ("strong", "G0026"))),
    ("dictionary", lambda w: w.go("dictionary", "charity")),
    ("compare", lambda w: w.go("compare", 43003016)),
    ("defending", lambda w: w.go("defense", "why")),
    ("timeline", lambda w: w.go("timeline")),
    ("timeline-king", lambda w: w.go("timeline", event(w, "Hezekiah"))),
    ("atlas", lambda w: w.go("atlas", ("place", place(w, "Jerusalem")))),
    ("journey", lambda w: w.go("atlas", ("journey", 17))),
    ("streets", streets),
    ("ask", lambda w: w.go("ask")),
    ("dark", lambda w: (look(w, theme="dark"), w.open_verse(43003016))),
    ("dark-parchment", lambda w: (look(w, palette="parchment"), w.go("timeline"))),
    ("dark-atlas", lambda w: w.go("atlas", ("journey", 17))),
    ("sepia", lambda w: (look(w, theme="light", palette="sepia", font="EB Garamond", font_size=17.0), w.open_verse(19023001))),
]
SLOW = {"atlas": 4000, "journey": 4000, "dark-atlas": 4000, "streets": 10000}


def snap(win, name):
    """The window as GTK draws it, twice as large, with no screen capture involved."""
    paintable = Gtk.WidgetPaintable.new(win)
    w, h = win.get_width(), win.get_height()
    snapshot = Gtk.Snapshot()
    snapshot.scale(2, 2)
    paintable.snapshot(snapshot, w, h)
    node = snapshot.to_node()
    texture = win.get_renderer().render_texture(node, Graphene.Rect().init(0, 0, w * 2, h * 2))
    texture.save_to_png(str(out / f"{name}.png"))
    print("saved", name, flush=True)


def run(steps):
    if not steps:
        for w in app.get_windows():
            w.destroy()
        return False
    (name, fn), rest = steps[0], steps[1:]
    win = app.window or app.get_windows()[0]
    fn(win)

    def after():
        snap(win, name)
        GLib.idle_add(run, rest)
        return False

    GLib.timeout_add(SLOW.get(name, 900), after)
    return False


def start(*_):
    if not getattr(app, "toured", False):
        app.toured = True
        seed(app.get_windows()[0])
        GLib.timeout_add(800, run, [s for s in STEPS if not only or s[0] in only])


app.connect_after("activate", start)
app.run([])
print("\n".join(["Problems:", *problems]) if problems else "No problems")
sys.exit(1 if problems else 0)
