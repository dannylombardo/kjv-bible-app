"""The parts with no window: references, search, plans, saved data and what comes over from the earlier Linux build."""

import datetime
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from kjv_bible import plans
from kjv_bible.bible import Bible, heading_words, place_name, vid
from kjv_bible.paths import data_file
from kjv_bible.user import UserData, import_old_app

bible = Bible()

# The tables as the shared Android code creates them (app/src/main/java/app/kjvbible/data/UserRepository.kt).
OLD_SCHEMA = (Path(__file__).parent / "old_user_db.sql").read_text()


class References(unittest.TestCase):
    def check(self, text, book, chapter, verse=0, end=0):
        ref = bible.parse(text)
        self.assertIsNotNone(ref, text)
        self.assertEqual((ref.book, ref.chapter, ref.verse, ref.end or ref.verse), (book, chapter, verse, end or verse), text)

    def test_forms(self):
        self.check("John 3:16", 43, 3, 16)
        self.check("john 3 16", 43, 3, 16)
        self.check("1 cor 13:4-7", 46, 13, 4, 7)
        self.check("1co13", 46, 13)
        self.check("ps 23", 19, 23)
        self.check("Song of Solomon 2:1", 22, 2, 1)
        self.check("II Timothy 3:16", 55, 3, 16)

    def test_not_references(self):
        for text in ("", "charity", "firefox", "John 99:1"):
            self.assertIsNone(bible.parse(text), text)

    def test_step_crosses_books(self):
        self.assertEqual(tuple(bible.step(1, 50, 1)), (2, 1))
        self.assertEqual(tuple(bible.step(40, 1, -1)), (39, 4))
        self.assertIsNone(bible.step(66, 22, 1))


class Text(unittest.TestCase):
    def test_whole_bible(self):
        self.assertEqual(len(bible.books), 66)
        self.assertEqual(sum(bible.sizes.values()), 31102)

    def test_search(self):
        found = {v.id for v in bible.search("faith hope charity")}
        self.assertIn(vid(46, 13, 13), found)
        self.assertEqual(bible.search('"in the beginning god"')[0].id, vid(1, 1, 1))
        for text in ("\" * ( OR", "\"", "-", "NEAR/2 *"):  # nothing typed may break the query
            bible.search(text)

    def test_concordance(self):
        word, times, verses = bible.vocab_word("charity")
        self.assertEqual((word, times, verses), ("charity", 28, 24))

    def test_psalm_titles(self):
        verse = lambda c, v=1: bible.verse(vid(19, c, v))
        rest = lambda v: " ".join(v.text.split()[heading_words(v):])
        self.assertTrue(rest(verse(23)).startswith("The Lord is my shepherd"))
        self.assertTrue(rest(verse(18)).startswith("I will love thee"))
        self.assertTrue(rest(verse(54)).startswith("Save me, O God"))
        self.assertTrue(rest(verse(119, 9)).startswith("Wherewithal"))
        self.assertEqual(heading_words(verse(1)), 0)
        self.assertEqual(sum(bool(heading_words(verse(c))) for c in range(1, 151) if c != 119), 116)

    def test_verse_of_the_day_is_the_phone_apps(self):
        ids = json.loads(data_file("daily.json").read_text())
        self.assertEqual(bible.verse_of_the_day(datetime.date(1970, 1, 1)).id, ids[0])
        self.assertEqual(bible.verse_of_the_day(datetime.date(1970, 1, 1) + datetime.timedelta(len(ids) + 3)).id, ids[3])

    def test_place_names(self):
        self.assertEqual([place_name(n) for n in ("Hermon_Mount", "Olives_Mount", "Siddim_Valley", "King's_Valley", "Red_Sea")],
                         ["Mount Hermon", "Mount of Olives", "Valley of Siddim", "King's Valley", "Red Sea"])


class Plans(unittest.TestCase):
    def test_every_template_covers_its_chapters_once(self):
        books = {"year": (1, 66), "old_new": (1, 66), "nt90": (40, 66), "gospels": (40, 43)}
        for key, *_ in plans.TEMPLATES:
            days = plans.build(key, bible)
            self.assertTrue(all(days), key)
            self.assertEqual(plans.decode(plans.encode(days)), days)
            if key in books:
                lo, hi = books[key]
                read = sorted(tuple(c) for d in days for c in d)
                self.assertEqual(read, [c for c in bible.chapters if lo <= c[0] <= hi], key)


class Saved(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)
        self.path = Path(self.dir.name) / "user.db"

    def reopen(self):
        return UserData(self.path)

    def test_marks_notes_and_plans_survive_a_restart(self):
        u = self.reopen()
        self.assertTrue(u.toggle_bookmarks([43003016]))
        u.set_highlight([43003016, 43003017], 2)
        u.set_highlight([43003017], None)
        n = u.new_note(43003016, 43003017)
        n.title, n.body = "Title", "Body\n\nmore"
        u.save_note(n)
        p = u.add_plan("Gospels", "", plans.build("gospels", bible))
        u.set_day_done(p, 0, True)
        u = self.reopen()
        self.assertEqual(list(u.bookmarks), [43003016])
        self.assertEqual(u.highlights, {43003016: 2})
        self.assertEqual([(x.title, x.body, x.verse, x.end) for x in u.notes], [("Title", "Body\n\nmore", 43003016, 43003017)])
        self.assertEqual(u.noted_verses(43003000, 43003999), {43003016, 43003017})
        self.assertEqual((u.plans[0].done_count, u.plans[0].next_day), (1, 1))
        self.assertFalse(u.toggle_bookmarks([43003016]))
        self.assertEqual(list(self.reopen().bookmarks), [])

    def test_an_emptied_note_goes_away(self):
        u = self.reopen()
        n = u.new_note()
        n.body = "x"
        u.save_note(n)
        n.body = "  "
        u.save_note(n)
        self.assertEqual(self.reopen().notes, [])

    def test_brings_over_the_earlier_app(self):
        old = Path(self.dir.name) / "KJV Bible"
        (old / "databases").mkdir(parents=True)
        db = sqlite3.connect(old / "databases/user.db")
        db.executescript(OLD_SCHEMA)
        db.commit()
        db.close()
        target = Path(self.dir.name) / "new/user.db"
        self.assertTrue(import_old_app(target, [old]))
        u = UserData(target)
        self.assertEqual(list(u.bookmarks), [45008028])
        self.assertEqual(u.highlights, {43003016: 1})
        self.assertEqual([n.title for n in u.notes], ["Kept"])
        self.assertEqual((u.plans[0].name, u.plans[0].done_count), ("Old plan", 1))
        self.assertFalse(import_old_app(target, [old]), "must not replace what is there")


if __name__ == "__main__":
    unittest.main()
