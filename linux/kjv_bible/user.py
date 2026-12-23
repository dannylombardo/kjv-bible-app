"""Your bookmarks, highlights, notes and reading plans."""

from __future__ import annotations

import logging
import shutil
import sqlite3
import time
from dataclasses import dataclass

from gi.repository import GObject

from . import plans
from .paths import OLD_APP, USER_DATA

log = logging.getLogger(__name__)

SCHEMA = """
CREATE TABLE IF NOT EXISTS bookmarks(verse_id INTEGER PRIMARY KEY, created INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS highlights(verse_id INTEGER PRIMARY KEY, color INTEGER NOT NULL, created INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS notes(id INTEGER PRIMARY KEY AUTOINCREMENT, verse_id INTEGER NOT NULL DEFAULT 0,
  verse_end INTEGER NOT NULL DEFAULT 0, title TEXT NOT NULL DEFAULT '', body TEXT NOT NULL DEFAULT '',
  created INTEGER NOT NULL, updated INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS plans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, about TEXT NOT NULL DEFAULT '',
  start INTEGER NOT NULL, days TEXT NOT NULL, created INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS plan_done(plan_id INTEGER NOT NULL, day INTEGER NOT NULL, PRIMARY KEY(plan_id, day));
PRAGMA user_version=2;
"""


@dataclass
class Note:
    id: int
    verse: int  # 0 for a general note
    end: int
    title: str
    body: str
    created: int
    updated: int


def now() -> int:
    return int(time.time() * 1000)


def import_old_app(target, sources=None) -> bool:
    """First start: brings over everything saved in the earlier Linux build. Its own files are left alone."""
    if target.exists():
        return False
    for folder in sources or OLD_APP:
        old = folder / "databases" / "user.db"
        if old.is_file():
            try:
                target.parent.mkdir(parents=True, exist_ok=True)
                tmp = target.with_suffix(".import")
                src, dst = sqlite3.connect(f"file:{old}?mode=ro", uri=True), sqlite3.connect(tmp)
                with dst:
                    src.backup(dst)
                src.close()
                dst.close()
                shutil.move(tmp, target)
                log.info("Imported bookmarks and notes from %s", old)
                return True
            except (OSError, sqlite3.Error):
                log.exception("Could not import %s", old)
    return False


