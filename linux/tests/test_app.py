"""Opens every page of the real app. Needs a display: xvfb-run -a dbus-run-session -- python3 -m unittest"""

import os
import tempfile
import unittest

import gi

gi.require_version("Gtk", "4.0")
from gi.repository import GLib, Gtk  # noqa: E402

os.environ["GSETTINGS_BACKEND"] = "memory"


@unittest.skipUnless(Gtk.init_check(), "no display")
class EveryPage(unittest.TestCase):
    def test_pages_open_without_complaint(self):
        from kjv_bible import paths, user

        home = tempfile.TemporaryDirectory()
        self.addCleanup(home.cleanup)
        for module in (paths, user):
            module.USER_DATA = paths.Path(home.name)
            module.OLD_APP = []
        problems = []

        def listen(level, fields, n, _data):
            values = GLib.log_writer_format_fields(level, fields, False)
            if level & (GLib.LogLevelFlags.LEVEL_CRITICAL | GLib.LogLevelFlags.LEVEL_WARNING) and any(d in values for d in ("Gtk-", "Adwaita-", "GLib", "shumate")):
                problems.append(values)
            return GLib.LogWriterOutput.HANDLED

        GLib.log_set_writer_func(listen, None)
        from kjv_bible.application import Application

        app = Application()
        app.set_application_id(None)
        app.register(None)
        app.activate()
        win = app.window
        ctx = GLib.MainContext.default()

        def settle(ms=250):
            done = []
            GLib.timeout_add(ms, lambda: (done.append(1), False)[1])
            while not done:
                ctx.iteration(True)

        settle()
        bible, note = app.bible, app.user.new_note(43001001)
        note.body = "x"
        app.user.save_note(note)
        steps = [("today", None), ("reader", 43003016), ("search", "faith hope"), ("saved", None), ("notes", note.id), ("plans", "new"),
                 ("concordance", ("word", "charity")), ("concordance", ("strong", "G0026")), ("dictionary", "charity"), ("compare", 43003016),
                 ("defense", "changes"), ("defense", "blood"), ("timeline", bible.timeline[40].id), ("atlas", ("place", bible.places[0].id)),
                 ("atlas", ("journey", bible.journeys[0].id)), ("ask", None)]
        for name, arg in steps:
            problems.append(f"@ {name}") if os.environ.get("TRACE") else None
            with self.subTest(page=name, arg=arg):
                win.go(name, arg)
                settle()
                self.assertEqual(win.stack.get_visible_child(), win.pages[name])
        while win.history:
            win.back()
            settle(30)
        for theme in ("dark", "light"):
            app.settings.set_string("theme", theme)
            settle(60)
        self.assertFalse(problems, "\n".join(problems))
        for w in app.get_windows():
            w.close()


if __name__ == "__main__":
    unittest.main()
