#!/usr/bin/env python3
"""Turns the app's Bible database into small JSON files and web fonts for the website.

    python3 web/tools/export_data.py            # writes web/public/data and web/public/fonts

The database (app/src/main/assets/bible.dat) stays the single source of truth, so a data
change in the Android app reaches the website on the next build.
"""
import argparse
import collections
import gzip
import hashlib
import json
import pathlib
import re
import shutil
import sqlite3
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
WEB = ROOT / "web"
FONTS = ROOT / "app/src/main/res/font"
# Latin with the accents and punctuation the app uses.
UNICODES = "U+0020-007E,U+00A0-017F,U+0218-021B,U+02B0-02FF,U+0300-036F,U+1E00-1EFF,U+2009-2030,U+2039-203A,U+20AC,U+2122,U+2190-2193,U+25A0,U+25AC,U+2726,U+270E"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db", default=ROOT / "app/src/main/assets/bible.dat", type=pathlib.Path)
    ap.add_argument("--out", default=WEB / "public", type=pathlib.Path)
    ap.add_argument("--no-fonts", action="store_true")
    args = ap.parse_args()
    data = args.out / "data"
    shutil.rmtree(data, ignore_errors=True)
    data.mkdir(parents=True)
    with tempfile.TemporaryDirectory() as tmp:
        db_file = pathlib.Path(tmp) / "bible.db"
        with gzip.open(args.db) as src, open(db_file, "wb") as dst:
            shutil.copyfileobj(src, dst)
        export(sqlite3.connect(db_file), data)
    if not args.no_fonts:
        fonts(args.out / "fonts")


