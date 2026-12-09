#!/usr/bin/env python3
"""Builds app/src/main/assets/bible.dat (a gzipped SQLite file) from open data.

The asset must not end in .gz: the Android build silently un-gzips and renames such assets.

Sources (download first, see tools/README.md):
  --kjv   scrollmapper bible_databases formats/json/KJV.json (public domain)
  --step  a clone of github.com/STEPBible/STEPBible-Data (CC BY 4.0, Tyndale House / STEPBible.org)
"""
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
    db.executemany("INSERT INTO meta VALUES(?,?)", [
        ("schema_version", "1"),
        ("attribution", "KJV text: public domain. Hebrew/Greek, lexicon and places: STEPBible.org "
                        "(Tyndale House Cambridge), CC BY 4.0, https://github.com/STEPBible/STEPBible-Data"),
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
