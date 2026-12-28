"""Reads a chapter aloud in the real app, from silent recordings. Needs a display and GStreamer."""

import json
import os
import tempfile
import unittest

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
        for voice, first in (("heart", 2.5), ("george", 4.5)):
            record(paths.Path(home.name) / "audio" / voice, first)
        before, narrator.folder = narrator.folder, lambda voice: paths.Path(home.name) / "audio" / voice
        self.addCleanup(setattr, narrator, "folder", before)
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

        n.set_voice("michael")
        until(lambda: n.phase == "failed")
        self.assertEqual(n.problem, "This copy of the app came without the recordings.")
        n.stop()
        for w in app.get_windows():
            w.close()


if __name__ == "__main__":
    unittest.main()
