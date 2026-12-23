/** The Hebrew or Greek behind a verse, word by word. */
import { useEffect, useState } from "preact/hooks";
import { chapterIndexOf, chapters, lexicon, occurrences, refLabel, verse, verseCount, verseId, words, type Word } from "../data";
import { describe } from "../morph";
import { route } from "../router";
import { position, set, settings } from "../store";
import { Btn, Chip, Definition, Empty, go, IconButton, openVerse, Problem, RefChips, Sheet, Spinner, to, TopBar, useAsync } from "../ui";

export function Words() {
  const p = route.value.path.slice(1).map(Number), pos = position.peek();
  const b = p[0] || pos.book, c = p[1] || pos.chapter, v = Math.min(Math.max(1, p[2] || pos.verse), verseCount(b, c));
  const id = verseId(b, c, v), hebrew = b <= 39, s = settings.value;
  const [open, setOpen] = useState<Word | null>(null);
  const { data, error, retry } = useAsync(async () => ({ list: await words(b, c, v), verse: await verse(id) }), [id], true);
  const move = (by: 1 | -1) => {
    let next = 0;
    if (v + by >= 1 && v + by <= verseCount(b, c)) next = id + by;
    else {
      const r = chapters[chapterIndexOf(b, c) + by];
      if (r) next = verseId(r.book, r.chapter, by > 0 ? 1 : verseCount(r.book, r.chapter));
    }
    if (next) go(to.words(next), { replace: true });
  };
  useEffect(() => {
    const key = (e: KeyboardEvent) => { if ((e.target as Element).closest("input, dialog")) return; if (e.key === "ArrowRight") move(1); if (e.key === "ArrowLeft") move(-1); };
    addEventListener("keydown", key);
    return () => removeEventListener("keydown", key);
  });
  return (
    <div class="page words-page">
      <TopBar title={refLabel(b, c, v)} sub={hebrew ? "Hebrew · reads right to left" : "Greek · Textus Receptus"} actions={<IconButton icon="read" label="Open in reader" onClick={() => openVerse(id)} />} />
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : (
        <>
          <blockquote class="focus-verse"><p>{data.verse?.text}</p></blockquote>
          {!data.list.length && <Empty icon="translate">No original-language words are linked to this verse.</Empty>}
          <div class="interlinear" dir={hebrew ? "rtl" : "ltr"}>
            {data.list.map((w, i) => (
              <button type="button" class="word-tile tilt" dir="ltr" key={i} onClick={() => setOpen(w)}>
                <span class="original" lang={hebrew ? "he" : "grc"}>{w.original}</span>
                {s.showTranslit && w.translit && <i>{w.translit}</i>}
                <b>{w.gloss}</b><small>{w.strong || " "}</small>
              </button>
            ))}
          </div>
          <p class="muted small">Tap any word for its dictionary entry. Hebrew, Greek and glosses: STEPBible.org (Tyndale House), CC BY 4.0.</p>
        </>
      )}
      <div class="verse-nav">
        <IconButton icon="left" label="Previous verse" class="tonal" onClick={() => move(-1)} />
        <Chip on={s.showTranslit} onClick={() => set({ showTranslit: !s.showTranslit })}>Pronunciation</Chip>
        <IconButton icon="right" label="Next verse" class="tonal" onClick={() => move(1)} />
      </div>
      {open && <Sheet label={`Dictionary entry for ${open.original}`} onClose={() => setOpen(null)}><WordSheet w={open} hebrew={hebrew} /></Sheet>}
    </div>
  );
}
function WordSheet({ w, hebrew }: { w: Word; hebrew: boolean }) {
  const [more, setMore] = useState(false);
  const { data, error } = useAsync(async () => ({ e: await lexicon(w.strong), at: await occurrences(w.strong) }), [w]);
  if (error) return <Problem error={error} />;
  if (!data) return <Spinner />;
  const form = describe(w.morph);
  return (
    <>
      <span class="original xl" lang={hebrew ? "he" : "grc"}>{data.e?.lemma || w.original}</span>
      <p class="muted">{[data.e?.translit, w.strong].filter(Boolean).join(" · ")}</p>
      <div class="card here"><div><b>In this verse: “{w.gloss}”</b>{form && <small>{form}</small>}</div></div>
      {data.e?.definition && <><h3>{data.e.gloss}</h3><Definition html={data.e.definition} /></>}
      {data.at.length > 0 && <Btn kind="tonal" onClick={() => setMore(!more)}>{more ? "Hide other verses" : `Find every verse with this word`}</Btn>}
      {more && <><p class="muted small">{data.at.length >= 300 ? "First 300 verses" : `${data.at.length} verse${data.at.length === 1 ? "" : "s"}`}</p><RefChips ids={data.at.slice(0, 300)} /></>}
      {/^[HG]\d/.test(w.strong) && <Btn onClick={() => go(to.strongs(w.strong))}>Open in concordance</Btn>}
    </>
  );
}
