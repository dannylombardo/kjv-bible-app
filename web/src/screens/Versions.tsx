/** The KJV beside the BSB and ASV, and the case for the KJV. */
import type { ComponentChildren } from "preact";
import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import {
  altVerses, bookOf, changeCounts, changes, chapter as chapterVerses, chapterIndexOf, chapterOf, chapters, idLabel, parseReference, refLabel, verseCount,
  verseId, verseOf, verses, versions, type AltVerse, type Verse, type VersionInfo,
} from "../data";
import { history, INTRO, reasons, topics, TWO_TEXTS, type DefenseVerse } from "../defense";
import { Icon, type IconName } from "../icons";
import { route } from "../router";
import { position } from "../store";
import { Btn, Chip, Chips, cx, Empty, go, Growing, IconButton, openVerse, Problem, RefChips, SearchField, Spinner, to, TopBar, useAsync } from "../ui";

// ------------------------------------------------------------------ marking differences

const WORD = /[A-Za-z0-9’']+/g;
const norm = (w: string) => { const s = w.toLowerCase().replace(/[^a-z0-9]/g, ""); return s === "ghost" ? "spirit" : s === "jehovah" ? "lord" : s; };
/** For each word of a, whether it also appears, in order, in b. */
function matched(a: string[], b: string[]): boolean[] {
  const x = a.map(norm), y = b.map(norm), n = x.length, m = y.length;
  const dp = Array.from({ length: n + 1 }, () => new Uint16Array(m + 1));
  for (let i = n - 1; i >= 0; i--) for (let j = m - 1; j >= 0; j--) dp[i][j] = x[i] === y[j] ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
  const out = Array<boolean>(n).fill(false);
  for (let i = 0, j = 0; i < n && j < m; ) {
    if (x[i] === y[j]) { out[i] = true; i++; j++; } else if (dp[i + 1][j] >= dp[i][j + 1]) i++; else j++;
  }
  return out;
}
/** Marks words of text that other lacks. With keys, only those words count, since every "thee" would differ from modern English. */
function Marked({ text, other, keys, added }: { text: string; other: string; keys?: Set<string>; added?: boolean }) {
  return useMemo(() => {
    const words = [...text.matchAll(WORD)], same = matched(words.map((w) => w[0]), other.match(WORD) ?? []);
    const out: ComponentChildren[] = [];
    let last = 0;
    words.forEach((w, i) => {
      const k = norm(w[0]);
      if (same[i] || (keys && !keys.has(k) && !(k === "sin" && keys.has("sins")))) return;
      out.push(text.slice(last, w.index), added ? <u class="added">{w[0]}</u> : <span class="lost">{w[0]}</span>);
      last = w.index! + w[0].length;
    });
    return <>{out}{text.slice(last)}</>;
  }, [text, other, added]);
}
function CompareBlock({ kjv, alt, version }: { kjv: string; alt?: AltVerse; version?: VersionInfo }) {
  const keyOnly = version?.code !== "ASV";
  return (
    <div class="compare">
      {alt && (alt.missing || alt.dropped.length > 0) && <p class="flags">{alt.missing && <span>Verse removed in {version?.code}</span>}{alt.dropped.map((w) => <span>“{w}” missing</span>)}</p>}
      <div class="pair">
        <div><small>KJV</small><p>{!alt ? kjv : alt.missing ? <span class="lost">{kjv}</span> : <Marked text={kjv} other={alt.text} keys={keyOnly ? new Set(alt.dropped) : undefined} />}</p></div>
        {version && <div><small>{version.code}</small>{!alt ? <p> </p> : alt.missing ? <p class="late"><em>This verse is not in the {version.name}.</em></p> : <p>{keyOnly ? alt.text : <Marked text={alt.text} other={kjv} added />}</p>}</div>}
      </div>
    </div>
  );
}
const VersionChips = ({ value, onPick }: { value: number; onPick: (v: number) => void }) => <Chips label="Compare with">{versions.map((v) => <Chip on={v.id === value} onClick={() => onPick(v.id)}>KJV and {v.code}</Chip>)}</Chips>;

// ------------------------------------------------------------------ one chapter

export function Compare() {
  const q = route.value.query, pos = position.peek();
  const b = +(q.get("book") ?? 0) || pos.book, c = +(q.get("chapter") ?? 0) || pos.chapter, v = +(q.get("verse") ?? 0);
  const [version, setVersion] = useState(1);
  const [only, setOnly] = useState(false);
  const [query, setQuery] = useState("");
  const { data, error, retry } = useAsync(async () => {
    const list = await chapterVerses(b, c);
    return { list, alt: await altVerses(version, list.map((x) => x.id)), version };
  }, [b, c, version]);
  const info = versions.find((x) => x.id === version), idx = chapterIndexOf(b, c), ref = parseReference(query);
  const changed = (x: Verse) => { const a = data?.alt.get(x.id); return !!a && (a.missing || a.dropped.length > 0); };
  const shown = data ? (only ? data.list.filter(changed) : data.list) : [];
  const move = (i: number) => go(to.compare(chapters[i].book, chapters[i].chapter), { replace: true });
  const at = useRef<HTMLDivElement>(null);
  useEffect(() => { if (data && v > 1) at.current?.scrollIntoView({ block: "center" }); }, [!data]);
  return (
    <div class="page">
      <TopBar title="Compare versions" sub={refLabel(b, c)} />
      <SearchField value={query} onChange={setQuery} placeholder="Go to a chapter, like Colossians 1" onEnter={() => { if (ref) { setQuery(""); go(to.compare(ref.book, ref.chapter, ref.verse ?? 0), { replace: true }); } }} />
      <VersionChips value={version} onPick={setVersion} />
      <div class="row">
        <IconButton icon="left" label="Previous chapter" disabled={idx === 0} onClick={() => move(idx - 1)} />
        <Chip on={only} icon={only ? "check" : undefined} onClick={() => setOnly(!only)}>Only changes</Chip>
        <IconButton icon="right" label="Next chapter" disabled={idx === chapters.length - 1} onClick={() => move(idx + 1)} />
      </div>
      <p class="muted small hint">{info?.code === "ASV" ? "Red words are in the KJV but not in the ASV. Underlined words are the ASV's own." : `Red marks the KJV key words (God, Lord, Jesus, Christ, blood and others) and verses the ${info?.code} leaves out.`}</p>
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : !shown.length ? <Empty icon="compare">No key words or verses are left out in this chapter.</Empty> : (
        <div class="verses">{shown.map((x) => (
          <div class={cx("card compare-card", changed(x) && "changed")} key={x.id} ref={x.verse === v ? at : undefined}>
            <button type="button" class="card-hit" onClick={() => openVerse(x.id)}><b class="ref">{x.verse}</b><CompareBlock kjv={x.text} alt={data.alt.get(x.id)} version={versions.find((i) => i.id === data.version)} /></button>
          </div>
        ))}</div>
      )}
      {info && <p class="muted small hint">{info.name}: {info.about}</p>}
    </div>
  );
}

