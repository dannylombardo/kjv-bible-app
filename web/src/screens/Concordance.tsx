import { useEffect, useMemo, useState } from "preact/hooks";
import {
  baseStrong, book, bookOf, crossRefs, idLabel, lexicon, parseReference, rangeLabel, searchLexicon, shortStrong, strongsConcordance, strongsForWord,
  verse, verseId, verses, vocabulary, vocabWord, wordVerses, type Verse,
} from "../data";
import { Icon } from "../icons";
import { route } from "../router";
import {
  BookBars, Btn, Chip, Chips, cx, Definition, Emphasize, Empty, go, Growing, IconButton, openVerse, Problem, Renderings, SearchField, Spinner, StrongBadge,
  to, TopBar, useAsync, useDebounced, VerseCard,
} from "../ui";
import { Skyline } from "./Skyline";

function countBooks(ids: number[]): [number, number][] {
  const n = new Map<number, number>();
  for (const id of ids) n.set(bookOf(id), (n.get(bookOf(id)) ?? 0) + 1);
  return [...n].sort((a, b) => a[0] - b[0]);
}
/** Where a word is found: the 3D row of books, the busiest books, and chips to narrow the list. */
function Spread({ ids, filter, onFilter }: { ids: number[]; filter: number | null; onFilter: (b: number | null) => void }) {
  const [all, setAll] = useState(false);
  const counts = useMemo(() => countBooks(ids), [ids]);
  const top = useMemo(() => [...counts].sort((a, b) => b[1] - a[1]), [counts]);
  const toggle = (b: number) => onFilter(filter === b ? null : b);
  return (
    <>
      <h2 class="section">Where it's found</h2>
      <Skyline counts={counts} selected={filter} onPick={toggle} />
      <BookBars counts={all ? counts : top.slice(0, 6)} max={top[0]?.[1] ?? 1} />
      {counts.length > 6 && <Btn onClick={() => setAll(!all)}>{all ? "Show top books" : `Show all ${counts.length} books`}</Btn>}
      <Chips label="Show one book">
        <Chip on={filter === null} onClick={() => onFilter(null)}>All {ids.length}</Chip>
        {counts.map(([b, n]) => <Chip on={filter === b} onClick={() => toggle(b)}>{book(b)!.short} {n}</Chip>)}
      </Chips>
    </>
  );
}

export function Concordance() {
  const word = (route.value.query.get("word") ?? "").trim().toLowerCase();
  return word ? <WordDetail word={word} key={word} /> : <WordIndex />;
}
let lastWordQuery = "";
function WordIndex() {
  const [query, setQuery] = useState(lastWordQuery);
  useEffect(() => { lastWordQuery = query; }, [query]);
  const { data, error, retry } = useAsync(vocabulary, []);
  const q = query.trim().toLowerCase();
  const list = useMemo(() => {
    if (!data) return [];
    // Most used first until something is typed, then words starting that way before words containing it.
    if (!q) return [...data].sort((a, b) => b.count - a.count);
    return [...data.filter((v) => v.word.startsWith(q)), ...data.filter((v) => v.word.indexOf(q) > 0)];
  }, [data, q]);
  return (
    <div class="page">
      <TopBar title="Concordance" sub="12,491 words in the King James Bible" />
      <SearchField autofocus value={query} onChange={setQuery} placeholder="Find a word" onEnter={() => q && go(to.word(q))} />
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : !list.length ? <Empty icon="spell">No word in the King James Bible has “{query}” in it.</Empty> : (
        <div class="word-list"><Growing items={list} step={150} resetKey={q} render={(w) => (
          <button type="button" key={w.word} onClick={() => go(to.word(w.word))}><b>{w.word}</b><small>{w.count.toLocaleString()}× in {w.verses.toLocaleString()} verse{w.verses === 1 ? "" : "s"}</small></button>
        )} /></div>
      )}
    </div>
  );
}
function StrongTile({ strong, count }: { strong: string; count: number }) {
  const { data: e } = useAsync(() => lexicon(strong), [strong]);
  return (
    <button type="button" class="strong-tile tilt" onClick={() => go(to.strongs(strong))}>
      <span class="row"><StrongBadge strong={strong} /><small>{count}×</small></span>
      <span class="original" lang={strong[0] === "H" ? "he" : "grc"}>{e?.lemma ?? " "}</span><small>{e?.gloss ?? " "}</small>
    </button>
  );
}
function WordDetail({ word }: { word: string }) {
  const [filter, setFilter] = useState<number | null>(null);
  const { data, error, retry } = useAsync(async () => ({ info: await vocabWord(word), list: await wordVerses(word), strongs: await strongsForWord(word) }), [word]);
  const words = useMemo(() => new Set([word]), [word]);
  const ids = useMemo(() => data?.list.map((v) => v.id) ?? [], [data]);
  const shown = data && (filter ? data.list.filter((v) => v.book === filter) : data.list);
  return (
    <div class="page">
      <TopBar title={`“${word}”`} sub={data?.info && `${data.info.count.toLocaleString()} time${data.info.count === 1 ? "" : "s"} in ${data.info.verses.toLocaleString()} verse${data.info.verses === 1 ? "" : "s"}`}
        actions={<><IconButton icon="search" label="Find another word" onClick={() => go("concordance")} /><IconButton icon="study" label="Look up in Webster's 1828" onClick={() => go("dictionary?word=" + encodeURIComponent(word))} /></>} />
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : !data.list.length ? <Empty icon="spell">“{word}” isn't in the King James Bible.</Empty> : (
        <>
          {data.strongs.length > 0 && <><h2 class="section">Hebrew and Greek behind this word</h2><div class="strip">{data.strongs.map(([s, n]) => <StrongTile strong={s} count={n} key={s} />)}</div></>}
          <Spread ids={ids} filter={filter} onFilter={setFilter} />
          <div class="verses"><Growing items={shown!} resetKey={filter} render={(v) => <VerseCard v={v} key={v.id}><Emphasize text={v.text} words={words} /></VerseCard>} /></div>
        </>
      )}
    </div>
  );
}

