#!/usr/bin/env python3
"""Builds app/src/main/assets/bible.dat (a gzipped SQLite file) from open data.

The asset must not end in .gz: the Android build silently un-gzips and renames such assets.

Sources (download first, see tools/README.md):
  --kjv   scrollmapper bible_databases formats/json/KJV.json (public domain)
  --step  a clone of github.com/STEPBible/STEPBible-Data (CC BY 4.0, Tyndale House / STEPBible.org)
  --kjv-tags  folder of github.com/kaiserlik/kjv book files (KJV with Strong's tags and italics);
              the tags are aligned onto the --kjv text, which stays the displayed text
  --xrefs  scrollmapper sources/extras/cross_references.txt (openbible.info, CC BY)
"""
import difflib
import argparse, glob, gzip, json, os, re, shutil, sqlite3

BOOKS = [  # (step code, display name, short name)
    ("Gen", "Genesis", "Gen"), ("Exo", "Exodus", "Exod"), ("Lev", "Leviticus", "Lev"),
    ("Num", "Numbers", "Num"), ("Deu", "Deuteronomy", "Deut"), ("Jos", "Joshua", "Josh"),
    ("Jdg", "Judges", "Judg"), ("Rut", "Ruth", "Ruth"), ("1Sa", "1 Samuel", "1 Sam"),
    ("2Sa", "2 Samuel", "2 Sam"), ("1Ki", "1 Kings", "1 Kgs"), ("2Ki", "2 Kings", "2 Kgs"),
    ("1Ch", "1 Chronicles", "1 Chr"), ("2Ch", "2 Chronicles", "2 Chr"), ("Ezr", "Ezra", "Ezra"),
    ("Neh", "Nehemiah", "Neh"), ("Est", "Esther", "Esth"), ("Job", "Job", "Job"),
    ("Psa", "Psalms", "Ps"), ("Pro", "Proverbs", "Prov"), ("Ecc", "Ecclesiastes", "Eccl"),
    ("Sng", "Song of Solomon", "Song"), ("Isa", "Isaiah", "Isa"), ("Jer", "Jeremiah", "Jer"),
    ("Lam", "Lamentations", "Lam"), ("Ezk", "Ezekiel", "Ezek"), ("Dan", "Daniel", "Dan"),
    ("Hos", "Hosea", "Hos"), ("Jol", "Joel", "Joel"), ("Amo", "Amos", "Amos"),
    ("Oba", "Obadiah", "Obad"), ("Jon", "Jonah", "Jonah"), ("Mic", "Micah", "Mic"),
    ("Nam", "Nahum", "Nah"), ("Hab", "Habakkuk", "Hab"), ("Zep", "Zephaniah", "Zeph"),
    ("Hag", "Haggai", "Hag"), ("Zec", "Zechariah", "Zech"), ("Mal", "Malachi", "Mal"),
    ("Mat", "Matthew", "Matt"), ("Mrk", "Mark", "Mark"), ("Luk", "Luke", "Luke"),
    ("Jhn", "John", "John"), ("Act", "Acts", "Acts"), ("Rom", "Romans", "Rom"),
    ("1Co", "1 Corinthians", "1 Cor"), ("2Co", "2 Corinthians", "2 Cor"), ("Gal", "Galatians", "Gal"),
    ("Eph", "Ephesians", "Eph"), ("Php", "Philippians", "Phil"), ("Col", "Colossians", "Col"),
    ("1Th", "1 Thessalonians", "1 Thess"), ("2Th", "2 Thessalonians", "2 Thess"),
    ("1Ti", "1 Timothy", "1 Tim"), ("2Ti", "2 Timothy", "2 Tim"), ("Tit", "Titus", "Titus"),
    ("Phm", "Philemon", "Phlm"), ("Heb", "Hebrews", "Heb"), ("Jas", "James", "Jas"),
    ("1Pe", "1 Peter", "1 Pet"), ("2Pe", "2 Peter", "2 Pet"), ("1Jn", "1 John", "1 John"),
    ("2Jn", "2 John", "2 John"), ("3Jn", "3 John", "3 John"), ("Jud", "Jude", "Jude"),
    ("Rev", "Revelation", "Rev"),
]
BOOK_ID = {code: i + 1 for i, (code, _, _) in enumerate(BOOKS)}
REF = re.compile(r"^([1-3A-Z][A-Za-z0-9]{2})\.(\d+)\.(\d+)[^#\t]*#(\d+)=([^\t]+)")

