"""The audio Bible: fetches recorded chapters and plays them, verse by verse.

Every voice has a recording of its own (made by tools/record_audio.py). A chapter is downloaded the first time it is
played and kept, so it plays offline afterwards; the next chapter is fetched while one is playing.
"""

from __future__ import annotations

import json
import logging
import threading
import urllib.error
import urllib.request
from bisect import bisect_right
from dataclasses import dataclass
from pathlib import Path

import gi

try:
    gi.require_version("Gst", "1.0")
    from gi.repository import Gst
except (ImportError, ValueError):  # GStreamer's bindings are not installed
    Gst = None
from gi.repository import GLib, GObject

from . import paths

log = logging.getLogger(__name__)

HOME = "https://github.com/dannylombardo/kjv-bible/releases/download"
VOICES = {"heart": ("Heart", "Woman, American"), "michael": ("Michael", "Man, American"), "george": ("George", "Man, British")}
SLOWEST, FASTEST = 0.5, 2.0
OFFLINE = "Couldn’t download the audio. Check your connection and try again."


@dataclass
class Chapter:
    book: int
    chapter: int
    bytes: int
    seconds: float
    verses: list[float]  # the second each verse starts

    @property
    def file_name(self):
        return f"{self.book:02}-{self.chapter:03}.mp3"

    def verse_at(self, at):
        """The verse being read; the chapter's announcement counts as verse 1."""
        return max(1, bisect_right(self.verses, at + 0.05))

    def start_of(self, verse):
        return self.verses[verse - 1] if 1 < verse <= len(self.verses) else 0.0


def download(url, to: Path) -> bool:
    """Saves a file. False if there is no such file; raises OSError if it can't be reached."""
    part = to.with_name(f"{to.name}.{threading.get_ident()}.part")
    try:
        with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "KJV-Bible-Linux"}), timeout=30) as res, part.open("wb") as f:
            while block := res.read(1 << 16):
                f.write(block)
        part.replace(to)
        return True
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return False
        raise
    finally:
        part.unlink(missing_ok=True)