export function Strongs() {
  const strong = baseStrong(route.value.path[1] ?? "G26");
  const [rendering, setRendering] = useState<string | null>(null);
  const [filter, setFilter] = useState<number | null>(null);
  const [full, setFull] = useState(false);
  const { data, error, retry } = useAsync(async () => {
    const [e, c] = await Promise.all([lexicon(strong), strongsConcordance(strong)]);
    const list = await verses(c.hits.map((h) => h.id));
    return { e, c, list: new Map(list.map((v) => [v.id, v])) };
  }, [strong]);
  const ids = useMemo(() => data?.c.hits.map((h) => h.id) ?? [], [data]);
  if (error || !data) return <div class="page"><TopBar title={shortStrong(strong)} />{error ? <Problem error={error} retry={retry} /> : <Spinner />}</div>;
  const { e, c } = data, hebrew = strong[0] === "H";
  const shown = c.hits.filter((h) => (!rendering || h.words.has(rendering)) && (!filter || bookOf(h.id) === filter));
  return (
    <div class="page">
      <TopBar title={shortStrong(strong) + (e?.gloss ? ` · ${e.gloss}` : "")} sub={`${hebrew ? "Hebrew" : "Greek"} · Strong's concordance`} />
      {!e && <Empty icon="language">There's no entry for {shortStrong(strong)}.</Empty>}
      {e && (
        <div class="lemma">
          <div class="row"><span class="original xl" lang={hebrew ? "he" : "grc"}>{e.lemma}</span><StrongBadge strong={strong} /></div>
          <p class="muted">{e.translit}{e.morph && ` · ${e.morph.split(":").pop()}`}</p>
          <h2 class="accent">{e.gloss}</h2>
          {e.definition && <><Definition html={e.definition} clamp={full ? undefined : 5} />{e.definition.length > 320 && <Btn onClick={() => setFull(!full)}>{full ? "Show less" : "Full definition"}</Btn>}</>}
        </div>
      )}
      {c.renderings.length > 0 && (
        <>
          <h2 class="section">Translated in the KJV {c.total.toLocaleString()} times</h2>
          <Renderings list={c.renderings} active={rendering} onPick={(w) => setRendering(rendering === w ? null : w)} />
          {rendering && <Btn onClick={() => setRendering(null)}>Showing “{rendering}” only. Show all</Btn>}
        </>
      )}
      {ids.length > 0 && <Spread ids={ids} filter={filter} onFilter={setFilter} />}
      <div class="verses">
        <Growing items={shown} resetKey={`${rendering}${filter}`} render={(h) => { const v = data.list.get(h.id); return v && <VerseCard v={v} key={h.id}><Emphasize text={v.text} words={new Set([...h.words].flatMap((w) => w.toLowerCase().split(" ")))} /></VerseCard>; }} />
        {ids.length > 0 && !shown.length && <Empty icon="spell">No verses match both choices.</Empty>}
      </div>
    </div>
  );
}

const SAMPLES: [string, string][] = [["H0430", "God (Elohim)"], ["H3068", "LORD (YHWH)"], ["G0026", "love (agape)"], ["G5485", "grace (charis)"], ["H2617", "mercy (chesed)"], ["G4102", "faith (pistis)"]];
let lastLexicon = "";
export function Lexicon() {
  const [query, setQuery] = useState(route.value.query.get("q") ?? lastLexicon);
  useEffect(() => { lastLexicon = query; }, [query]);
  const q = useDebounced(query, 180);
  const { data, error, retry } = useAsync(() => searchLexicon(q), [q]);
  return (
    <div class="page">
      <TopBar title="Strong's lexicon" sub="Search by English meaning, transliteration or number" />
      <SearchField autofocus value={query} onChange={setQuery} placeholder="love, shalom, H7965, G26" />
      {!query.trim() && (
        <>
          <p class="muted hint">Try a meaning like “grace”, a transliteration like “agape”, or a number like H430.</p>
          <div class="cards">{SAMPLES.map(([s, l]) => <button type="button" class="card tilt" onClick={() => go(to.strongs(s))}><StrongBadge strong={s} /><b class="grow">{l}</b><Icon name="right" /></button>)}</div>
        </>
      )}
      {error && <Problem error={error} retry={retry} />}
      {query.trim() && q.trim() && data && (data.length ? data.map((e) => (
        <button type="button" class="list-row wide-hit line" key={e.strong} onClick={() => go(to.strongs(e.strong))}>
          <span class="badge-col"><StrongBadge strong={e.strong} /></span>
          <span class="grow"><b>{e.gloss}</b><small><span class="lemma-inline" lang={e.strong[0] === "H" ? "he" : "grc"}>{e.lemma}</span> · {e.translit}</small></span>
        </button>
      )) : <Empty icon="language">Nothing matches “{q}”. Try one English word, or part of the pronunciation.</Empty>)}
    </div>
  );
}

const Relevance = ({ f }: { f: number }) => <span class="relevance" role="img" aria-label={`Relevance ${Math.max(1, Math.round(f * 5))} of 5`}>{[0, 1, 2, 3, 4].map((i) => <i class={cx(f >= (i + 0.5) / 5 && "on")} />)}</span>;
export function CrossRefs() {
  const id = +(route.value.path[1] ?? 0) || verseId(43, 3, 16);
  const [query, setQuery] = useState("");
  const [only, setOnly] = useState<number | null>(null);
  const ref = parseReference(query);
  const lookup = () => { if (ref) go(`xrefs/${verseId(ref.book, ref.chapter, ref.verse ?? 1)}`); };
  const { data, error, retry } = useAsync(async () => {
    const [v, refs] = await Promise.all([verse(id), crossRefs(id)]);
    const texts = new Map((await verses(refs.map((r) => r.start))).map((x): [number, Verse] => [x.id, x]));
    return { v, refs: [...refs].sort((a, b) => b.votes - a.votes), texts };
  }, [id]);
  const { counts, links } = useMemo(() => {
    const refs = data?.refs ?? [], top = Math.max(1, refs[0]?.votes ?? 1);
    return { counts: countBooks(refs.map((r) => r.start)), links: refs.map((r) => ({ from: bookOf(id), to: bookOf(r.start), strength: Math.max(0, r.votes / top) })) };
  }, [data]);
  const top = Math.max(1, data?.refs[0]?.votes ?? 1);
  const shown = data?.refs.filter((r) => !only || bookOf(r.start) === only) ?? [];
  return (
    <div class="page">
      <TopBar title="Cross references" sub={idLabel(id)} />
      <SearchField value={query} onChange={setQuery} onEnter={lookup} placeholder="Look up another verse, like Romans 5:8" />
      {ref && <Btn kind="tonal" onClick={lookup}>Go to {idLabel(verseId(ref.book, ref.chapter, ref.verse ?? 1))}</Btn>}
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : (
        <>
          <div class="focus-verse"><b>{idLabel(id)}</b><p>{data.v?.text}</p>
            <div class="row"><Btn icon="read" onClick={() => openVerse(id)}>Read</Btn><Btn icon="translate" onClick={() => go(to.words(id))}>Hebrew and Greek</Btn></div>
          </div>
          {!data.refs.length ? <Empty icon="split">No cross references for this verse.</Empty> : (
            <>
              <Skyline counts={counts} links={links} selected={only} unit="passage" onPick={(b) => setOnly(only === b ? null : b)} />
              <div class="row"><p class="count grow">{only ? `${shown.length} in ${book(only)!.name}` : `${data.refs.length} related passage${data.refs.length === 1 ? "" : "s"}, most relevant first`}</p>{only && <Btn onClick={() => setOnly(null)}>Show all</Btn>}</div>
              <div class="verses">
                {shown.map((r) => {
                  const v = data.texts.get(r.start);
                  return (
                    <div class="card" key={r.start + "-" + r.end}>
                      <button type="button" class="card-hit grow" onClick={() => go(`xrefs/${r.start}`)}><b class="ref">{rangeLabel(r.start, r.end)}</b><span>{v?.text}{r.end !== r.start && " …"}</span></button>
                      <Relevance f={r.votes / top} /><IconButton icon="read" label={`Read ${idLabel(r.start)}`} onClick={() => openVerse(r.start)} />
                    </div>
                  );
                })}
              </div>
            </>
          )}
        </>
      )}
    </div>
  );
}
