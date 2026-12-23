"""Bible results in the desktop's own search: GNOME's overview and KDE's KRunner."""

from gi.repository import Gio, GLib

GNOME = """<node><interface name="org.gnome.Shell.SearchProvider2">
<method name="GetInitialResultSet"><arg type="as" direction="in"/><arg type="as" direction="out"/></method>
<method name="GetSubsearchResultSet"><arg type="as" direction="in"/><arg type="as" direction="in"/><arg type="as" direction="out"/></method>
<method name="GetResultMetas"><arg type="as" direction="in"/><arg type="aa{sv}" direction="out"/></method>
<method name="ActivateResult"><arg type="s" direction="in"/><arg type="as" direction="in"/><arg type="u" direction="in"/></method>
<method name="LaunchSearch"><arg type="as" direction="in"/><arg type="u" direction="in"/></method>
</interface></node>"""
KRUNNER = """<node><interface name="org.kde.krunner1">
<method name="Actions"><arg type="a(sss)" direction="out"/></method>
<method name="Match"><arg type="s" direction="in"/><arg type="a(sssida{sv})" direction="out"/></method>
<method name="Run"><arg type="s" direction="in"/><arg type="s" direction="in"/></method>
</interface></node>"""


class DesktopSearch:
    def __init__(self, app, connection, path):
        self.app = app
        self.ids = []
        for xml, where, handler in ((GNOME, f"{path}/SearchProvider", self._gnome), (KRUNNER, f"{path}/krunner", self._krunner)):
            info = Gio.DBusNodeInfo.new_for_xml(xml).interfaces[0]
            self.ids.append(connection.register_object(where, info, handler, None, None))

    def unregister(self, connection):
        for i in self.ids:
            connection.unregister_object(i)

    def results(self, text, limit=5):
        """A reference opens itself; otherwise words must be specific enough to be about the Bible."""
        bible = self.app.bible
        ref = bible.parse(text)
        if ref and any(c.isdigit() for c in text):
            return [ref.id] if not ref.verse else [v.id for v in bible.passage(ref)[:1]]
        if len(text.strip()) < 4:
            return []
        return [v.id for v in bible.search(text, limit=limit)]

    def _meta(self, v):
        bible = self.app.bible
        verse = bible.verse(v if v % 1000 else v + 1)
        return bible.label(v), verse.text if verse else ""

    def _gnome(self, _conn, _sender, _path, _iface, method, params, call):
        args = params.unpack()
        if method == "GetInitialResultSet":
            call.return_value(GLib.Variant("(as)", ([str(v) for v in self.results(" ".join(args[0]))],)))
        elif method == "GetSubsearchResultSet":
            call.return_value(GLib.Variant("(as)", ([str(v) for v in self.results(" ".join(args[1]))],)))
        elif method == "GetResultMetas":
            out = []
            for i in args[0]:
                name, text = self._meta(int(i))
                out.append({"id": GLib.Variant("s", i), "name": GLib.Variant("s", name), "description": GLib.Variant("s", text), "clipboardText": GLib.Variant("s", f"{text}\n— {name} KJV")})
            call.return_value(GLib.Variant("(aa{sv})", (out,)))
        elif method == "ActivateResult":
            self.app.open_verse(int(args[0]))
            call.return_value(None)
        else:
            self.app.open_search(" ".join(args[0]))
            call.return_value(None)

    def _krunner(self, _conn, _sender, _path, _iface, method, params, call):
        args = params.unpack()
        if method == "Actions":
            call.return_value(GLib.Variant("(a(sss))", ([],)))
        elif method == "Match":
            out = []
            for n, v in enumerate(self.results(args[0])):
                name, text = self._meta(v)
                out.append((str(v), f"{name}: {text[:90]}", "io.github.dannylombardo.KJVBible", 100 if n == 0 and any(c.isdigit() for c in args[0]) else 30, 0.9 - n * 0.05,
                            {"subtext": GLib.Variant("s", "KJV Bible")}))
            call.return_value(GLib.Variant("(a(sssida{sv}))", (out,)))
        else:
            self.app.open_verse(int(args[0]))
            call.return_value(None)
