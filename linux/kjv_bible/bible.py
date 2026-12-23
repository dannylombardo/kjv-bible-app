"""Read-only access to the bundled Bible database: KJV text, Hebrew and Greek, lexicon, places, timeline."""

from __future__ import annotations

import datetime
import json
import math
import re
import sqlite3
from collections import OrderedDict
from dataclasses import dataclass, field, replace
from functools import lru_cache

from .paths import data_file

RED, ITALIC, TAG_SEP = "\x1d", "\x1e", "\x1f"

# Prophesied events have no dates: they are stored as years after FUTURE (the Lord's coming for his church).
FUTURE = 10000.0
ETERNITY = FUTURE + 1120

_STOP = set(
    "the and that what who why how does did for with about this from was were are bible verse verses say says said mean "
    "means tell explain where when which his her their there you your can will shall into unto have has had not but all "
    "any kjv king james please show give find book".split()
)


def vid(book: int, chapter: int, verse: int) -> int:
    return book * 1_000_000 + chapter * 1000 + verse


def book_of(v: int) -> int:
    return v // 1_000_000


def chapter_of(v: int) -> int:
    return v // 1000 % 1000


def verse_of(v: int) -> int:
    return v % 1000


@dataclass(frozen=True)
class Book:
    id: int
    name: str
    short: str
    testament: int
    chapters: int


@dataclass(frozen=True)
class Verse:
    id: int
    text: str

    @property
    def book(self):
        return book_of(self.id)

    @property
    def chapter(self):
        return chapter_of(self.id)

    @property
    def verse(self):
        return verse_of(self.id)


def heading_words(v: Verse) -> int:
    """How many words of a verse are really a heading: a psalm's title, or a letter in Psalm 119."""
    if v.id // 1_000_000 != 19:
        return 0
    if v.id // 1000 == 19119:
        return 2 if "\u05d0" <= v.text[0] <= "\u05ea" else 0
    if v.verse != 1 or not re.match(r"To the chief|(A|An) (Psalm|Song|Prayer)|Michtam|Maschil|Shiggaion|David.s Psalm", v.text):
        return 0
    end = {19018001: "And he said,", 19054001: "hide himself with us?"}.get(v.id, ". ")
    return len(v.text[: v.text.index(end) + len(end)].split())


@dataclass(frozen=True)
class Token:
    word: str
    strongs: tuple
    italic: bool
    red: bool


@dataclass(frozen=True)
class Word:
    pos: int
    original: str
    translit: str
    gloss: str
    strong: str
    morph: str


@dataclass(frozen=True)
class LexEntry:
    strong: str
    lemma: str
    translit: str
    morph: str
    gloss: str
    definition: str


def place_name(name: str) -> str:
    """Hermon_Mount in the data is Mount Hermon to a reader."""
    name = name.replace("_", " ")
    if name.endswith(" Mount"):
        return "Mount " + ("of Olives" if name.startswith("Olives") else name[:-6])
    if name.endswith((" Valley", " Lower", " Upper")) and "'" not in name:
        rest, _, kind = name.rpartition(" ")
        return f"Valley of {rest}" if kind == "Valley" else f"{kind} {rest}"
    return "Sea of Egypt" if name == "Egypt Sea" else "Sea of Jazer" if name == "Jazer Sea" else name


@dataclass(frozen=True)
class Place:
    id: int
    name: str
    lat: float
    lon: float
    region: str
    description: str

    def __post_init__(self):
        object.__setattr__(self, "name", place_name(self.name))


@dataclass(frozen=True)
class CrossRef:
    start: int
    end: int
    votes: int
    text: str


@dataclass(frozen=True)
class Hit:
    verse: Verse
    words: frozenset


@dataclass(frozen=True)
class Version:
    id: int
    code: str
    name: str
    about: str


@dataclass(frozen=True)
class AltVerse:
    id: int
    text: str
    dropped: tuple
    missing: bool

    @property
    def changed(self):
        return self.missing or bool(self.dropped)


