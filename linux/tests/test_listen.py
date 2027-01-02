"""Reads a chapter aloud in the real app, from silent recordings. Needs a display and GStreamer."""

import dataclasses
import io
import json
import os
import tarfile
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import gi

gi.require_version("Gtk", "4.0")
gi.require_version("Gst", "1.0")
from gi.repository import GLib, Gst, Gtk  # noqa: E402

os.environ["GSETTINGS_BACKEND"] = "memory"


def silence(file, seconds):
    Gst.init(None)
    line = Gst.parse_launch(f"audiotestsrc wave=silence samplesperbuffer=2400 num-buffers={round(seconds * 10)} ! audio/x-raw,rate=24000,channels=1 ! opusenc bitrate=6000 ! webmmux ! filesink location={file}")
    line.set_state(Gst.State.PLAYING)
    line.get_bus().timed_pop_filtered(30 * Gst.SECOND, Gst.MessageType.EOS | Gst.MessageType.ERROR)
    line.set_state(Gst.State.NULL)


def record(folder, first):
    """John 3 and 5 with a verse every 8 seconds, and a short John 4 for the end of a chapter."""
    folder.mkdir(parents=True)
    long = {"seconds": 298.0, "verses": [first + 8 * i for i in range(36)]}
    chapters = {"43-3": long, "43-4": {"seconds": 3.0, "verses": [0.5 + i / 30 for i in range(54)]}, "43-5": long}
    for key, c in chapters.items():
        silence(folder / f"43-{int(key[3:]):03}.webm", c["seconds"])
    (folder / "index.json").write_text(json.dumps({"chapters": chapters}))


def pack(folder):
    """What tools/release/publish-voices.sh makes."""
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w", format=tarfile.USTAR_FORMAT) as t:
        for f in sorted(folder.iterdir()):  # index.json is last
            t.add(f, f.name)
    return out.getvalue()


class Files(ThreadingHTTPServer):
    """Serves one file, and hangs up after `limit` bytes of it."""

    def __init__(self, data):
        self.data, self.limit, self.asked = data, len(data), []
        super().__init__(("127.0.0.1", 0), Answer)
        threading.Thread(target=self.serve_forever, daemon=True).start()


class Answer(BaseHTTPRequestHandler):
    def do_GET(self):
        s, asked = self.server, self.headers.get("Range")
        s.asked.append(asked)
        start = int(asked[6:-1]) if asked else 0
        self.send_response(206 if asked else 200)
        self.send_header("Content-Length", str(len(s.data) - start))
        self.end_headers()
        self.wfile.write(s.data[start : s.limit])

    def log_message(self, *_):
        pass


def picture(widget, file):
    from gi.repository import Graphene

    w, h, shot = widget.get_width(), widget.get_height(), Gtk.Snapshot()
    Gtk.WidgetPaintable.new(widget).snapshot(shot, w, h)
    if node := shot.to_node():
        widget.get_native().get_renderer().render_texture(node, Graphene.Rect().init(0, 0, w, h)).save_to_png(file)


@unittest.skipUnless(Gtk.init_check(), "no display")
class Listening(unittest.TestCase):
    def test_reads_along(self):
        from kjv_bible import assistant, narrator, paths, user

        if narrator.Gst is None:
            self.skipTest("no GStreamer")
        home = tempfile.TemporaryDirectory()
        self.addCleanup(home.cleanup)
        for module in (paths, user):
            module.USER_DATA = paths.Path(home.name)
            module.OLD_APP = []
        for voice, first in (("heart", 2.5), ("george", 4.5)):
            record(paths.Path(home.name) / "voices" / voice, first)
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
        n.toggle()

        # The page turns with the reading.
        n.skip(1)
        until(lambda: n.where == (43, 5) and n.phase == "playing")
        self.assertEqual((reader.view.book, reader.view.chapter), (43, 5))
        n.skip(1)
        until(lambda: n.phase == "failed")
        self.assertEqual(n.problem, "George hasn’t recorded John 6 yet.")

        # Deleting the voice in use leaves the other; without any, Listen asks for one to be downloaded.
        n.delete("george")
        self.assertEqual((n.voice, n.phase), ("heart", "off"))
        tar = pack(narrator.folder("heart"))
        n.delete("heart")
        n.play(43, 3)
        self.assertEqual((n.phase, n.problem), ("failed", "Download a voice to hear the Bible read aloud."))
        self.assertTrue(reader.listen_bar.choice.get_popover().get_visible())
        if folder := os.environ.get("LISTEN_SHOT"):
            wait = []
            GLib.timeout_add(800, lambda: (wait.append(1), False)[1])
            until(lambda: wait)
            picture(reader.listen_bar.choice.get_popover(), f"{folder}/voices.png")

        # A real download, which carries on by itself when the connection drops, and is given up on when nothing more comes.
        server = Files(tar)
        self.addCleanup(server.shutdown)
        narrator.FILES["heart"] = dataclasses.replace(narrator.FILES["heart"], url=f"http://127.0.0.1:{server.server_port}/heart.tar")
        waits, assistant.WAITS = assistant.WAITS, (0, 0)
        self.addCleanup(setattr, assistant, "WAITS", waits)
        server.limit = len(tar) // 2
        n.download("heart")
        until(lambda: n.downloads["heart"].error)
        self.assertEqual(server.asked, [None] + [f"bytes={len(tar) // 2}-"] * 2)
        self.assertFalse(narrator.ready("heart"))
        assistant.WAITS = (1,)
        n.download("heart")
        until(lambda: len(server.asked) == 4)
        server.limit = len(tar)
        until(lambda: narrator.ready("heart") and not n.downloads)
        self.assertEqual(server.asked[-1], f"bytes={len(tar) // 2}-")
        self.assertEqual(sorted(p.name for p in narrator.folder("heart").parent.iterdir()), ["heart"])
        self.assertEqual(n.phase, "off")
        n.play(43, 3, 16)
        until(lambda: n.phase == "playing" and n.at > 123.0)

        # A file that isn't a whole voice is thrown away.
        for bad in (tar[: len(tar) // 2], b"<html>" * 500):
            file = narrator.folder("michael").with_suffix(".tar")
            file.write_bytes(bad)
            self.assertRaises(OSError, narrator.unpack, file)
            self.assertEqual(sorted(p.name for p in file.parent.iterdir()), ["heart"])
        n.stop()
        for w in app.get_windows():
            w.close()


if __name__ == "__main__":
    unittest.main()