// ------------------------------------------------------------------ defending the KJV

const TOPIC_ICONS: Record<string, IconName> = { blood: "drop", jesus: "person", salvation: "heart", words: "quote" };
const NavCard = ({ icon, title, sub, onClick }: { icon: IconName; title: string; sub: string; onClick: () => void }) => (
  <button type="button" class="card tilt nav-card" onClick={onClick}><span class="badge"><Icon name={icon} /></span><span class="grow"><b>{title}</b><small>{sub}</small></span><Icon name="forward" /></button>
);
export function Defense() {
  const [all, setAll] = useState(false);
  const { data: counts } = useAsync(() => changeCounts(1), []);
  const stats: [string, string][] = [["", "verses removed"], ["blood", "verses drop “blood”"], ["jesus", "verses drop the name “Jesus”"]];
  const every = (w: string) => go(`changes?v=1&word=${w}`);
  return (
    <div class="page">
      <TopBar title="Defending the KJV" />
      <div class="focus-verse shield"><Icon name="shield" size={40} /><p class="plain">{INTRO}</p></div>
      <div class="stats">{stats.map(([k, label]) => <button type="button" class="tilt" onClick={() => every(k)}><b>{counts?.[k] ?? "…"}</b><span>{label}</span></button>)}</div>
      <p class="muted small">Counts compare the KJV with the Berean Standard Bible, which follows the same Greek text as the NIV and ESV. Tap one to see each verse.</p>
      <h2 class="section">The verses</h2>
      <div class="cards two">
        {topics.map((t) => <NavCard icon={TOPIC_ICONS[t.key] ?? "brackets"} title={t.title} sub={`${t.subtitle} · ${t.verses.length} passages`} onClick={() => go(`defense/${t.key}`)} />)}
        <NavCard icon="search" title="Find every change" sub="Every verse where a modern version drops a key word" onClick={() => every("blood")} />
        <NavCard icon="compare" title="Compare any chapter" sub="KJV side by side with the BSB or ASV" onClick={() => go(to.compare(position.value.book, position.value.chapter))} />
      </div>
      <h2 class="section">Why it matters</h2>
      <div class="cards two">{reasons.map((r) => <div class="card reason"><b>{r.title}</b><p>{r.text}</p>{r.refs.length > 0 && <RefChips ids={r.refs} />}</div>)}</div>
      <h2 class="section">Two Greek texts</h2>
      <p class="pre prose">{TWO_TEXTS}</p>
      <h2 class="section">History</h2>
      <ol class="history">{(all ? history : history.slice(0, 5)).map((h) => <li><b class="accent">{h.year}</b><h3>{h.title}</h3><p>{h.text}</p></li>)}</ol>
      {!all && <Btn kind="tonal" icon="history" onClick={() => setAll(true)}>Show the full history</Btn>}
    </div>
  );
}