SCHEMA = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT);
CREATE TABLE books(id INTEGER PRIMARY KEY, name TEXT NOT NULL, short_name TEXT NOT NULL,
  testament INTEGER NOT NULL, chapters INTEGER NOT NULL);
CREATE TABLE verses(id INTEGER PRIMARY KEY, book INTEGER NOT NULL, chapter INTEGER NOT NULL,
  verse INTEGER NOT NULL, text TEXT NOT NULL);
CREATE UNIQUE INDEX verses_ref ON verses(book, chapter, verse);
CREATE TABLE words(book INTEGER NOT NULL, chapter INTEGER NOT NULL, verse INTEGER NOT NULL,
  pos INTEGER NOT NULL, original TEXT NOT NULL, translit TEXT NOT NULL, gloss TEXT NOT NULL,
  strong TEXT NOT NULL, morph TEXT NOT NULL);
CREATE INDEX words_ref ON words(book, chapter, verse, pos);
CREATE TABLE lexicon(strong TEXT PRIMARY KEY, lemma TEXT NOT NULL, translit TEXT NOT NULL,
  morph TEXT NOT NULL, gloss TEXT NOT NULL, definition TEXT NOT NULL);
CREATE TABLE places(id INTEGER PRIMARY KEY, name TEXT NOT NULL, lat REAL NOT NULL,
  lon REAL NOT NULL, region TEXT NOT NULL, description TEXT NOT NULL);
CREATE TABLE place_refs(place INTEGER NOT NULL, book INTEGER NOT NULL, chapter INTEGER NOT NULL,
  verse INTEGER NOT NULL);