def export(db, out):
    files = []

    def put(name, value):
        p = out / (name + ".json")
        p.parent.mkdir(parents=True, exist_ok=True)
        text = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
        p.write_text(text, encoding="utf-8")
        files.append((name, len(text.encode())))

    def q(sql, *a):
        return db.execute(sql, a)

    books = q("SELECT id,name,short_name,testament,chapters FROM books ORDER BY id").fetchall()
    counts = collections.defaultdict(list)
    for b, c, n in q("SELECT book,chapter,COUNT(*) FROM verses GROUP BY book,chapter ORDER BY book,chapter"):
        counts[b].append(n)
    ids = [r[0] for r in q("SELECT id FROM verses ORDER BY id")]
    # Verse numbers run 1..n in every chapter, which lets the site work out ids without storing them.
    assert ids == [b * 1000000 + (c + 1) * 1000 + v + 1 for b in sorted(counts) for c, n in enumerate(counts[b]) for v in range(n)]
    put("core", {
        "books": books,
        "counts": [counts[b[0]] for b in books],
        "versions": q("SELECT id,code,name,about FROM versions ORDER BY id").fetchall(),
        "attribution": q("SELECT value FROM meta WHERE key='attribution'").fetchone()[0],
    })
    put("text", [r[0] for r in q("SELECT text FROM verses ORDER BY id")])
    for b in books:
        lo, hi = b[0] * 1000000, (b[0] + 1) * 1000000
        chapters = [[] for _ in range(b[4])]
        for vid, tokens in q("SELECT id,tokens FROM markup WHERE id BETWEEN ? AND ? ORDER BY id", lo, hi):
            chapters[vid // 1000 % 1000 - 1].append(tokens)
        assert [len(c) for c in chapters] == counts[b[0]]
        put(f"read/{b[0]}", chapters)

        refs = {}
        for f, s, e, v in q("SELECT from_id,to_start,to_end,votes FROM xrefs WHERE from_id BETWEEN ? AND ? ORDER BY from_id,votes DESC,rowid", lo, hi):
            r = refs.setdefault(f, [])
            if len(r) < 600:
                r += [s, e, v]
        put(f"xrefs/{b[0]}", refs)

        for ver in (1, 2):
            put(f"alt/{ver}/{b[0]}", {i: t for i, t in q("SELECT id,text FROM alt WHERE version=? AND id BETWEEN ? AND ? ORDER BY id", ver, lo, hi)})

        words = collections.defaultdict(dict)
        for c, v, o, t, g, s, m in q(
            "SELECT chapter,verse,original,translit,gloss,strong,morph FROM words WHERE book=? ORDER BY chapter,verse,pos", b[0]):
            words[c].setdefault(v, []).append([o, t, g, s, m])
        for c in range(1, b[4] + 1):
            put(f"words/{b[0]}/{c}", words.get(c, {}))

    # Verses where a version leaves out key words, with that version's wording.
    diffs = []
    for ver, i, w, miss in q("SELECT version,id,words,missing FROM keydiff ORDER BY version,id"):
        t = q("SELECT text FROM alt WHERE version=? AND id=?", ver, i).fetchone()
        diffs.append([ver, i, w, miss, t[0] if t else ""])
    put("changes", diffs)

    # ---- lexicon and Strong's concordance, in groups of a hundred numbers
    put("lexicon", q("SELECT strong,lemma,translit,gloss FROM lexicon WHERE length(strong)=5 ORDER BY strong").fetchall())
    shard = collections.defaultdict(dict)
    for r in q("SELECT strong,lemma,translit,morph,gloss,definition FROM lexicon ORDER BY strong"):
        shard[r[0][:3]][r[0]] = r[1:]
    for k, v in shard.items():
        put(f"lex/{k}", v)

    shard = collections.defaultdict(dict)
    for s, v, e in q("SELECT strong,verse_id,english FROM kjv_strongs ORDER BY strong,verse_id,rowid"):
        d = shard[s[:3]].setdefault(s, {"w": [], "v": []})
        e = e.lower()
        if e not in d["w"]:
            d["w"].append(e)
        d["v"] += [v, d["w"].index(e)]
    for k, v in shard.items():
        put(f"strongs/{k}", v)

    shard = collections.defaultdict(dict)
    rows = collections.defaultdict(dict)
    for e, s, n in q("SELECT lower(english),strong,COUNT(*) n FROM kjv_strongs WHERE english<>'' GROUP BY 1,2 ORDER BY n DESC,strong"):
        rows[e][s] = n
    for e, m in rows.items():
        shard[e[0] if e[0].isalpha() and e[0].isascii() else "_"][e] = [x for p in list(m.items())[:30] for x in p]
    for k, v in shard.items():
        put(f"english/{k}", v)

    shard = collections.defaultdict(dict)
    for s, i in q("SELECT DISTINCT strong, book*1000000+chapter*1000+verse i FROM words WHERE strong<>'' ORDER BY strong,i"):
        r = shard[s[:3]].setdefault(s, [])
        if len(r) < 300:
            r.append(i)
    for k, v in shard.items():
        put(f"occurs/{re.sub('[^A-Za-z0-9]', '_', k)}", v)
    put("vocab", q("SELECT word,count,verses FROM vocab ORDER BY word").fetchall())

    # ---- places, journeys, timeline
    refs = collections.defaultdict(list)
    for p, i in q("SELECT DISTINCT place, book*1000000+chapter*1000+verse i FROM place_refs ORDER BY place,i"):
        refs[p].append(i)
    put("places", [list(r) + [refs[r[0]]] for r in q("SELECT id,name,round(lat,5),round(lon,5),region,description FROM places ORDER BY name")])
    stops = collections.defaultdict(list)
    for r in q("SELECT journey,seq,name,round(lat,5),round(lon,5),verse,place,note FROM journey_stop ORDER BY journey,seq"):
        stops[r[0]].append(r[1:])
    put("journeys", [list(r) + [stops[r[0]]] for r in q("SELECT id,name,about,color,start,end,verse FROM journey ORDER BY start,id")])
    runs = collections.defaultdict(list)
    for item, v in q("SELECT item,verse FROM tl_verse ORDER BY item,verse"):
        r = runs[item]
        if r and r[-2] + r[-1] == v:
            r[-1] += 1
        else:
            r += [v, 1]
    put("timeline", [list(r) + [runs[r[0]]] for r in q(
        "SELECT id,kind,title,start,end,verse,place,note,tag,w_start,w_end FROM tl_item ORDER BY start,id")])

    # ---- Webster's 1828: headwords, definitions by first letters, and a word index over the definitions
    heads, first = [], []
    shard = collections.defaultdict(dict)
    index = collections.defaultdict(list)
    n = 0
    for w, pos, etym, sense, d in q("SELECT word,pos,etym,sense,def FROM webster ORDER BY word,id"):
        if not heads or heads[-1] != w:
            heads.append(w)
            first.append(n)
        shard[key2(w)].setdefault(w, []).append([pos, etym, sense, d])
        for t in set(re.findall(r"[a-z0-9]+", d.lower())):
            index[t].append(n)
        n += 1
    put("webster/heads", {"words": heads, "first": first})
    for k, v in shard.items():
        put(f"webster/{k}", v)
    shard = collections.defaultdict(dict)
    for t, lst in index.items():
        if len(t) > 1:
            shard[key2(t)][t] = [b - a for a, b in zip([0] + lst, lst)]
    for k, v in shard.items():
        put(f"webster/index/{k}", v)
    put("webster/forms", dict(q("SELECT form,root FROM webster_form ORDER BY form")))

    # What the site needs to save everything for offline use, and a version that changes when any data does.
    digest = hashlib.sha256()
    for name, _ in sorted(files):
        digest.update((out / (name + ".json")).read_bytes())
    total = sum(s for _, s in files)
    (out / "manifest.json").write_text(json.dumps({"version": digest.hexdigest()[:12], "bytes": total, "files": [f for f, _ in files]}, separators=(",", ":")))
    print(f"{len(files)} files, {total / 1e6:.1f} MB; largest: " + ", ".join(f"{a} {b // 1000}K" for a, b in sorted(files, key=lambda x: -x[1])[:8]))


def key2(w):
    """Shard name for a word: its first two letters, with "_" for anything else."""
    return re.sub("[^a-z0-9]", "_", (w.lower() + "_")[:2])


def fonts(out):
    from fontTools import subset

    out.mkdir(parents=True, exist_ok=True)
    for ttf in sorted(FONTS.glob("*.ttf")):
        opts = subset.Options(flavor="woff2", layout_features=["*"], notdef_outline=True)
        font = subset.load_font(str(ttf), opts)
        s = subset.Subsetter(opts)
        s.populate(unicodes=subset.parse_unicodes(UNICODES.replace("U+", "")))
        s.subset(font)
        subset.save_font(font, str(out / (ttf.stem + ".woff2")), opts)
    print("fonts:", ", ".join(f"{p.name} {p.stat().st_size // 1024}K" for p in sorted(out.glob("*.woff2"))))


if __name__ == "__main__":
    main()
