"""Reads a chapter aloud in the real app, from a small web server. Needs a display and GStreamer."""

import http.server
import json
import os
import tempfile
import threading
import unittest

import gi

gi.require_version("Gtk", "4.0")
from gi.repository import GLib, Gtk  # noqa: E402

os.environ["GSETTINGS_BACKEND"] = "memory"


def silence(seconds):
    """MP3 frames of 72 bytes and 72 milliseconds (8 kbit/s)."""
    return (bytes([255, 227, 24, 196]) + bytes(68)) * round(seconds / 0.072)


def recording(first):
    """John 3 with a verse every 8 seconds, and Philemon-short John 4 for the end of a chapter."""
    long, short = silence(36 * 8 + 10), silence(3)
    files = {"43-003.mp3": long, "43-004.mp3": short, "43-005.mp3": long}
    index = {"43-3": [first + 8 * i for i in range(36)], "43-4": [0.5 + i / 30 for i in range(54)], "43-5": [first + 8 * i for i in range(36)]}
    chapters = {k: {"bytes": len(files[f"43-{int(k[3:]):03}.mp3"]), "seconds": 298.0 if k != "43-4" else 3.0, "verses": v} for k, v in index.items()}
    files["index.json"] = json.dumps({"voice": "test", "chapters": chapters}, separators=(",", ":")).encode()
    return files


FILES = {f"/audio-{voice}-nt/{name}": body for voice, first in (("heart", 2.5), ("george", 4.5)) for name, body in recording(first).items()}


class Server(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        body = FILES.get(self.path)
        self.send_response(200 if body else 404)
        self.send_header("Content-Length", str(len(body or b"")))
        self.end_headers()
        self.wfile.write(body or b"")

    def log_message(self, *_):
        pass


@unittest.skipUnless(Gtk.init_check(), "no display")
class Listening(unittest.TestCase):
    def test_reads_along(self):
        from kjv_bible import narrator, paths, user

        if narrator.Gst is None:
            self.skipTest("no GStreamer")
        home = tempfile.TemporaryDirectory()
        self.addCleanup(home.cleanup)
        for module in (paths, user):
            module.USER_DATA = paths.Path(home.name)
            module.OLD_APP = []
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Server)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        self.addCleanup(server.server_close)
        self.addCleanup(server.shutdown)
        before, narrator.HOME = narrator.HOME, f"http://127.0.0.1:{server.server_port}"
        self.addCleanup(setattr, narrator, "HOME", before)
        from kjv_bible.application import Application

        app = Application()
        app.set_application_id(None)
        app.register(None)
        app.activate()
        win = app.window
        n, reader = win.narrator, win.reader
        ctx = GLib.MainContext.default()

        def until(what, seconds=15):
            late = []
            GLib.timeout_add(seconds * 1000, lambda: (late.append(1), False)[1])
            tick = GLib.timeout_add(20, lambda: True)
            while not what() and not late:
                ctx.iteration(True)
            GLib.source_remove(tick)
            self.assertTrue(what(), (n.phase, n.where, n.verse, n.at, n.problem))

        win.open_verse(43003016)
        reader.listen()
        until(lambda: n.phase == "playing" and n.at > 123.0)
        self.assertEqual((n.verse, reader.view.reading), (16, 43003016))
        if folder := os.environ.get("LISTEN_SHOT"):
            from gi.repository import Graphene

            reader.view.select([])
            until(lambda: n.at > 124.5)
            w, h, nodes = win.get_width(), win.get_height(), []

            def drawn():
                shot = Gtk.Snapshot()
                Gtk.WidgetPaintable.new(win).snapshot(shot, w, h)
                nodes.append(shot.to_node())
                return nodes[-1]

            until(drawn)
            win.get_renderer().render_texture(nodes[-1], Graphene.Rect().init(0, 0, w, h)).save_to_png(f"{folder}/listen.png")
        n.step(1)
        self.assertEqual(n.verse, 17)

        # Faster means that more of the chapter goes by, from the same place.
        at = n.at
        n.set_speed(2)
        start = GLib.get_monotonic_time()
        until(lambda: n.at > at + 3)
        self.assertLess(GLib.get_monotonic_time() - start, 2_600_000)
        n.set_speed(0.1)
        self.assertEqual(n.speed, narrator.SLOWEST)
        n.set_speed(1)

        # Another voice carries on from the same verse, and a pause stays a pause.
        n.toggle()
        n.set_voice("george")
        until(lambda: n.phase == "paused" and n.length)
        self.assertEqual((n.verse, n.at), (17, 4.5 + 16 * 8))
        self.assertEqual(sorted(p.name for p in (paths.USER_DATA / "audio").iterdir()), ["george", "heart"])
        n.toggle()

        # The page turns with the reading.
        n.skip(1)
        until(lambda: n.where == (43, 5) and n.phase == "playing")
        self.assertEqual((reader.view.book, reader.view.chapter), (43, 5))
        n.skip(1)
        until(lambda: n.phase == "failed")
        self.assertEqual(n.problem, "George hasn’t recorded John 6 yet.")

        # What was downloaded plays without a connection.
        server.shutdown()
        narrator.HOME = "http://127.0.0.1:1"
        n.stop()
        n._chapters = None
        n.play(43, 3)
        until(lambda: n.phase == "playing" and n.at > 0.2)
        n.play(43, 9)
        until(lambda: n.phase == "failed")
        n.stop()
        for w in app.get_windows():
            w.close()


if __name__ == "__main__":
    unittest.main()