CREATE INDEX place_refs_ref ON place_refs(book, chapter, verse);
CREATE INDEX place_refs_place ON place_refs(place);
CREATE VIRTUAL TABLE verses_fts USING fts4(content="verses", text);
CREATE TABLE markup(id INTEGER PRIMARY KEY, tokens TEXT NOT NULL);
CREATE TABLE kjv_strongs(strong TEXT NOT NULL, verse_id INTEGER NOT NULL, english TEXT NOT NULL);
CREATE INDEX kjv_strongs_strong ON kjv_strongs(strong, verse_id);
CREATE TABLE vocab(word TEXT PRIMARY KEY, count INTEGER NOT NULL, verses INTEGER NOT NULL);
CREATE TABLE xrefs(from_id INTEGER NOT NULL, to_start INTEGER NOT NULL, to_end INTEGER NOT NULL, votes INTEGER NOT NULL);
CREATE INDEX xrefs_from ON xrefs(from_id, votes);
CREATE TABLE webster(id INTEGER PRIMARY KEY, word TEXT NOT NULL, pos TEXT NOT NULL, etym TEXT NOT NULL, sense INTEGER NOT NULL, def TEXT NOT NULL);
CREATE INDEX webster_word ON webster(word);
CREATE TABLE webster_form(form TEXT PRIMARY KEY, root TEXT NOT NULL) WITHOUT ROWID;
CREATE VIRTUAL TABLE webster_fts USING fts4(content="webster", def);
CREATE TABLE versions(id INTEGER PRIMARY KEY, code TEXT NOT NULL, name TEXT NOT NULL, about TEXT NOT NULL);
CREATE TABLE alt(version INTEGER NOT NULL, id INTEGER NOT NULL, text TEXT NOT NULL, PRIMARY KEY(version, id)) WITHOUT ROWID;
CREATE TABLE keydiff(version INTEGER NOT NULL, id INTEGER NOT NULL, words TEXT NOT NULL, missing INTEGER NOT NULL);
CREATE INDEX keydiff_v ON keydiff(version, id);
"""


def load_kjv(db, path):
    data = json.load(open(path, encoding="utf-8"))["books"]
    assert len(data) == 66
    for i, b in enumerate(data):
        bid = i + 1
        db.execute("INSERT INTO books VALUES(?,?,?,?,?)",
                   (bid, BOOKS[i][1], BOOKS[i][2], 0 if bid <= 39 else 1, len(b["chapters"])))
        for c in b["chapters"]:
            for v in c["verses"]:
                db.execute("INSERT INTO verses(id,book,chapter,verse,text) VALUES(?,?,?,?,?)",
                           (bid * 1000000 + c["chapter"] * 1000 + v["verse"], bid, c["chapter"],
                            v["verse"], v["text"].strip()))
    db.execute("INSERT INTO verses_fts(verses_fts) VALUES('rebuild')")


OSIS = ["Gen", "Exod", "Lev", "Num", "Deut", "Josh", "Judg", "Ruth", "1Sam", "2Sam", "1Kgs", "2Kgs",
        "1Chr", "2Chr", "Ezra", "Neh", "Esth", "Job", "Ps", "Prov", "Eccl", "Song", "Isa", "Jer", "Lam",
        "Ezek", "Dan", "Hos", "Joel", "Amos", "Obad", "Jonah", "Mic", "Nah", "Hab", "Zeph", "Hag", "Zech",
        "Mal", "Matt", "Mark", "Luke", "John", "Acts", "Rom", "1Cor", "2Cor", "Gal", "Eph", "Phil", "Col",
        "1Thess", "2Thess", "1Tim", "2Tim", "Titus", "Phlm", "Heb", "Jas", "1Pet", "2Pet", "1John", "2John",
        "3John", "Jude", "Rev"]
OSIS_ID = {b: i + 1 for i, b in enumerate(OSIS)}
TAG_SEP, ITALIC, RED = "\u001f", "\u001e", "\u001d"


def strong_key(s):
    """H430 -> H0430, G26 -> G0026 (the lexicon's base keys)."""
    return s[0] + s[1:].zfill(4)


def red_words(path):
    """Words of Jesus per verse from an OSIS KJV marked with <q who="Jesus">: {verse_id: [(word, red)]}."""
    src = open(path, encoding="utf-8").read()
    src = src[src.index("<osisText"):]
    out, vid, red, skip = {}, None, False, 0
    for m in re.finditer(r"<(/?)([a-zA-Z]+)([^>]*?)(/?)>|([^<]+)", src):
        if m.group(5) is not None:
            if vid and not skip:
                out.setdefault(vid, []).extend((w, red) for w in m.group(5).split())
            continue
        close, tag, attrs, empty = m.group(1), m.group(2), m.group(3), m.group(4)
        if tag == "title" and not empty:
            skip += -1 if close else 1
        elif tag == "verse":
            o = re.search(r'osisID="([^".]+)\.(\d+)\.(\d+)"', attrs)
            if o and o.group(1) in OSIS_ID:
                vid = OSIS_ID[o.group(1)] * 1000000 + int(o.group(2)) * 1000 + int(o.group(3))
            elif "eID" in attrs:
                vid = None
        elif tag == "q":
            if 'who="Jesus"' in attrs:
                red = True
            elif "eID" in attrs:
                red = False
    return {k: v for k, v in out.items() if any(r for _, r in v)}


def load_tags(db, folder, redletter=None):
    """Aligns kaiserlik's Strong's tags and italics onto the canonical KJV words."""
    rx = re.compile(r'"([1-3]?[A-Za-z]{2,3})\|(\d+)\|(\d+)"\s*:\s*\{\s*"en"\s*:\s*"((?:[^"\\]|\\.)*)"')
    order = [list(b.values())[0] for b in json.load(open(os.path.join(folder, "books.json")))["books"]]
    tagged = {}
    for f in glob.glob(os.path.join(folder, "*.json")):
        for m in rx.finditer(open(f, encoding="utf-8").read()):
            tagged[(m.group(1), int(m.group(2)), int(m.group(3)))] = json.loads('"' + m.group(4) + '"')

    def ktoks(t):
        t = re.sub(r"\[\[.*?\]\]", "", t)
        out, ital = [], False
        for part in re.split(r"(<em>|</em>|\s+)", t):
            if part == "<em>":
                ital = True
            elif part == "</em>":
                ital = False
            elif part and not part.isspace():
                tags = re.findall(r"\[([HG]\d+)\]", part)
                w = re.sub(r"\[[HG]\d+\]", "", part)
                if not w:
                    if out:
                        out[-1][1].extend(tags)
                else:
                    out.append([w, tags, ital])
        return out

    norm = lambda w: re.sub(r"[^a-z0-9]", "", w.lower())
    reds = red_words(redletter) if redletter else {}
    nred = 0
    rows, srows = [], []
    for vid, book, ch, vs, text in db.execute("SELECT id,book,chapter,verse,text FROM verses ORDER BY id").fetchall():
        kt = ktoks(tagged.get((order[book - 1], ch, vs), ""))
        words = text.split()
        sm = difflib.SequenceMatcher(None, [norm(x[0]) for x in kt], [norm(w) for w in words], autojunk=False)
        info = [([], False)] * len(words)
        for blk in sm.get_matching_blocks():
            for i in range(blk.size):
                k = kt[blk.a + i]
                info[blk.b + i] = (k[1], k[2])
        redset = set()
        if vid in reds:
            rv = reds[vid]
            rm = difflib.SequenceMatcher(None, [norm(w) for w, _ in rv], [norm(w) for w in words], autojunk=False)
            for blk in rm.get_matching_blocks():
                for i in range(blk.size):
                    if rv[blk.a + i][1]:
                        redset.add(blk.b + i)
            # Fill one-word gaps (spelling differences) between red words.
            for i in range(1, len(words) - 1):
                if i - 1 in redset and i + 1 in redset:
                    redset.add(i)
            nred += len(redset)
        toks = []
        for wi, (w, (tags, ital)) in enumerate(zip(words, info)):
            if w.startswith("[") or w.endswith("]"):
                ital = True
                w = w.strip("[]")
            keys = [strong_key(t) for t in tags]
            toks.append((RED if wi in redset else "") + (ITALIC if ital else "") + w + (TAG_SEP + ",".join(keys) if keys else ""))
            clean = re.sub(r"[^A-Za-z'-]", "", w).strip("'-")
            for k in keys:
                srows.append((k, vid, clean))
        rows.append((vid, " ".join(toks)))
    db.executemany("INSERT INTO markup VALUES(?,?)", rows)
    db.executemany("INSERT INTO kjv_strongs VALUES(?,?,?)", srows)
    # Displayed text drops the [brackets] the source uses for one italic word.
    db.execute("UPDATE verses SET text=replace(replace(text,'[',''),']','') WHERE text LIKE '%[%'")
    db.execute("INSERT INTO verses_fts(verses_fts) VALUES('rebuild')")
    print(f"red-letter words={nred} verses={len(reds)}")
    return len(srows)


def load_vocab(db):
    counts, verses = {}, {}
    for (text,) in db.execute("SELECT text FROM verses"):
        seen = set()
        for w in re.findall(r"[A-Za-z]+(?:'[A-Za-z]+)?", text):
            w = w.lower()
            counts[w] = counts.get(w, 0) + 1
            if w not in seen:
                seen.add(w)
                verses[w] = verses.get(w, 0) + 1
    db.executemany("INSERT INTO vocab VALUES(?,?,?)", [(w, c, verses[w]) for w, c in counts.items()])
    return len(counts)


VERSIONS = [
    (1, "BSB", "Berean Standard Bible",
     "2023. Translated from the modern critical Greek text (Nestle-Aland / UBS), the same text family behind the NIV, ESV, "
     "NASB and CSB. Public domain."),
    (2, "ASV", "American Standard Version",
     "1901. The American edition of the Revised Version of 1881, the first English Bible built on the Westcott and Hort "
     "Greek text. Public domain."),
]
KEY_WORDS = ["god", "lord", "jesus", "christ", "blood", "son", "father", "spirit", "begotten", "firstborn",
             "virgin", "hell", "cross", "repent", "faith", "lucifer", "sin", "sins", "saved"]


def key_counts(text, version):
    words = re.findall(r"[a-z]+", text.lower().replace("-", ""))
    out = {}
    for w in words:
        if w == "ghost":
            w = "spirit"
        if "blood" in w or w == "bleeding":
            w = "blood"
        if w == "jehovah" and version == "ASV":
            w = "lord"
        if w in KEY_WORDS:
            out[w] = out.get(w, 0) + 1
    return out


def load_versions(db, folder):
    kjv = dict(db.execute("SELECT id, text FROM verses").fetchall())
    rows, diffs = [], []
    for vid, code, name, about in VERSIONS:
        db.execute("INSERT INTO versions VALUES(?,?,?,?)", (vid, code, name, about))
        data = json.load(open(os.path.join(folder, code + ".json"), encoding="utf-8"))["books"]
        seen = set()
        for i, b in enumerate(data):
            for c in b["chapters"]:
                for v in c["verses"]:
                    id_ = (i + 1) * 1000000 + c["chapter"] * 1000 + v["verse"]
                    t = re.sub(r"\s+", " ", v["text"]).strip()
                    seen.add(id_)
                    rows.append((vid, id_, t))
                    if id_ in kjv:
                        if not t:
                            diffs.append((vid, id_, "", 1))
                            continue
                        a, o = key_counts(kjv[id_], "KJV"), key_counts(t, code)
                        # Only words the other version has nowhere in the verse, so rewording or fewer repeats don't count.
                        lost = [w for w in KEY_WORDS if a.get(w, 0) > 0 and o.get(w, 0) == 0]
                        if lost:
                            diffs.append((vid, id_, ",".join(lost), 0))
        for id_ in kjv:
            if id_ not in seen:
                diffs.append((vid, id_, "", 1))
    db.executemany("INSERT OR REPLACE INTO alt VALUES(?,?,?)", rows)
    db.executemany("INSERT INTO keydiff VALUES(?,?,?,?)", diffs)
    return len(rows), len(diffs)


def load_webster(db, path):
    """Webster's 1828 dictionary (public domain), from kayson-argyle/websters_1828's parsed database."""
    src = sqlite3.connect(path)
    rows, word, pos, etym, n = [], None, "", "", 0
    for _id, head, p, _langs, e, _notes, d in src.execute(
            "SELECT id, headword, part_of_speech, languages, etymology, notes, definition FROM dictionary ORDER BY id"):
        head = (head or "").strip().lower()
        d = re.sub(r"\s+", " ", (d or "")).strip()
        if not head or not d:
            continue
        if head != word:
            word, pos, etym, n = head, p or "", e or "", 0
        elif p:
            pos = p
        n += 1
        rows.append((len(rows) + 1, word, pos, etym if n == 1 else "", n, d))
    db.executemany("INSERT INTO webster VALUES(?,?,?,?,?,?)", rows)
    db.executemany("INSERT OR IGNORE INTO webster_form VALUES(?,?)",
                   [(f.lower(), r.lower()) for f, r in src.execute("SELECT form, root FROM lemmas")])
    db.execute("INSERT INTO webster_fts(webster_fts) VALUES('rebuild')")
    return len(rows), len({r[1] for r in rows})


def load_xrefs(db, path):
    def ref(r):
        m = re.match(r"^([1-3]?[A-Za-z]+)\.(\d+)\.(\d+)$", r)
        if not m or m.group(1) not in OSIS_ID:
            return None
        return OSIS_ID[m.group(1)] * 1000000 + int(m.group(2)) * 1000 + int(m.group(3))

    rows = []
    for line in open(path, encoding="utf-8"):
        c = line.rstrip("\n").split("\t")
        if len(c) < 3 or not c[2].lstrip("-").isdigit() or int(c[2]) < 1:
            continue
        a = ref(c[0])
        parts = c[1].split("-")
        b = ref(parts[0])
        e = ref(parts[-1]) if len(parts) > 1 else b
        if a and b and e:
            rows.append((a, b, e, int(c[2])))
    db.executemany("INSERT INTO xrefs VALUES(?,?,?,?)", rows)
    return len(rows)


def main_strong(field):
    m = re.search(r"\{([HG]\d+[A-Za-z]?)\}", field)
    if m:
        return m.group(1)
    for s in re.findall(r"[HG]\d+[A-Za-z]?", field):
        if not re.match(r"H90\d\d", s):
            return s
    m = re.search(r"[HG]\d+[A-Za-z]?", field)
    return m.group(0) if m else ""


def load_words(db, step):
    counters = {}
    rows = []
    folder = os.path.join(step, "Translators Amalgamated OT+NT")
    for path in sorted(glob.glob(os.path.join(folder, "TAHOT*.txt"))):
        for line in open(path, encoding="utf-8"):
            m = REF.match(line)
            if not m:
                continue
            code, ch, vs, _, typ = m.groups()
            if typ[0] not in "LQ":  # Leningrad text and Qere readings
                continue
            c = line.rstrip("\n").split("\t")
            if len(c) < 6:
                continue
            key = (BOOK_ID[code], int(ch), max(1, int(vs)))
            counters[key] = counters.get(key, 0) + 1
            heb = c[1].replace("/", "").replace("\\", "").strip()
            rows.append((*key, counters[key], heb, c[2].replace("/", "").strip(),
                         c[3].replace("/ ", " ").replace("/", " ").strip(), main_strong(c[4]),
                         c[5].strip()))
    for path in sorted(glob.glob(os.path.join(folder, "TAGNT*.txt"))):
        for line in open(path, encoding="utf-8"):
            m = REF.match(line)
            if not m:
                continue
            code, ch, vs, _, typ = m.groups()
            c = line.rstrip("\n").split("\t")
            if len(c) < 6 or "TR" not in c[5]:  # Textus Receptus, the KJV's Greek base
                continue
            key = (BOOK_ID[code], int(ch), int(vs))
            counters[key] = counters.get(key, 0) + 1
            gm = re.match(r"(.*?)\s*\((.*)\)\s*$", c[1])
            greek, tr = (gm.group(1), gm.group(2)) if gm else (c[1].strip(), "")
            strong, _, morph = c[3].partition("=")
            rows.append((*key, counters[key], greek.strip(), tr.strip(), c[2].strip(),
                         strong.strip(), morph.strip()))
    rows.sort(key=lambda r: (r[0], r[1], r[2], r[3]))
    db.executemany("INSERT INTO words VALUES(?,?,?,?,?,?,?,?,?)", rows)
    return len(rows)


def clean_html(s):
    s = re.sub(r"<ref='[^']*'>([^<]*)</ref>", r"\1", s)
    s = re.sub(r"<br\s*/?>", "\n", s, flags=re.I)
    s = re.sub(r"</?(b|i|strong|em)>", lambda m: m.group(0).lower(), s)
    s = re.sub(r"<(?!/?(b|i)>)[^>]+>", "", s)
    return re.sub(r"\n\s*\n+", "\n", s).strip()


def load_lexicon(db, step):
    n = 0
    for path in glob.glob(os.path.join(step, "Lexicons", "TBES*.txt")):
        for line in open(path, encoding="utf-8"):
            c = line.rstrip("\n").split("\t")
            if len(c) < 8 or not re.match(r"^[HG]\d", c[0]):
                continue
            dstrong = c[1].split("=")[0].strip()
            db.execute("INSERT OR IGNORE INTO lexicon VALUES(?,?,?,?,?,?)",
                       (dstrong, c[3].strip(), c[4].strip(), c[5].strip(), c[6].strip(),
                        clean_html(c[7])))
            db.execute("INSERT OR IGNORE INTO lexicon VALUES(?,?,?,?,?,?)",
                       (c[0].strip(), c[3].strip(), c[4].strip(), c[5].strip(), c[6].strip(),
                        clean_html(c[7])))
            n += 1
    # Make every plain Strong's number (H1121) resolvable, using its first extended entry.
    db.execute("INSERT OR IGNORE INTO lexicon SELECT substr(strong,1,5),lemma,translit,morph,gloss,definition "
               "FROM lexicon WHERE length(strong)>5 ORDER BY strong")
    return n


def parse_refs(s):
    out, book, ch = [], None, None
    for tok in re.split(r"[;,]\s*", s):
        tok = tok.strip().split("-")[0].strip()
        if not tok:
            continue
        m = re.match(r"^([1-3A-Z][A-Za-z0-9]{2})\.(\d+)\.(\d+)", tok)
        if m:
            book, ch, v = m.group(1), int(m.group(2)), int(m.group(3))
        elif book and re.match(r"^\d+\.\d+$", tok):
            ch, v = map(int, tok.split("."))
        elif book and ch and re.match(r"^\d+$", tok):
            v = int(tok)
        else:
            continue
        if book in BOOK_ID:
            out.append((BOOK_ID[book], ch, max(1, v)))
    return out


def load_places(db, step):
    path = glob.glob(os.path.join(step, "Proper Nouns", "TIPNR*.txt"))[0]
    lines = open(path, encoding="utf-8").read().split("\n")
    pid = 0
    i = 0
    while i < len(lines):
        if re.match(r"^\$=+\s*PLACE", lines[i]) and i + 1 < len(lines):
            head = lines[i + 1].split("\t")
            j, refs, brief, short = i + 2, "", "", ""
            while j < len(lines) and not lines[j].startswith("$"):
                l = lines[j]
                if l.startswith("– Total"):
                    t = l.split("\t")
                    refs = t[4] if len(t) > 4 else ""
                elif l.startswith("@Brief="):
                    brief = l[7:].strip()
                elif l.startswith("@Short="):
                    short = l[7:].split("\t")[0].strip()
                j += 1
            m = re.search(r"@(-?\d+\.\d+),(-?\d+\.\d+)", head[4] if len(head) > 4 else "")
            if m and head[0]:
                pid += 1
                name = head[0].split("@")[0]
                region = head[6].strip() if len(head) > 6 and head[6].strip() != ">" else ""
                db.execute("INSERT INTO places VALUES(?,?,?,?,?,?)",
                           (pid, name, float(m.group(1)), float(m.group(2)), region,
                            short or brief))
                seen = set()
                for r in parse_refs(refs):
                    if r not in seen:
                        seen.add(r)
                        db.execute("INSERT INTO place_refs VALUES(?,?,?,?)", (pid, *r))
            i = j
        else:
            i += 1
    return pid


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--kjv", required=True)
    ap.add_argument("--step", required=True)
    ap.add_argument("--kjv-tags", required=True)
    ap.add_argument("--xrefs", required=True)
    ap.add_argument("--versions", required=True, help="folder with BSB.json and ASV.json (scrollmapper format)")
    ap.add_argument("--webster", required=True, help="kayson-argyle/websters_1828 dictionary.db")
    ap.add_argument("--redletter", help="OSIS KJV with <q who=\"Jesus\"> markup")
    ap.add_argument("--theographic", required=True, help="theographic-bible-metadata json folder (events, places, verses)")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    tmp = a.out + ".tmp.db"
    if os.path.exists(tmp):
        os.remove(tmp)
    db = sqlite3.connect(tmp)
    db.executescript(SCHEMA)
    load_kjv(db, a.kjv)
    nw = load_words(db, a.step)
    nl = load_lexicon(db, a.step)
    np_ = load_places(db, a.step)
    for pid, desc in db.execute("SELECT id, description FROM places").fetchall():
        clean = re.sub(r"<ref[^>]*>(.*?)</ref>", r"\1", desc)
        clean = re.sub(r"</?[a-zA-Z][^>]*>?", "", clean)
        clean = re.sub(r"\s+", " ", clean).strip()
        if clean != desc:
            db.execute("UPDATE places SET description=? WHERE id=?", (clean, pid))
    import timeline
    print("timeline (items, events, journeys, stops):", timeline.load_timeline(db, a.theographic, BOOK_ID))
    nt = load_tags(db, a.kjv_tags, a.redletter)
    nv = load_vocab(db)
    nx = load_xrefs(db, a.xrefs)
    print("versions (rows, key differences):", load_versions(db, a.versions))
    print("webster 1828 (senses, words):", load_webster(db, a.webster))
    print(f"kjv strongs tags={nt} vocab={nv} xrefs={nx}")
    db.executemany("INSERT INTO meta VALUES(?,?)", [
        ("schema_version", "2"),
        ("attribution", "KJV text: public domain. Hebrew/Greek, lexicon and places: STEPBible.org "
                        "(Tyndale House Cambridge), CC BY 4.0, https://github.com/STEPBible/STEPBible-Data. "
                        "Cross references: OpenBible.info, CC BY. Berean Standard Bible and ASV: public domain. Webster's 1828 American Dictionary: public domain. Timeline events and dates: Theographic Bible Metadata (Robert Rouse), CC BY-SA 4.0. KJV Strong's tagging: public domain."),
    ])
    db.commit()
    db.execute("PRAGMA user_version=1")
    db.execute("VACUUM")
    db.close()
    with open(tmp, "rb") as f, gzip.open(a.out, "wb", compresslevel=9) as g:
        shutil.copyfileobj(f, g)
    print(f"words={nw} lexicon={nl} places={np_} db={os.path.getsize(tmp)>>20}MB gz={os.path.getsize(a.out)>>20}MB")
    os.remove(tmp)


if __name__ == "__main__":
    main()