/** Every verse id in a passage, which can cross a chapter (John 7:53 to 8:11). */
function span(d: DefenseVerse): number[] {
  const out = [d.id];
  let id = d.id;
  while (id < d.end) {
    id = verseOf(id) >= verseCount(bookOf(id), chapterOf(id)) ? verseId(bookOf(id), chapterOf(id) + 1, 1) : id + 1;
    out.push(id);
  }
  return out;
}
export function DefenseTopic() {
  const topic = topics.find((t) => t.key === route.value.path[1]) ?? topics[0];
  const [version, setVersion] = useState(1);
  const { data, error, retry } = useAsync(async () => {
    const ids = topic.verses.flatMap(span);
    return { kjv: new Map((await verses(ids)).map((v) => [v.id, v])), alt: await altVerses(version, ids), info: versions.find((v) => v.id === version) };
  }, [topic, version]);
  return (
    <div class="page">
      <TopBar title={topic.title} sub={`${topic.verses.length} passages`} />
      <p class="pre prose">{topic.intro}</p>
      <VersionChips value={version} onPick={setVersion} />
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : <div class="verses">{topic.verses.map((d) => <Passage d={d} key={d.id} {...data} />)}</div>}
    </div>
  );
}
function Passage({ d, kjv, alt, info }: { d: DefenseVerse; kjv: Map<number, Verse>; alt: Map<number, AltVerse>; info?: VersionInfo }) {
  const [open, setOpen] = useState(false);
  const ids = span(d);
  return (
    <article class="card passage">
      <b class="ref">{idLabel(d.id)}{d.end > d.id && ` to ${idLabel(d.end).split(" ").pop()}`}</b>
      <h3>{d.title}</h3>
      {(open ? ids : ids.slice(0, 1)).map((id) => kjv.has(id) && <CompareBlock key={id} kjv={kjv.get(id)!.text} alt={alt.get(id)} version={info} />)}
      {ids.length > 1 && !open && <Btn onClick={() => setOpen(true)}>Show the whole passage</Btn>}
      {d.note && <p class="muted">{d.note}</p>}
      <div class="row"><Btn icon="read" onClick={() => openVerse(d.id)}>Read</Btn><Btn icon="compare" onClick={() => go(to.compare(bookOf(d.id), chapterOf(d.id), verseOf(d.id)))}>Compare chapter</Btn></div>
    </article>
  );
}

// ------------------------------------------------------------------ every change

const CHANGE_WORDS: [string, string][] = [["", "Removed verses"], ["blood", "blood"], ["jesus", "Jesus"], ["christ", "Christ"], ["lord", "Lord"], ["god", "God"], ["son", "Son"],
  ["begotten", "begotten"], ["firstborn", "firstborn"], ["spirit", "Spirit / Ghost"], ["father", "Father"], ["hell", "hell"], ["repent", "repent"], ["faith", "faith"], ["saved", "saved"],
  ["sins", "sins"], ["cross", "cross"], ["virgin", "virgin"], ["lucifer", "Lucifer"]];
export function Changes() {
  const q = route.value.query, version = +(q.get("v") ?? 1), word = q.get("word") ?? "";
  const info = versions.find((v) => v.id === version);
  const { data, error, retry } = useAsync(async () => {
    const ids = await changes(version, word);
    return { ids, kjv: new Map((await verses(ids)).map((v) => [v.id, v])), alt: await altVerses(version, ids), info };
  }, [version, word]);
  const { data: counts } = useAsync(() => changeCounts(version), [version]);
  const show = (v: number, w: string) => go(`changes?v=${v}&word=${w}`, { replace: true });
  const label = CHANGE_WORDS.find((w) => w[0] === word)?.[1] ?? word;
  return (
    <div class="page">
      <TopBar title="Every change" sub={info && `KJV and ${info.name}`} />
      <VersionChips value={version} onPick={(v) => show(v, word)} />
      <Chips wrap label="Key word">{CHANGE_WORDS.filter(([w]) => counts?.[w]).map(([w, l]) => <Chip on={w === word} onClick={() => show(version, w)}>{l} {counts![w]}</Chip>)}</Chips>
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : (
        <>
          <p class="count">{word ? `${data.ids.length} verses where the KJV says “${label}” and the ${data.info?.code} does not` : `${data.ids.length} verses in the KJV that the ${data.info?.code} leaves out completely`}</p>
          <div class="verses"><Growing items={data.ids} step={40} resetKey={data} render={(id) => data.kjv.has(id) && (
            <div class="card compare-card" key={id}><button type="button" class="card-hit" onClick={() => go(to.compare(bookOf(id), chapterOf(id), verseOf(id)))}><b class="ref">{idLabel(id)}</b><CompareBlock kjv={data.kjv.get(id)!.text} alt={data.alt.get(id)} version={data.info} /></button></div>
          )} /></div>
        </>
      )}
    </div>
  );
}
