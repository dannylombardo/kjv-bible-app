"""The offline study assistant: looks up the Bible first, then lets a small local model answer from what it found.

The model runs in its own process (ai_worker.py), so a crash or a stuck answer can never take the reader down with it."""

from __future__ import annotations

import http.client
import json
import logging
import os
import re
import sys
import threading
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path

from gi.repository import Gio, GLib

from .bible import verse_of, vid
from .paths import ENGINE, OLD_APP, USER_DATA, data_file

log = logging.getLogger(__name__)


@dataclass(frozen=True)
class Model:
    key: str
    name: str
    summary: str
    size: str
    bytes: int
    url: str
    file: str


MODELS = [
    Model("qwen3-1.7b", "Standard", "Qwen3 1.7B. Quick on most computers; needs about 2 GB of free memory.", "0.9 GB", 932 << 20,
          "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/main/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", "qwen3-1.7b.litertlm"),
    Model("qwen3.5-4b", "Large", "Qwen3.5 4B. Better answers; best with 16 GB of memory or a recent graphics card.", "2.7 GB", 2700 << 20,
          "https://huggingface.co/litert-community/Qwen3.5-4B/resolve/main/Qwen3.5-4B_mixed_int4_gpu_composite_v0200.litertlm", "qwen3.5-4b.litertlm"),
]

SYSTEM = """You are a Bible study helper inside a King James Bible app. The user believes the King James Version is the preserved word of God in English, and you answer from that conviction.
Rules:
- Use only the King James Version. Quote it word for word from the verses given to you, and give the reference in brackets, like (John 3:16).
- Prefer the verses given to you. If you cite another verse, give only its reference unless you are sure of the exact KJV words.
- Answer plainly and warmly in under 200 words. Use short paragraphs or a short list.
- When modern versions change a verse, explain what the KJV says and what was changed.
- When a Webster's 1828 definition is given, use it to explain what the English word meant in the KJV.
- If you do not know, say so. Never invent verses."""


# Seconds to wait before each new try at a dropped download.
WAITS = (1, 2, 5, 10, 20, 30)


class Lost(OSError):
    """The connection dropped or couldn't be made, so trying again may help."""


class Download:
    """Fetches a model, or a voice for the audio Bible, into a folder. When the connection drops it
    waits a little and carries on, and a download that was given up on picks up there the next time.
    `finish` is given the file, still off the main thread, before the download counts as finished."""

    def __init__(self, model, on_change, folder=None, finish=None):
        self.model, self.on_change, self.folder, self.finish = model, on_change, folder or ModelStore.folder(), finish
        self.done, self.total, self.error, self.finished, self.cancelled = 0, model.bytes, None, False, False
        threading.Thread(target=self._run, daemon=True).start()

    def _notify(self):
        GLib.idle_add(lambda: (self.on_change(), False)[1])

    def _run(self):
        target = self.folder / self.model.file
        part = target.with_name(target.name + ".part")
        try:
            target.parent.mkdir(parents=True, exist_ok=True)
            failed = 0
            while True:
                before = part.stat().st_size if part.exists() else 0
                try:
                    self._fetch(part)
                    break
                except Lost:
                    # Only tries that bring nothing count, so a poor connection still gets there in the end.
                    if part.exists() and part.stat().st_size > before:
                        failed = 0
                    if failed >= len(WAITS) or self.cancelled:
                        raise
                    for _ in range(WAITS[failed] * 5):
                        time.sleep(0.2)
                        if self.cancelled:
                            return
                    failed += 1
            if self.cancelled:
                return
            os.replace(part, target)
            if self.finish:
                self.finish(target)
            self.finished = True
        except (OSError, ValueError) as e:
            self.error = str(getattr(e, "reason", None) or e)
            log.warning("download of %s: %s", self.model.file, e)
        self._notify()

    def _ask(self, have):
        headers = {"User-Agent": "KJV-Bible-Linux"} | ({"Range": f"bytes={have}-"} if have else {})
        try:
            return urllib.request.urlopen(urllib.request.Request(self.model.url, headers=headers), timeout=60)
        except urllib.error.HTTPError as e:
            if e.code in (408, 429) or e.code >= 500:
                raise Lost(f"the server answered {e.code}") from e
            raise
        except (OSError, http.client.HTTPException) as e:
            raise Lost(str(getattr(e, "reason", None) or e)) from e

    def _fetch(self, part):
        """One try at the rest of the file. Trouble with the connection is Lost, and trouble with the disk any other OSError."""
        have = part.stat().st_size if part.exists() else 0
        try:
            res = self._ask(have)
        except urllib.error.HTTPError as e:
            if e.code != 416:
                raise
            part.unlink()  # not a piece of today's file
            have = 0
            res = self._ask(0)
        with res:
            if res.status != 206:
                have = 0
            self.total = have + int(res.headers.get("Content-Length") or self.model.bytes)
            self.done = have
            last = 0
            with open(part, "ab" if have else "wb") as f:
                while True:
                    try:
                        chunk = res.read(1 << 19)
                    except (OSError, http.client.HTTPException) as e:
                        raise Lost(str(e)) from e
                    if not chunk or self.cancelled:
                        break
                    f.write(chunk)
                    self.done += len(chunk)
                    if self.done - last > 4 << 20:
                        last = self.done
                        self._notify()
        if self.done < self.total and not self.cancelled:
            raise Lost("the connection was lost")