@dataclass(frozen=True)
class Sense:
    word: str
    pos: str
    etymology: str
    sense: int
    definition: str


@dataclass(frozen=True)
class TimelineItem:
    id: int
    kind: str
    title: str
    start: float
    end: float
    verse: int
    place: int
    note: str
    tag: str
    w_start: float
    w_end: float


@dataclass(frozen=True)
class Journey:
    id: int
    name: str
    about: str
    color: str
    start: float
    end: float
    verse: int


@dataclass(frozen=True)
class Stop:
    seq: int
    name: str
    lat: float
    lon: float
    verse: int
    place: int
    note: str


@dataclass(frozen=True)
class Reference:
    """A parsed reference. verse is 0 for a whole chapter; end is the last verse of a range."""

    book: int
    chapter: int
    verse: int = 0
    end: int = 0

    @property
    def id(self):
        return vid(self.book, self.chapter, self.verse)


def year_label(y: float) -> str:
    if y >= FUTURE - 1:
        return "Future"
    n = math.floor(y + 1e-6)
    return f"{1 - n} BC" if n <= 0 else f"AD {n}"


def span_label(start: float, end: float) -> str:
    if start >= FUTURE - 1:
        return "Future"
    if end >= FUTURE - 1:
        return f"{year_label(start)} – future"
    a, b = math.floor(start + 1e-6), math.floor(end + 1e-6)
    if b <= a:
        return year_label(start)
    if b <= 0:
        return f"{1 - a}–{1 - b} BC"
    if a > 0:
        return f"AD {a}–{b}"
    return f"{year_label(start)} – {year_label(end)}"


def base_strong(s: str) -> str:
    m = re.match(r"([HG])(\d+)", s)
    return m[1] + m[2][:4].zfill(4) if m else s


def short_strong(s: str) -> str:
    """H0430G -> H430"""
    m = re.match(r"([HG])0*(\d+)", s)
    return m[1] + m[2] if m else s


def parse_tokens(raw: str) -> list[Token]:
    out = []
    for t in raw.split(" "):
        if not t:
            continue
        red = t.startswith(RED)
        if red:
            t = t[1:]
        italic = t.startswith(ITALIC)
        if italic:
            t = t[1:]
        word, _, tags = t.partition(TAG_SEP)
        out.append(Token(word, tuple(tags.split(",")) if tags else (), italic, red))
    return out


def fts_query(raw: str) -> str | None:
    """Words match as prefixes; text in quotes matches as a phrase."""
    parts = []
    for phrase, word in re.findall(r'"([^"]+)"|([^\s"]+)', raw):
        if phrase.strip():
            words = re.findall(r"[^\W_]+(?:'[^\W_]+)*", phrase)
            if words:
                parts.append('"' + " ".join(words) + '"')
        else:
            w = re.sub(r"[^\w']|_", "", word)
            if w.strip("'"):
                parts.append(w + "*")
    return " ".join(parts) or None