class Narrator(GObject.Object):
    """One for the whole app. "changed" says that the state below is different; everything runs on the main thread."""

    __gsignals__ = {"changed": (GObject.SignalFlags.RUN_FIRST, None, ())}

    def __init__(self, bible, settings):
        super().__init__()
        self.bible, self.settings = bible, settings
        self.phase = "off"  # off, loading, playing, paused or failed
        self.where = None  # (book, chapter)
        self.verse, self.at, self.length, self.problem = 0, 0.0, 0.0, ""
        self._chapters, self._current, self._next = None, None, None
        self._ask = 0  # answers to an earlier question are dropped
        self._player, self._tick, self._start_at, self._paused_start = None, 0, None, False
        self._lock = threading.Lock()

    @property
    def voice(self):
        v = self.settings.get_string("audio-voice")
        return v if v in VOICES else "heart"

    @property
    def speed(self):
        return round(self.settings.get_double("audio-speed"), 1)

    def is_at(self, book, chapter):
        return self.phase != "off" and self.where == (book, chapter)

    # ------------------------------------------------------------------ What the reader asks for

    def play(self, book, chapter, verse=0, paused=False):
        """Reads a chapter aloud, from a verse if one is given."""
        if self._current and self.where == (book, chapter):
            if verse:
                self.seek(self._current.start_of(verse))
            self._run(Gst.State.PLAYING)
            return
        self._halt()
        self.where, self.phase, self.verse, self.at, self.length, self.problem = (book, chapter), "loading", 0, 0.0, 0.0, ""
        self.emit("changed")
        if Gst is None:
            self._fail("Install gir1.2-gstreamer-1.0 and gstreamer1.0-plugins-good, then restart the app.")
            return
        self._ask += 1
        ask, voice, known = self._ask, self.voice, self._chapters

        def work():
            chapters, reached = known, True
            if chapters is None:
                chapters, reached = self._index(voice)
            found, problem = chapters.get((book, chapter)), ""
            if found:
                try:
                    self._fetch(voice, found)
                except OSError:
                    problem = OFFLINE
            elif not chapters and not reached:
                problem = OFFLINE
            else:
                problem = f"{VOICES[voice][0]} hasn’t recorded {self.bible.label(book * 1000000 + chapter * 1000)} yet."
            GLib.idle_add(done, chapters if reached else None, found, problem)

        def done(chapters, found, problem):
            if ask == self._ask:
                self._chapters = chapters
                if problem:
                    self._fail(problem)
                else:
                    self._start(found, found.start_of(verse), paused)

        threading.Thread(target=work, daemon=True).start()

    def toggle(self):
        if self.phase == "playing":
            self._run(Gst.State.PAUSED)
        elif self.phase == "paused":
            self._run(Gst.State.PLAYING)
        elif self.phase == "failed":
            self.play(*self.where)
        elif self.phase == "loading":
            self.stop()

    def stop(self):
        self._halt()
        self.phase, self.where = "off", None
        self.emit("changed")

    def seek(self, at):
        if not self._current:
            return
        self.at = min(max(0.0, at), max(0.0, self.length - 0.2))
        self.verse = self._current.verse_at(self.at)
        if self._start_at is None:
            self._jump(self.at)
        else:
            self._start_at = self.at  # still loading the file
        self.emit("changed")

    def step(self, by):
        """One verse back or forward. Going back restarts the verse first, once it is well under way."""
        c = self._current
        if not c:
            return
        at = self._position()
        verse = c.verse_at(at)
        target = verse if by < 0 and at - c.start_of(verse) > 2 else verse + by
        if target > len(c.verses):
            self.skip(1)
        else:
            self.seek(c.start_of(target))

    def skip(self, by):
        """One chapter back or forward."""
        ref = self.where and self.bible.step(*self.where, by)
        if ref:
            self.play(*ref)

    def set_speed(self, speed):
        speed = round(min(FASTEST, max(SLOWEST, speed)), 1)
        if speed != self.speed:
            self.settings.set_double("audio-speed", speed)
            if self._current and self._start_at is None:
                self._jump(self._position())
            self.emit("changed")

    def set_voice(self, voice):
        """Changes the reader. A chapter being read carries on from the start of the same verse."""
        if voice == self.voice:
            return
        where, verse, paused = self.where, self.verse, self.phase == "paused"
        self._halt()
        self._chapters = None
        self.settings.set_string("audio-voice", voice)
        if where:
            self.play(*where, verse, paused)
        else:
            self.emit("changed")

    # ------------------------------------------------------------------ Files

    def _folder(self, voice):
        d = paths.USER_DATA / "audio" / voice
        d.mkdir(parents=True, exist_ok=True)
        return d

    def _index(self, voice):
        """The recorded chapters, from the web or else the last copy, and whether the web answered."""
        chapters, reached = {}, False
        for part in ("ot", "nt"):
            f = self._folder(voice) / f"{part}.json"
            try:
                download(f"{HOME}/audio-{voice}-{part}/index.json", f)
                reached = True
            except OSError as e:
                log.info("No list of recordings: %s", e)
            try:
                for key, c in json.loads(f.read_text())["chapters"].items():
                    b, n = map(int, key.split("-"))
                    chapters[b, n] = Chapter(b, n, c["bytes"], c["seconds"], c["verses"])
            except (OSError, ValueError, KeyError):
                pass
        return chapters, reached

    def _fetch(self, voice, c):
        """One download at a time: a chapter being fetched ahead may be asked for before it has arrived."""
        with self._lock:
            f = self._folder(voice) / c.file_name
            if not f.exists() or f.stat().st_size != c.bytes:  # a chapter recorded again has a different size
                download(f"{HOME}/audio-{voice}-{'ot' if c.book < 40 else 'nt'}/{c.file_name}", f)
                if not f.exists() or f.stat().st_size != c.bytes:
                    f.unlink(missing_ok=True)
                    raise OSError(f"{c.file_name} arrived incomplete")

    # ------------------------------------------------------------------ Sound

    def _make_player(self):
        if self._player:
            return True
        Gst.init(None)
        player, stretch = Gst.ElementFactory.make("playbin3"), Gst.ElementFactory.make("scaletempo")
        if not player or not stretch:
            return False
        player.set_property("audio-filter", stretch)  # changes the speed and keeps the pitch of the voice
        player.set_property("video-sink", Gst.ElementFactory.make("fakesink"))
        bus = player.get_bus()
        bus.add_signal_watch()
        bus.connect("message", self._message)
        self._player = player
        return True

    def _start(self, c, at, paused=False):
        if not self._make_player():
            self._fail("Install gstreamer1.0-plugins-good, then restart the app.")
            return
        self._player.set_state(Gst.State.NULL)
        self._player.set_property("uri", (self._folder(self.voice) / c.file_name).as_uri())
        self._current, self._start_at, self._paused_start = c, at, paused
        self.where, self.phase, self.problem = (c.book, c.chapter), "paused" if paused else "playing", ""
        self.verse, self.at, self.length = c.verse_at(at), at, c.seconds
        self._player.set_state(Gst.State.PAUSED)  # and on from there once the file is open
        if not self._tick:
            self._tick = GLib.timeout_add(200, self._follow)
        self.emit("changed")
        ref = self.bible.step(c.book, c.chapter, 1)
        ahead = ref and self._chapters and self._chapters.get(tuple(ref))
        if ahead:
            voice = self.voice

            def work():
                try:
                    self._fetch(voice, ahead)
                except OSError:
                    pass  # it is tried again when its turn comes

            threading.Thread(target=work, daemon=True).start()

    def _run(self, state):
        self.phase = "playing" if state == Gst.State.PLAYING else "paused"
        if self._start_at is None:
            self._player.set_state(state)
        else:
            self._paused_start = self.phase == "paused"
        self.emit("changed")

    def _jump(self, at):
        self._player.seek(self.speed, Gst.Format.TIME, Gst.SeekFlags.FLUSH | Gst.SeekFlags.ACCURATE, Gst.SeekType.SET, int(at * Gst.SECOND), Gst.SeekType.NONE, -1)

    def _position(self):
        if self._start_at is None and self._player:
            ok, t = self._player.query_position(Gst.Format.TIME)
            if ok:
                return t / Gst.SECOND
        return self.at

    def _message(self, _bus, m):
        if m.type == Gst.MessageType.ASYNC_DONE:
            if self._start_at is not None:
                at, self._start_at = self._start_at, None
                if at or self.speed != 1:
                    self._jump(at)
                if not self._paused_start:
                    self._player.set_state(Gst.State.PLAYING)
        elif m.type == Gst.MessageType.EOS and self._current:
            ref = self.bible.step(*self.where, 1)
            self.play(*ref) if ref else self.stop()
        elif m.type == Gst.MessageType.ERROR:
            error, detail = m.parse_error()
            log.warning("%s (%s)", error.message, detail)
            self._fail("This chapter’s audio couldn’t be played.")

    def _follow(self):
        if self.phase == "playing" and self._current and self._start_at is None:
            self.at = self._position()
            self.verse = self._current.verse_at(self.at)
            self.emit("changed")
        return True

    def _fail(self, problem):
        self._halt()
        self.phase, self.problem, self.length = "failed", problem, 0.0
        self.emit("changed")

    def _halt(self):
        self._ask += 1
        if self._tick:
            GLib.source_remove(self._tick)
            self._tick = 0
        if self._player:
            self._player.set_state(Gst.State.NULL)
        self._current = None
        self._start_at = None
