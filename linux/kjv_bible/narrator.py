"""The audio Bible: plays recorded chapters, verse by verse.

Each voice is one file, downloaded when it is wanted and unpacked into a folder of chapters. tools/release/publish-voices.sh
makes those files.
"""

from __future__ import annotations

import json
import logging
import re
import shutil
import tarfile
from bisect import bisect_right
from dataclasses import dataclass

import gi

try:
    gi.require_version("Gst", "1.0")
    from gi.repository import Gst
except (ImportError, ValueError):  # GStreamer's bindings are not installed
    Gst = None
from gi.repository import GLib, GObject

from . import paths
from .assistant import Download, Model

log = logging.getLogger(__name__)

VOICES = {"heart": ("Heart", "Woman, American"), "michael": ("Michael", "Man, American"), "george": ("George", "Man, British")}
FILES = {key: Model(key, *VOICES[key], f"{mb} MB", mb * 1_000_000, f"https://github.com/dannylombardo/kjv-bible-app/releases/download/voices/kjv-voice-{key}-webm.tar", f"{key}.tar")
         for key, mb in (("heart", 560), ("michael", 630), ("george", 600))}
SLOWEST, FASTEST = 0.5, 2.0


@dataclass
class Chapter:
    book: int
    chapter: int
    seconds: float
    verses: list[float]  # the second each verse starts

    @property
    def file_name(self):
        return f"{self.book:02}-{self.chapter:03}.webm"

    def verse_at(self, at):
        """The verse being read; the chapter's announcement counts as verse 1."""
        return max(1, bisect_right(self.verses, at + 0.05))

    def start_of(self, verse):
        return self.verses[verse - 1] if 1 < verse <= len(self.verses) else 0.0


def folder(voice):
    return paths.USER_DATA / "voices" / voice


def ready(voice):
    return (folder(voice) / "index.json").is_file()


def unpack(tar):
    """Turns a voice's file into its folder. The list of chapters comes last in it, so a file cut short is noticed."""
    target = tar.with_suffix("")
    part = target.with_suffix(".unpacking")
    shutil.rmtree(part, ignore_errors=True)
    part.mkdir(parents=True)
    try:
        last = ""
        with tarfile.open(tar, "r:") as t:
            for m in t:
                last = m.name
                if not m.isfile() or not re.fullmatch(r"\d\d-\d{3}\.webm|index\.json", last):
                    raise tarfile.ReadError(f"unexpected {last}")
                with t.extractfile(m) as source, open(part / last, "wb") as f:
                    shutil.copyfileobj(source, f, 1 << 20)
        if last != "index.json":
            raise tarfile.ReadError("incomplete")
    except tarfile.TarError as e:
        shutil.rmtree(part, ignore_errors=True)
        tar.unlink()
        raise OSError("the file arrived damaged") from e
    except OSError:
        shutil.rmtree(part, ignore_errors=True)
        raise
    shutil.rmtree(target, ignore_errors=True)
    part.rename(target)
    tar.unlink()


def recorded(voice):
    """The voice's chapters by (book, chapter), or none when it isn't downloaded."""
    try:
        index = json.loads((folder(voice) / "index.json").read_text())["chapters"]
    except OSError:
        return {}
    keys = ((tuple(map(int, key.split("-"))), c) for key, c in index.items())
    return {key: Chapter(*key, c["seconds"], c["verses"]) for key, c in keys}


class Narrator(GObject.Object):
    """One for the whole app. "changed" says that the state below is different; everything runs on the main thread."""

    __gsignals__ = {"changed": (GObject.SignalFlags.RUN_FIRST, None, ()), "voices": (GObject.SignalFlags.RUN_FIRST, None, ()),
                    "choose": (GObject.SignalFlags.RUN_FIRST, None, ())}

    def __init__(self, bible, settings):
        super().__init__()
        self.bible, self.settings = bible, settings
        self.phase = "off"  # off, playing, paused or failed
        self.where = None  # (book, chapter)
        self.verse, self.at, self.length, self.problem = 0, 0.0, 0.0, ""
        self._chapters, self._current = None, None
        self._player, self._tick, self._start_at, self._paused_start = None, 0, None, False
        self.downloads: dict[str, Download] = {}

    @property
    def voice(self):
        """The chosen voice, or another one if only that is downloaded."""
        v = self.settings.get_string("audio-voice")
        return v if v in VOICES and ready(v) else next(filter(ready, VOICES), v if v in VOICES else "heart")

    # ------------------------------------------------------------------ Voices

    def download(self, voice):
        """The panel of voices shows `downloads`; "voices" says when to look again."""
        self.downloads[voice] = Download(FILES[voice], lambda: self._downloaded(voice), folder(voice).parent, unpack)
        self.emit("voices")

    def _downloaded(self, voice):
        d = self.downloads.get(voice)
        if d and d.finished:
            del self.downloads[voice]
            if self.phase == "failed" and self._chapters is None:
                self.stop()  # it only said that a voice was needed
        self.emit("voices")

    def cancel(self, voice):
        if d := self.downloads.pop(voice, None):
            d.cancelled = True
        self.emit("voices")

    def delete(self, voice):
        if voice == self.voice:
            self.stop()
            self._chapters = None
        shutil.rmtree(folder(voice), ignore_errors=True)
        self.emit("voices")
        self.emit("changed")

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
        self.where, self.verse, self.at = (book, chapter), 0, 0.0
        if Gst is None:
            self._fail("Install gir1.2-gstreamer-1.0, gstreamer1.0-plugins-base and gstreamer1.0-plugins-good, then restart the app.")
            return
        if not ready(self.voice):
            self._chapters = None
            self._fail("Download a voice to hear the Bible read aloud.")
            self.emit("choose")
            return
        # Settles on this voice, so that another one arriving meanwhile doesn't take over.
        self.settings.set_string("audio-voice", self.voice)
        if self._chapters is None:
            self._chapters = recorded(self.voice)
        found = self._chapters.get((book, chapter))
        if found:
            self._start(found, found.start_of(verse), paused)
        else:
            self._fail(f"{VOICES[self.voice][0]} hasn’t recorded {self.bible.label(book * 1000000 + chapter * 1000)} yet.")

    def toggle(self):
        if self.phase == "playing":
            self._run(Gst.State.PAUSED)
        elif self.phase == "paused":
            self._run(Gst.State.PLAYING)
        elif self.phase == "failed":
            self.play(*self.where)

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
        self._player.set_property("uri", (folder(self.voice) / c.file_name).as_uri())
        self._current, self._start_at, self._paused_start = c, at, paused
        self.where, self.phase, self.problem = (c.book, c.chapter), "paused" if paused else "playing", ""
        self.verse, self.at, self.length = c.verse_at(at), at, c.seconds
        self._player.set_state(Gst.State.PAUSED)  # and on from there once the file is open
        if not self._tick:
            self._tick = GLib.timeout_add(200, self._follow)
        self.emit("changed")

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
        if self._tick:
            GLib.source_remove(self._tick)
            self._tick = 0
        if self._player:
            self._player.set_state(Gst.State.NULL)
        self._current = None
        self._start_at = None