class Bible:
    def __init__(self, path=None):
        path = path or data_file("bible.db")
        self.db = sqlite3.connect(f"file:{path}?mode=ro&immutable=1", uri=True, check_same_thread=False)
        self.books = [Book(*r) for r in self.db.execute("SELECT id,name,short_name,testament,chapters FROM books ORDER BY id")]
        self.chapters = [(b.id, c) for b in self.books for c in range(1, b.chapters + 1)]
        self._index = {ref: i for i, ref in enumerate(self.chapters)}
        self.versions = [Version(*r) for r in self.db.execute("SELECT id,code,name,about FROM versions ORDER BY id")]
        self._names = {}
        for b in self.books:
            self._names[self._key(b.name)] = b
            self._names.setdefault(self._key(b.short), b)
        for alias, name in {
            "psalm": "Psalms", "songofsongs": "Song of Solomon", "canticles": "Song of Solomon", "revelations": "Revelation",
            "jn": "John", "1jn": "1 John", "2jn": "2 John", "3jn": "3 John", "mt": "Matthew", "mk": "Mark", "lk": "Luke",
            "phil": "Philippians", "phlm": "Philemon", "jas": "James", "gn": "Genesis", "dt": "Deuteronomy", "prv": "Proverbs",
            "jdg": "Judges", "judg": "Judges", "jude": "Jude", "ezk": "Ezekiel", "eze": "Ezekiel", "php": "Philippians",
        }.items():
            hit = next((b for b in self.books if b.name == name), None)
            if hit:
                self._names[alias] = hit

    @staticmethod
    def _key(name: str) -> str:
        return re.sub(r"[^a-z0-9]", "", name.lower())

    def _q(self, sql, *args):
        return self.db.execute(sql, args).fetchall()

    # ------------------------------------------------------------------ References

    def book(self, book_id: int) -> Book:
        return self.books[max(1, min(66, book_id)) - 1]

    def label(self, v: int, short=False) -> str:
        b = self.book(book_of(v))
        ref = f"{b.short if short else b.name} {chapter_of(v)}"
        return f"{ref}:{verse_of(v)}" if verse_of(v) else ref

    def range_label(self, start: int, end: int) -> str:
        if end <= start:
            return self.label(start)
        if start // 1000 == end // 1000:
            return f"{self.label(start)}–{verse_of(end)}"
        if book_of(start) == book_of(end):
            return f"{self.label(start)}–{chapter_of(end)}:{verse_of(end)}"
        return f"{self.label(start)} – {self.label(end)}"

    def selection_label(self, ids) -> str:
        """Verses of one chapter as "John 3:16–18, 20"."""
        nums = sorted(verse_of(i) for i in ids)
        if not nums:
            return ""
        runs = []
        for n in nums:
            if runs and n == runs[-1][1] + 1:
                runs[-1][1] = n
            else:
                runs.append([n, n])
        return f"{self.label(min(ids) // 1000 * 1000)}:" + ", ".join(str(a) if a == b else f"{a}–{b}" for a, b in runs)

    def find_book(self, name: str) -> Book | None:
        key = self._key(name)
        if not key:
            return None
        if key in self._names:
            return self._names[key]
        if len(key) >= 2:
            return next((b for b in self.books if self._key(b.name).startswith(key)), None)
        return None

    def parse(self, raw: str) -> Reference | None:
        """"John 3:16", "1 cor 13", "jn 3 16-18", "ps23.1", "Jude 5", "Romans"."""
        m = re.fullmatch(
            r"\s*([1-3]?\s*[A-Za-z][A-Za-z .]*?)\.?\s*(?:(\d{1,3})(?:\s*[:. ]\s*(\d{1,3})(?:\s*[-–]\s*(\d{1,3}))?)?)?\s*", raw or "")
        if not m:
            return None
        name = re.sub(r"^(III|II|I)\s+(?=[A-Za-z])", lambda r: f"{len(r[1])} ", m[1].strip(), flags=re.I)
        book = self.find_book(name)
        if not book:
            return None
        if m[2] is None:
            return Reference(book.id, 1)
        chapter, verse, end = int(m[2]), int(m[3] or 0), int(m[4] or 0)
        if book.chapters == 1 and chapter > 1 and not verse:
            chapter, verse = 1, chapter
        if not 1 <= chapter <= book.chapters:
            return None
        if verse:
            last = self.verse_count(book.id, chapter)
            if verse > last:
                return None
            end = min(end, last) if end > verse else 0
        return Reference(book.id, chapter, verse, end)

    @property
    @lru_cache(maxsize=1)
    def ref_regex(self):
        names = sorted({n for b in self.books for n in (b.name, b.short)} | {"Psalm"}, key=len, reverse=True)
        alt = "|".join(re.escape(n).replace(r"\ ", r"\s*") for n in names)
        return re.compile(rf"\b({alt})\.?\s+(\d{{1,3}})(?::(\d{{1,3}})(?:\s*[-–]\s*(\d{{1,3}}))?)?(?!\d)", re.I)

    def references_in(self, text: str) -> list[tuple[int, int, Reference]]:
        """Every reference written in a text, with its position."""
        out = []
        for m in self.ref_regex.finditer(text):
            ref = self.parse(f"{m[1]} {m[2]}" + (f":{m[3]}" if m[3] else "") + (f"-{m[4]}" if m[4] else ""))
            if ref:
                out.append((m.start(), m.end(), ref))
        return out

    def step(self, book: int, chapter: int, by: int) -> tuple[int, int] | None:
        i = self._index[(book, chapter)] + by
        return self.chapters[i] if 0 <= i < len(self.chapters) else None

    # ------------------------------------------------------------------ Text

    @lru_cache(maxsize=64)
    def chapter(self, book: int, chapter: int) -> list[Verse]:
        return [Verse(*r) for r in self._q("SELECT id,text FROM verses WHERE book=? AND chapter=? ORDER BY verse", book, chapter)]

    def verse_count(self, book: int, chapter: int) -> int:
        return self.sizes.get((book, chapter), 0)

    @property
    @lru_cache(maxsize=1)
    def sizes(self) -> dict:
        return {(b, c): n for b, c, n in self._q("SELECT book,chapter,COUNT(*) FROM verses GROUP BY book,chapter")}

    @lru_cache(maxsize=64)
    def markup(self, book: int, chapter: int) -> dict[int, list[Token]]:
        lo = vid(book, chapter, 0)
        return {i: parse_tokens(t) for i, t in self._q("SELECT id,tokens FROM markup WHERE id BETWEEN ? AND ?", lo, lo + 999)}

    def verses(self, ids) -> list[Verse]:
        ids = sorted(set(ids))
        out = []
        for i in range(0, len(ids), 500):
            chunk = ids[i : i + 500]
            out += [Verse(*r) for r in self._q(f"SELECT id,text FROM verses WHERE id IN ({','.join('?' * len(chunk))}) ORDER BY id", *chunk)]
        return out

    def verse(self, v: int) -> Verse | None:
        return next(iter(self.verses([v])), None)

    def passage(self, ref: Reference) -> list[Verse]:
        if not ref.verse:
            return self.chapter(ref.book, ref.chapter)
        return [v for v in self.chapter(ref.book, ref.chapter) if ref.verse <= v.verse <= max(ref.end, ref.verse)]

    def range(self, start: int, end: int) -> list[Verse]:
        return [Verse(*r) for r in self._q("SELECT id,text FROM verses WHERE id BETWEEN ? AND ? ORDER BY id", start, max(start, end))]

    def verse_of_the_day(self, date: datetime.date | None = None) -> Verse:
        ids = json.loads(data_file("daily.json").read_text())
        # The same verse on the same day as the phone app (days since 1970).
        days = ((date or datetime.date.today()) - datetime.date(1970, 1, 1)).days
        v = self.verse(ids[days % len(ids)])
        return replace(v, text=" ".join(v.text.split(" ")[heading_words(v):]))

    # ------------------------------------------------------------------ Search and concordance

    def search(self, raw: str, first=1, last=66, limit=2000) -> list[Verse]:
        match = fts_query(raw)
        if not match:
            return []
        try:
            return [Verse(*r) for r in self._q(
                "SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? "
                "AND v.book BETWEEN ? AND ? ORDER BY v.id LIMIT ?", match, first, last, limit)]
        except sqlite3.OperationalError:
            return []

    def vocab(self, prefix: str, limit=400) -> list[tuple[str, int, int]]:
        p = prefix.strip().lower()
        if not p:
            return self._q("SELECT word,count,verses FROM vocab ORDER BY count DESC LIMIT ?", limit)
        return self._q("SELECT word,count,verses FROM vocab WHERE word>=? AND word<? ORDER BY word LIMIT ?", p, p + "\uffff", limit)

    def vocab_word(self, word: str):
        return next(iter(self._q("SELECT word,count,verses FROM vocab WHERE word=?", word.lower())), None)

    def word_verses(self, word: str) -> list[Verse]:
        w = re.sub(r"[^a-z']", "", word.lower())
        if not w:
            return []
        rx = re.compile(rf"\b{re.escape(w)}\b", re.I)
        rows = self._q("SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? ORDER BY v.id", f'"{w}"')
        return [Verse(*r) for r in rows if rx.search(r[1])]

    def strongs_for_word(self, word: str) -> list[tuple[str, int]]:
        return self._q("SELECT strong,count(*) n FROM kjv_strongs WHERE english=? COLLATE NOCASE GROUP BY strong ORDER BY n DESC LIMIT 30", word)

    # ------------------------------------------------------------------ Hebrew and Greek

    def words(self, v: int) -> list[Word]:
        return [Word(*r) for r in self._q(
            "SELECT pos,original,translit,gloss,strong,morph FROM words WHERE book=? AND chapter=? AND verse=? ORDER BY pos",
            book_of(v), chapter_of(v), verse_of(v))]

    def lexicon(self, strong: str) -> LexEntry | None:
        for key in dict.fromkeys((strong, base_strong(strong))):
            row = self._q("SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE strong=?", key)
            if row:
                return LexEntry(*row[0])
        return None

    def search_lexicon(self, raw: str, limit=200) -> list[LexEntry]:
        q = raw.strip()
        if not q:
            return []
        m = re.fullmatch(r"([HhGg])\s*0*(\d{1,4})", q)
        if m:
            hit = self.lexicon(m[1].upper() + m[2].zfill(4))
            return [hit] if hit else []
        like = f"%{q}%"
        return [LexEntry(*r) for r in self._q(
            "SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon WHERE length(strong)=5 AND (gloss LIKE ? OR translit LIKE ? "
            "OR lemma LIKE ?) ORDER BY (gloss LIKE ?) DESC, length(gloss) LIMIT ?", like, like, like, f"{q}%", limit)]

    def renderings(self, strong: str) -> list[tuple[str, int]]:
        return self._q("SELECT lower(english) e,count(*) n FROM kjv_strongs WHERE strong=? AND english<>'' GROUP BY e ORDER BY n DESC", base_strong(strong))

    def strong_hits(self, strong: str) -> list[Hit]:
        found = OrderedDict()
        for v, eng, text in self._q(
                "SELECT k.verse_id,k.english,v.text FROM kjv_strongs k JOIN verses v ON v.id=k.verse_id WHERE k.strong=? ORDER BY k.verse_id",
                base_strong(strong)):
            found.setdefault(v, (text, set()))[1].add(eng.lower())
        return [Hit(Verse(v, text), frozenset(words)) for v, (text, words) in found.items()]

    def cross_refs(self, v: int, limit=80) -> list[CrossRef]:
        return [CrossRef(*r) for r in self._q(
            "SELECT x.to_start,x.to_end,x.votes,coalesce(v.text,'') FROM xrefs x LEFT JOIN verses v ON v.id=x.to_start "
            "WHERE x.from_id=? ORDER BY x.votes DESC LIMIT ?", v, limit)]

    # ------------------------------------------------------------------ Other versions

    def _drops(self, version: int, where: str, *args) -> dict:
        return {i: (tuple(w for w in words.split(",") if w), missing == 1)
                for i, words, missing in self._q(f"SELECT id,words,missing FROM keydiff WHERE version=? AND {where}", version, *args)}

    def _alt(self, version, where, args, ids=None) -> dict[int, AltVerse]:
        drops = self._drops(version, where, *args)
        rows = dict(self._q(f"SELECT id,text FROM alt WHERE version=? AND {where}", version, *args))
        out = {}
        for i in ids if ids is not None else sorted(rows.keys() | drops.keys()):
            words, missing = drops.get(i, ((), False))
            text = rows.get(i, "")
            out[i] = AltVerse(i, text, words, missing or not text.strip())
        return out

    def alt_chapter(self, version: int, book: int, chapter: int) -> dict[int, AltVerse]:
        lo = vid(book, chapter, 0)
        return self._alt(version, "id BETWEEN ? AND ?", (lo, lo + 999))

    def alt_verses(self, version: int, ids) -> dict[int, AltVerse]:
        ids = list(ids)
        return self._alt(version, f"id IN ({','.join(map(str, map(int, ids)))})", (), ids) if ids else {}

    def changes(self, version: int, word: str) -> list[int]:
        """Verses where a version leaves out a key word ("" for whole verses left out)."""
        if not word:
            return [r[0] for r in self._q("SELECT id FROM keydiff WHERE version=? AND missing=1 ORDER BY id", version)]
        return [r[0] for r in self._q("SELECT id FROM keydiff WHERE version=? AND (','||words||',') LIKE ? ORDER BY id", version, f"%,{word},%")]

    @lru_cache(maxsize=4)
    def change_counts(self, version: int) -> dict[str, int]:
        out = {}
        for words, missing in self._q("SELECT words,missing FROM keydiff WHERE version=?", version):
            if missing:
                out[""] = out.get("", 0) + 1
            for w in words.split(","):
                if w:
                    out[w] = out.get(w, 0) + 1
        return out

    # ------------------------------------------------------------------ Webster's 1828

    def webster_word(self, raw: str) -> str | None:
        """The headword for a word as the KJV prints it (abaseth -> abase)."""
        w = re.sub(r"[^a-z-]", "", raw.lower())
        if not w:
            return None
        tries = [w] + [r[0] for r in self._q("SELECT root FROM webster_form WHERE form=?", w)]
        for suffix, new in (("eth", ""), ("eth", "e"), ("est", ""), ("est", "e"), ("ed", ""), ("ed", "e"), ("ies", "y"),
                            ("es", ""), ("s", ""), ("ing", ""), ("ing", "e")):
            if w.endswith(suffix) and len(w) > len(suffix) + 2:
                tries.append(w[: -len(suffix)] + new)
        for t in dict.fromkeys(tries):
            if self._q("SELECT 1 FROM webster WHERE word=? LIMIT 1", t):
                return t
        return None

    def webster(self, word: str) -> list[Sense]:
        return [Sense(*r) for r in self._q("SELECT word,pos,etym,sense,def FROM webster WHERE word=? ORDER BY id", word.lower())]

    def webster_search(self, raw: str, limit=300) -> list[tuple[str, str]]:
        """Headwords starting with the text, or headwords whose definitions contain it."""
        q = raw.strip().lower()
        if not q:
            return []
        if " " not in q:
            heads = self._q("SELECT word,def FROM webster WHERE word>=? AND word<? AND sense=1 ORDER BY word LIMIT ?", q, q + "\uffff", limit)
            if heads:
                return heads
        match = fts_query(q)
        if not match:
            return []
        rows = self._q("SELECT w.word,w.def FROM webster_fts f JOIN webster w ON w.id=f.docid WHERE webster_fts MATCH ? LIMIT ?", match, limit)
        return list({w: (w, d) for w, d in reversed(rows)}.values())[::-1]

    # ------------------------------------------------------------------ Places, journeys, timeline

    _PLACE = "p.id,p.name,p.lat,p.lon,p.region,p.description"

    @property
    @lru_cache(maxsize=1)
    def places(self) -> list[Place]:
        return [Place(*r) for r in self._q(f"SELECT {self._PLACE} FROM places p ORDER BY p.name")]

    def place(self, place_id: int) -> Place | None:
        return next((p for p in self.places if p.id == place_id), None)

    def places_for(self, book: int, chapter: int, verse: int = 0) -> list[Place]:
        extra, args = (" AND r.verse=?", (verse,)) if verse else ("", ())
        return [Place(*r) for r in self._q(
            f"SELECT {self._PLACE} FROM place_refs r JOIN places p ON p.id=r.place WHERE r.book=? AND r.chapter=?{extra} "
            "GROUP BY p.id ORDER BY p.name", book, chapter, *args)]

    def verses_with_places(self, book: int, chapter: int) -> set[int]:
        return {r[0] for r in self._q("SELECT DISTINCT verse FROM place_refs WHERE book=? AND chapter=?", book, chapter)}

    def place_verses(self, place_id: int, limit=400) -> list[int]:
        return [vid(*r) for r in self._q("SELECT book,chapter,verse FROM place_refs WHERE place=? ORDER BY book,chapter,verse LIMIT ?", place_id, limit)]

    @property
    @lru_cache(maxsize=1)
    def timeline(self) -> list[TimelineItem]:
        return [TimelineItem(*r) for r in self._q(
            "SELECT id,kind,title,start,end,verse,place,note,tag,w_start,w_end FROM tl_item ORDER BY start,id")]

    def timeline_for_chapter(self, book: int, chapter: int) -> list[TimelineItem]:
        lo = vid(book, chapter, 0)
        ids = {r[0] for r in self._q("SELECT DISTINCT item FROM tl_verse WHERE verse BETWEEN ? AND ?", lo, lo + 999)}
        return [t for t in self.timeline if t.id in ids]

    @property
    @lru_cache(maxsize=1)
    def journeys(self) -> list[Journey]:
        return [Journey(*r) for r in self._q("SELECT id,name,about,color,start,end,verse FROM journey ORDER BY start,id")]

    def journey_stops(self, journey: int) -> list[Stop]:
        return [Stop(*r) for r in self._q("SELECT seq,name,lat,lon,verse,place,note FROM journey_stop WHERE journey=? ORDER BY seq", journey)]

    def journeys_for_chapter(self, book: int, chapter: int) -> list[Journey]:
        lo = vid(book, chapter, 0)
        ids = {r[0] for r in self._q("SELECT DISTINCT journey FROM journey_stop WHERE verse BETWEEN ? AND ?", lo, lo + 999)}
        return [j for j in self.journeys if j.id in ids]

    # ------------------------------------------------------------------ For the study assistant

    def relevant_verses(self, question: str, limit=8) -> list[Verse]:
        """KJV verses ranked for a free-text question; rare words count more."""
        words = list(dict.fromkeys(w for w in re.findall(r"[a-z]+", question.lower()) if len(w) > 2 and w not in _STOP))
        if not words:
            return []
        weights = {w: math.log(31102 / (n + 1)) for w, n in self._q(
            f"SELECT word,verses FROM vocab WHERE word IN ({','.join('?' * len(words))})", *words)}
        useful = sorted((w for w in words if weights.get(w, 0) > 1), key=lambda w: -weights[w])[:6]
        if not useful:
            return []
        rows = self._q("SELECT v.id,v.text FROM verses_fts f JOIN verses v ON v.id=f.docid WHERE verses_fts MATCH ? LIMIT 600", " OR ".join(useful))

        def score(row):
            present = set(re.findall(r"[a-z]+", row[1].lower()))
            return -sum(weights[w] for w in useful if w in present)

        return sorted((Verse(*r) for r in sorted(rows, key=score)[:limit]), key=lambda v: v.id)

    def places_named(self, text: str) -> list[Place]:
        lower = text.lower()
        hits = [p for p in self.places if len(p.name) > 2 and re.search(rf"\b{re.escape(p.name.lower())}\b", lower)]
        return sorted(hits, key=lambda p: -len(p.name))[:4]

    @property
    def attribution(self) -> str:
        return next(iter(self._q("SELECT value FROM meta WHERE key='attribution'")), ("",))[0]