class ModelStore:
    def __init__(self, settings):
        self.settings = settings
        self.downloads: dict[str, Download] = {}

    @staticmethod
    def folder() -> Path:
        return USER_DATA / "models"

    def file(self, model) -> Path | None:
        """The model on disk, including one the earlier Linux build already downloaded."""
        for folder in (self.folder(), *(o / "models" for o in OLD_APP)):
            f = folder / model.file
            if f.is_file() and f.stat().st_size > model.bytes // 2:
                return f
        return None

    @property
    def active(self) -> Model | None:
        ready = [m for m in MODELS if self.file(m)]
        return next((m for m in ready if m.key == self.settings.get_string("assistant-model")), ready[0] if ready else None)

    def start(self, model, on_change):
        self.downloads[model.key] = Download(model, on_change)

    def cancel(self, model):
        d = self.downloads.pop(model.key, None)
        if d:
            d.cancelled = True

    def delete(self, model):
        for f in (self.folder() / model.file, self.folder() / (model.file + ".part")):
            f.unlink(missing_ok=True)


@dataclass
class Grounding:
    verses: list = field(default_factory=list)
    places: list = field(default_factory=list)
    strongs: list = field(default_factory=list)
    words: list = field(default_factory=list)


class Assistant:
    def __init__(self, bible, settings):
        self.bible, self.settings = bible, settings
        self.store = ModelStore(settings)
        self.defense = [d for t in json.loads(data_file("defense.json").read_text(encoding="utf-8"))["topics"] for d in t["verses"]]
        self.proc = None
        self._loaded = None
        self._on_event = None

    # ------------------------------------------------------------------ Looking things up

    def ground(self, question, focus=0) -> Grounding:
        b = self.bible
        ids = dict.fromkeys([focus] if focus else [])
        for _, _, ref in b.references_in(question):
            if ref.verse:
                ids.update(dict.fromkeys(range(ref.id, min(max(ref.end, ref.verse), ref.verse + 9) + ref.id - ref.verse + 1)))
            else:
                ids.update(dict.fromkeys(vid(ref.book, ref.chapter, n) for n in range(1, 7)))
        direct = b.verses(list(ids)[:12])
        related = [] if len(direct) >= 8 else b.relevant_verses(question, 8 - min(4, len(direct)))
        verses = (direct + [v for v in related if v.id not in ids])[:12]
        strongs = list(dict.fromkeys(m[0].upper() + m[1].zfill(4) for m in re.findall(r"\b([HhGg])\s?(\d{1,4})\b", question)))[:3]
        return Grounding(verses, b.places_named(question), strongs, self._dictionary_words(question))

    def _dictionary_words(self, question):
        """Words to look up in Webster's: quoted words, words asked about, or uncommon KJV words."""
        q = question.lower()
        stop = set("what does did the this that word verse bible kjv mean means".split())
        asked = re.findall(r"[\"“'‘]([a-z-]{3,})[\"”'’]", q)
        if "mean" in q or "defin" in q:
            asked += re.findall(r"(?:define|definition of|meaning of|word|does|did)\s+([a-z-]{3,})", q)
        asked += re.findall(r"([a-z-]{3,})\s+mean", q)
        found = [h for w in asked if w not in stop and (h := self.bible.webster_word(w))]
        if not found:
            for w in dict.fromkeys(re.findall(r"[a-z]{4,}", q)):
                info = self.bible.vocab_word(w)
                if w not in stop and info and info[2] <= 250 and (h := self.bible.webster_word(w)):
                    found.append(h)
        return list(dict.fromkeys(found))[:2]

    def prompt(self, question, g: Grounding, focus=0) -> str:
        b, out = self.bible, []
        if g.verses:
            out += ["KJV verses:"] + [f"{b.label(v.id)}: {v.text}" for v in g.verses]
        ids = [v.id for v in g.verses]
        notes = [d for d in self.defense if d["id"] in ids]
        asks_versions = re.search(r"\b(niv|esv|nasb|nkjv|csb|rsv|asv|bsb|nlt|version|translation|modern|changed|removed|missing|omit)", question, re.I)
        if asks_versions or notes or focus:
            lines = []
            for i, a in b.alt_verses(1, ids[:6]).items():
                if a.missing:
                    lines.append(f"{b.label(i)}: modern versions (NIV, ESV, BSB) leave this verse out.")
                elif a.dropped:
                    lines.append(f"{b.label(i)}: the BSB/NIV-type text reads \"{a.text}\" and does not have: {', '.join(a.dropped)}.")
            lines += [f"{b.label(d['id'])}: {d['note']}" for d in notes]
            if lines:
                out += ["", "How modern versions differ:"] + lines
        if g.places:
            out += ["", "Places:"] + [f"{p.name}: {p.description[:300]}" for p in g.places]
        for w in g.words:
            out += ["", f"Webster's 1828 dictionary, \"{w}\":"] + [f"{s.sense}. {s.definition[:260]}" for s in b.webster(w)[:4]]
        for s in g.strongs:
            e = b.lexicon(s)
            if e:
                out.append(f"Strong's {s} {e.lemma} ({e.translit}): {e.gloss}. {re.sub('<[^>]*>', '', e.definition)[:300]}")
        return "\n".join(out + ["", f"Question: {question.strip()}"]).strip()

    # ------------------------------------------------------------------ The model process

    def _start(self, model):
        path = self.store.file(model)
        gpu = self.settings.get_boolean("assistant-gpu")
        key = (str(path), gpu)
        if self.proc and self._loaded == key:
            return
        self.stop()
        env = Gio.SubprocessLauncher.new(Gio.SubprocessFlags.STDIN_PIPE | Gio.SubprocessFlags.STDOUT_PIPE)
        # What the installed package bundles, and this source tree
        extra = [str(p) for p in (Path(__file__).resolve().parent.parent, ENGINE) if p]
        env.setenv("PYTHONPATH", os.pathsep.join(extra + ([os.environ["PYTHONPATH"]] if os.environ.get("PYTHONPATH") else [])), True)
        self.proc = env.spawnv([sys.executable, "-m", "kjv_bible.ai_worker", str(path), "gpu" if gpu else "cpu"])
        self._loaded = key
        self._read(self.proc, Gio.DataInputStream.new(self.proc.get_stdout_pipe()))

    def _read(self, proc, stream):
        def done(s, res):
            try:
                line, _ = s.read_line_finish_utf8(res)
            except GLib.Error:
                line = None
            if proc is not self.proc:
                return  # stopped, and maybe replaced
            if line is None:
                self.proc = None
                if self._on_event:
                    fn, self._on_event = self._on_event, None
                    fn({"error": "The model stopped unexpectedly. It may need more free memory than this computer has."})
                return
            try:
                event = json.loads(line)
            except ValueError:
                event = {}  # something the native library printed
            if self._on_event and event:
                fn = self._on_event
                if event.keys() & {"done", "error"}:
                    self._on_event = None
                fn(event)
            self._read(proc, stream)

        stream.read_line_async(GLib.PRIORITY_DEFAULT, None, done)

    def ask(self, question, grounding, focus, history, on_event):
        """on_event gets {"status"}, {"text": the answer so far}, then {"done"} or {"error"}."""
        model = self.store.active
        try:
            self._start(model)
            self._on_event = on_event
            messages = [m for q, a in history[-2:] for m in ({"role": "user", "content": q}, {"role": "model", "content": a[:700]})]
            request = {"system": SYSTEM, "history": messages, "prompt": self.prompt(question, grounding, focus)}
            pipe = self.proc.get_stdin_pipe()
            pipe.write_all((json.dumps(request) + "\n").encode(), None)
            pipe.flush(None)
        except (GLib.Error, AttributeError) as e:
            self.stop()
            on_event({"error": str(e)})

    def stop(self):
        """Ends the answer and frees the model's memory."""
        proc, self.proc, self._on_event = self.proc, None, None
        if proc:
            proc.force_exit()