class UserData(GObject.Object):
    __gsignals__ = {
        "marks-changed": (GObject.SignalFlags.RUN_FIRST, None, ()),  # bookmarks and highlights
        "notes-changed": (GObject.SignalFlags.RUN_FIRST, None, ()),
        "plans-changed": (GObject.SignalFlags.RUN_FIRST, None, ()),
    }

    def __init__(self, path=None):
        super().__init__()
        self.path = path or USER_DATA / "user.db"
        self.imported = import_old_app(self.path) if path is None else False
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self.db = sqlite3.connect(self.path)
        self.db.executescript(SCHEMA)
        q = self.db.execute
        self.bookmarks = dict(q("SELECT verse_id,created FROM bookmarks ORDER BY created DESC"))
        self.highlights = dict(q("SELECT verse_id,color FROM highlights ORDER BY created DESC"))
        self.notes = [Note(*r) for r in q("SELECT id,verse_id,verse_end,title,body,created,updated FROM notes ORDER BY updated DESC")]
        done = {}
        for plan, day in q("SELECT plan_id,day FROM plan_done"):
            done.setdefault(plan, set()).add(day)
        self.plans = [plans.Plan(i, n, a, s, plans.decode(d), done.get(i, set()))
                      for i, n, a, s, d in q("SELECT id,name,about,start,days FROM plans ORDER BY created")]

    # ------------------------------------------------------------------ Bookmarks and highlights

    def toggle_bookmarks(self, ids) -> bool:
        """Returns True if the verses are bookmarked afterwards."""
        ids = list(ids)
        add = not all(i in self.bookmarks for i in ids)
        with self.db:
            if add:
                t = now()
                new = {i: t for i in ids if i not in self.bookmarks}
                self.bookmarks = {**new, **self.bookmarks}
                self.db.executemany("INSERT OR REPLACE INTO bookmarks VALUES(?,?)", new.items())
            else:
                for i in ids:
                    self.bookmarks.pop(i, None)
                self.db.executemany("DELETE FROM bookmarks WHERE verse_id=?", [(i,) for i in ids])
        self.emit("marks-changed")
        return add

    def set_highlight(self, ids, color: int | None):
        ids = list(ids)
        kept = {k: v for k, v in self.highlights.items() if k not in ids}
        with self.db:
            if color is None:
                self.highlights = kept
                self.db.executemany("DELETE FROM highlights WHERE verse_id=?", [(i,) for i in ids])
            else:
                self.highlights = {**{i: color for i in ids}, **kept}
                t = now()
                self.db.executemany("INSERT OR REPLACE INTO highlights VALUES(?,?,?)", [(i, color, t) for i in ids])
        self.emit("marks-changed")

    # ------------------------------------------------------------------ Notes

    def new_note(self, verse=0, end=0) -> Note:
        """A note that is not saved until something is written in it."""
        t = now()
        return Note(max([t] + [n.id + 1 for n in self.notes]), verse, end, "", "", t, t)

    def save_note(self, note: Note):
        note.title, note.body = note.title.strip(), note.body.rstrip()
        others = [n for n in self.notes if n.id != note.id]
        with self.db:
            if note.title or note.body:
                note.updated = now()
                self.notes = [note] + others
                self.db.execute("INSERT OR REPLACE INTO notes(id,verse_id,verse_end,title,body,created,updated) VALUES(?,?,?,?,?,?,?)",
                                (note.id, note.verse, note.end, note.title, note.body, note.created, note.updated))
            else:
                if len(others) == len(self.notes):
                    return
                self.notes = others
                self.db.execute("DELETE FROM notes WHERE id=?", (note.id,))
        self.emit("notes-changed")

    def delete_note(self, note: Note):
        self.notes = [n for n in self.notes if n.id != note.id]
        with self.db:
            self.db.execute("DELETE FROM notes WHERE id=?", (note.id,))
        self.emit("notes-changed")

    def notes_for(self, verse: int) -> list[Note]:
        return [n for n in self.notes if n.verse and n.verse <= verse <= max(n.end, n.verse)]

    def noted_verses(self, lo: int, hi: int) -> set[int]:
        return {v for n in self.notes if n.verse for v in range(max(lo, n.verse), min(hi, max(n.end, n.verse)) + 1)}

    # ------------------------------------------------------------------ Reading plans

    def add_plan(self, name, about, days, start=None) -> plans.Plan:
        start = plans.today() if start is None else start
        with self.db:
            cur = self.db.execute("INSERT INTO plans(name,about,start,days,created) VALUES(?,?,?,?,?)", (name, about, start, plans.encode(days), now()))
        plan = plans.Plan(cur.lastrowid, name, about, start, days)
        self.plans.append(plan)
        self.emit("plans-changed")
        return plan

    def restore_plan(self, plan):
        """Puts back a plan that was just deleted."""
        with self.db:
            self.db.execute("INSERT INTO plans(id,name,about,start,days,created) VALUES(?,?,?,?,?,?)",
                            (plan.id, plan.name, plan.about, plan.start, plans.encode(plan.days), now()))
            self.db.executemany("INSERT OR IGNORE INTO plan_done VALUES(?,?)", [(plan.id, d) for d in plan.done])
        self.plans.append(plan)
        self.emit("plans-changed")

    def delete_plan(self, plan):
        self.plans = [p for p in self.plans if p.id != plan.id]
        with self.db:
            self.db.execute("DELETE FROM plans WHERE id=?", (plan.id,))
            self.db.execute("DELETE FROM plan_done WHERE plan_id=?", (plan.id,))
        self.emit("plans-changed")

    def set_day_done(self, plan, day: int, done: bool):
        if done == (day in plan.done):
            return
        with self.db:
            if done:
                plan.done.add(day)
                self.db.execute("INSERT OR IGNORE INTO plan_done VALUES(?,?)", (plan.id, day))
            else:
                plan.done.discard(day)
                self.db.execute("DELETE FROM plan_done WHERE plan_id=? AND day=?", (plan.id, day))
        self.emit("plans-changed")

    def catch_up(self, plan):
        """Moves the schedule so the first unread day is today."""
        plan.start = plans.today() - plan.next_day
        with self.db:
            self.db.execute("UPDATE plans SET start=? WHERE id=?", (plan.start, plan.id))
        self.emit("plans-changed")
