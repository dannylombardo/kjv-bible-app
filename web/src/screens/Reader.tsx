import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import { effect } from "@preact/signals";
import { BookEngine } from "../book-engine";
import {
  book, bookmarkVerses, bookOf, chapterIndexOf, chapterOf, chapters, idLabel, journeysForChapter, markup, refLabel, timeline, timelineFor,
  verseId, verseOf, verses, versesWithPlaces, type Verse,
} from "../data";
import { Icon } from "../icons";
import { chapterHtml, type ChapterInfo } from "../reader-html";
import { note as noteAddress, route } from "../router";
import { addBookmarks, bookmarks, highlights, isBookmarked, notes, position, removeBookmarks, set, setHighlight, settings, toggleBookmarks } from "../store";
import { fontCss, HIGHLIGHT_NAMES, reducedMotion, threeD } from "../theme";
import { Btn, copyText, go, IconButton, openVerse, Problem, shareText, Sheet, Slider, Spinner, StrongSummary, to, Toggle, useAsync } from "../ui";
import { FontPicker, PalettePicker, ThemePicker } from "./Style";

const infos = new Map<number, Promise<ChapterInfo>>();
function info(index: number): Promise<ChapterInfo> {
  let p = infos.get(index);
  if (!p) {
    const ref = chapters[index], lo = verseId(ref.book, ref.chapter, 0);
    p = Promise.all([markup(ref.book, ref.chapter), versesWithPlaces(ref.book, ref.chapter), timelineFor(lo, lo + 999), journeysForChapter(ref.book, ref.chapter)])
      .then(([tokens, places, events, journeys]) => ({ ref, tokens, places, event: events[0], journeys }));
    p.catch(() => infos.delete(index));
    infos.set(index, p);
  }
  return p;
}
/** The first note on each verse. */
const notedVerses = () => { const m = new Map<number, number>(); for (const n of notes.value) if (n.verseId && !m.has(n.verseId)) m.set(n.verseId, n.id); return m; };
async function html(index: number) {
  // Pages are measured, so the typeface has to be there first (offline it may not be).
  const font = `18px ${fontCss(settings.peek().font)}`;
  const [i] = await Promise.all([info(index), ...[font, "italic " + font].map((f) => document.fonts.load(f).catch(() => null))]);
  return chapterHtml(i, settings.peek(), new Set(bookmarks.peek().map((b) => b[0])), notedVerses());
}

function selectionLabel(ids: number[]): string {
  const parts: string[] = [];
  for (let i = 0; i < ids.length; ) {
    let j = i;
    while (j + 1 < ids.length && ids[j + 1] === ids[j] + 1) j++;
    parts.push(j > i ? `${verseOf(ids[i])}–${verseOf(ids[j])}` : `${verseOf(ids[i])}`);
    i = j + 1;
  }
  return `${refLabel(bookOf(ids[0]), chapterOf(ids[0]))}:${parts.join(", ")}`;
}

export function Reader() {
  const [, b, c, v] = route.value.path;
  const s = settings.value;
  const target = b && c && chapters[chapterIndexOf(+b, +c)] ? { book: +b, chapter: +c, verse: +(v ?? 0) } : { ...position.peek(), verse: 0 };
  const index = chapterIndexOf(target.book, target.chapter);
  const [current, setCurrent] = useState(index);
  const [selected, setSelected] = useState<number[]>([]);
  const [strong, setStrong] = useState<string | null>(null);
  const [sheet, setSheet] = useState<"style" | "marks" | null>(null);
  const [error, setError] = useState<Error | null>(null);
  const [ready, setReady] = useState(false);
  const [bar, setBar] = useState(true);
  const stage = useRef<HTMLDivElement>(null);
  const engine = useRef<BookEngine | null>(null);
  const sel = useRef<number[]>([]);
  sel.current = selected;
  const paged = s.bookView;

  const decorate = useMemo(() => (root: HTMLElement) => {
    const hl = new Map(highlights.peek());
    for (const e of root.querySelectorAll<HTMLElement>("[data-v]")) {
      const id = +e.dataset.v!, h = hl.get(id);
      e.style.setProperty("--hl", h === undefined ? "transparent" : `var(--hl-${h})`);
      e.classList.toggle("lit", h !== undefined);
      e.classList.toggle("sel", sel.current.includes(id));
    }
  }, []);

  const arrived = (i: number) => {
    const r = chapters[i];
    setCurrent(i);
    setSelected((x) => x.filter((id) => bookOf(id) === r.book && chapterOf(id) === r.chapter));
    if (position.peek().book !== r.book || position.peek().chapter !== r.chapter) position.value = { ...r, verse: 1 };
    const [, rb, rc] = route.peek().path;
    if (route.peek().path[0] === "read" && (+rb !== r.book || +rc !== r.chapter)) noteAddress(to.read(r.book, r.chapter));
  };

  // The turning book.
  useEffect(() => {
    if (!paged) return;
    const e = new BookEngine(stage.current!, { html, decorate, onChapter: arrived, animate: () => threeD.peek() && !reducedMotion.peek() });
    engine.current = e;
    setReady(false);
    e.open(index, target.verse).then(() => setReady(true), setError);
    const key = (k: KeyboardEvent) => {
      if ((k.target as HTMLElement).closest("input, textarea, dialog") || k.altKey || k.ctrlKey || k.metaKey) return;
      if (["ArrowRight", "PageDown", " "].includes(k.key) && !(k.key === " " && (k.target as HTMLElement).closest("button"))) { k.preventDefault(); e.turn(1); }
      if (["ArrowLeft", "PageUp"].includes(k.key)) { k.preventDefault(); e.turn(-1); }
    };
    addEventListener("keydown", key);
    return () => { removeEventListener("keydown", key); e.destroy(); engine.current = null; };
  }, [paged]);
  const jumped = useRef(route.value.key);
  useEffect(() => {
    if (jumped.current === route.value.key) return;
    jumped.current = route.value.key;
    setSelected([]);
    if (paged) engine.current?.open(index, target.verse).catch(setError); else setCurrent(index);
  }, [route.value]);
  // Style, notes and bookmarks change the text itself; highlights and selection only its color.
  useEffect(() => {
    let timer = 0, first = true;
    const stop = effect(() => {
      settings.value; notes.value; bookmarks.value;
      if (first) { first = false; return; }
      clearTimeout(timer);
      timer = window.setTimeout(() => engine.current?.relayout(), 60);
    });
    return () => { stop(); clearTimeout(timer); };
  }, []);
  useEffect(() => { engine.current?.redecorate(); }, [selected, highlights.value, ready]);

  const click = (e: MouseEvent) => {
    const t = e.target as HTMLElement;
    const hit = (name: string) => t.closest<HTMLElement>(`[data-${name}]`)?.dataset[name];
    const turn = hit("turn"), pin = hit("pin"), nt = hit("note"), ev = hit("event"), jo = hit("journey"), st = hit("s"), vs = hit("v");
    const r = chapters[current];
    if (turn) engine.current?.turn(+turn as 1);
    else if (pin) go(to.map({ book: r.book, chapter: r.chapter, verse: +pin }));
    else if (nt) go(to.note(+nt));
    else if (ev) go(to.timeline(+ev));
    else if (jo) go(to.journeys(+jo));
    else if (st) setStrong(st);
    else if (vs) {
      if (!paged && getSelection()?.toString()) return; // copying text with the mouse
      const id = +vs;
      setSelected((x) => (x.includes(id) ? x.filter((y) => y !== id) : [...x, id].sort((a, b) => a - b)));
    }
  };

  // The bar slides away as you scroll down the page layout.
  useEffect(() => {
    if (paged) { setBar(true); return; }
    let y = window.scrollY;
    const f = () => { const d = window.scrollY - y; if (Math.abs(d) > 12) { setBar(d < 0 || window.scrollY < 80); y = window.scrollY; } };
    addEventListener("scroll", f, { passive: true });
    return () => removeEventListener("scroll", f);
  }, [paged]);

  const ref = chapters[current];
  const marked = isBookmarked(verseId(ref.book, ref.chapter, 0));
  return (
    <div class={paged ? "reader paged" : "reader"}>
      <header class={bar || selected.length ? "reader-bar" : "reader-bar away"}>
        <IconButton icon={marked ? "bookmark_f" : "bookmark"} label="Bookmarks" on={marked} onClick={() => setSheet("marks")} />
        <button type="button" class="chapter-pick" onClick={() => go("books")}>{refLabel(ref.book, ref.chapter)}<Icon name="down" size={20} /></button>
        <IconButton icon={s.layout === "paragraph" ? "paragraph" : "lines"} label={s.layout === "paragraph" ? "Switch to verse by verse" : "Switch to paragraphs"} onClick={() => set({ layout: s.layout === "paragraph" ? "verse" : "paragraph" })} />
        <IconButton icon="map" label="Map of this chapter" onClick={() => go(to.map({ book: ref.book, chapter: ref.chapter }))} />
        <IconButton icon="text" label="Text style" onClick={() => setSheet("style")} />
      </header>
      {error ? <Problem error={error} retry={() => { setError(null); engine.current?.open(current).then(() => setReady(true), setError); }} /> : null}
      {paged ? (
        <div class="stage-wrap">
          <IconButton icon="left" label="Previous page" class="turn prev" onClick={() => engine.current?.turn(-1)} />
          <div class={ready ? "stage ready" : "stage"} ref={stage} onClick={click} />
          <IconButton icon="right" label="Next page" class="turn next" onClick={() => engine.current?.turn(1)} />
          {!ready && !error && <Spinner />}
        </div>
      ) : (
        <ScrollChapter key={current} index={current} verse={current === index ? target.verse : 0} decorate={decorate} selected={selected} onClick={click}
          onShow={() => arrived(current)} onMove={(i) => go(to.read(chapters[i].book, chapters[i].chapter), { replace: true })} />
      )}
      {selected.length > 0 && <SelectionBar ids={selected} onClear={() => setSelected([])} />}
      {strong && <Sheet label="Strong's entry" onClose={() => setStrong(null)}><StrongSummary strong={strong} onOpen={() => { setStrong(null); go(to.strongs(strong)); }} /></Sheet>}
      {sheet === "marks" && <Sheet label="Bookmarks" onClose={() => setSheet(null)}><BookmarkSheet index={current} onOpen={(v) => { setSheet(null); openVerse(v); }} /></Sheet>}
      {sheet === "style" && <Sheet label="Text style" onClose={() => setSheet(null)}><QuickStyle onMore={() => { setSheet(null); go("style"); }} /></Sheet>}
    </div>
  );
}

/** The flat alternative to the book: one chapter on one long page. */
function ScrollChapter({ index, verse, decorate, selected, onClick, onMove, onShow }: {
  index: number; verse: number; decorate: (e: HTMLElement) => void; selected: number[]; onClick: (e: MouseEvent) => void; onMove: (i: number) => void; onShow: () => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const { data, error, retry } = useAsync(() => html(index), [index, settings.value, bookmarks.value, notes.value]);
  const shown = useRef(false);
  useEffect(() => {
    if (!data || !ref.current) return;
    decorate(ref.current);
    if (shown.current) return;
    shown.current = true;
    onShow();
    if (verse > 0) {
      const { book: b, chapter: c } = chapters[index];
      const e = ref.current.querySelector(`[data-v="${verseId(b, c, verse)}"]`);
      if (verse > 1) e?.scrollIntoView({ block: "center" });
      e?.classList.add("flash");
    }
  }, [data]);
  useEffect(() => { if (ref.current) decorate(ref.current); }, [selected, highlights.value]);
  if (error) return <Problem error={error} retry={retry} />;
  if (!data) return <Spinner />;
  return (
    <div class="scroll-page">
      <div class="page-text" ref={ref} onClick={onClick} dangerouslySetInnerHTML={{ __html: data }} />
      <div class="row spread">
        {index > 0 ? <Btn kind="outlined" icon="back" onClick={() => onMove(index - 1)}>Previous</Btn> : <i />}
        {index < chapters.length - 1 && <Btn kind="tonal" onClick={() => onMove(index + 1)}>Next chapter<Icon name="forward" size={18} /></Btn>}
      </div>
    </div>
  );
}

function SelectionBar({ ids, onClear }: { ids: number[]; onClear: () => void }) {
  const first = ids[0], last = ids.at(-1)!;
  const label = selectionLabel(ids);
  const marked = ids.every(isBookmarked);
  const text = async () => {
    const list = await verses(ids);
    return `“${list.map((v) => (list.length > 1 ? `${v.verse} ${v.text}` : v.text)).join(" ")}”\n— ${label} (KJV)`;
  };
  const openNote = () => {
    const old = notes.value.find((n) => n.verseId === first && (ids.length === 1 || n.verseEnd === last));
    go(old ? to.note(old.id) : to.note(0, first, ids.length > 1 ? last : 0));
  };
  const openTimeline = async () => {
    const lo = first - verseOf(first);
    const hit = (await timelineFor(first, first))[0] ?? (await timelineFor(lo, lo + 999))[0] ??
      (await timeline()).find((t) => t.kind === "book" && t.tag === String(bookOf(first)));
    go(to.timeline(hit?.id));
  };
  const act: [Parameters<typeof Icon>[0]["name"], string, () => void][] = [
    [marked ? "bookmark_remove" : "bookmark_add", marked ? "Remove" : "Bookmark", () => { toggleBookmarks(ids); onClear(); }],
    ["note", "Note", openNote],
    ["copy", "Copy", async () => { await copyText(await text()); onClear(); }],
    ["share", "Share", async () => shareText(await text())],
    ["spark", "Ask", () => go(to.ask(first))],
    ["compare", "Compare", () => go(to.compare(bookOf(first), chapterOf(first), verseOf(first)))],
    ["timeline", "Timeline", openTimeline],
    ["split", "Cross refs", () => go(`xrefs/${first}`)],
    ["translate", "Original", () => go(to.words(first))],
    ["map", "Map", () => go(to.map({ book: bookOf(first), chapter: chapterOf(first), verse: ids.length === 1 ? verseOf(first) : 0 }))],
  ];
  return (
    <div class="selection" role="toolbar" aria-label={`Actions for ${label}`}>
      <div class="row">
        <b class="grow">{label}</b>
        <div class="swatches">
          {HIGHLIGHT_NAMES.map((n, i) => <button type="button" aria-label={`Highlight ${n}`} title={`Highlight ${n}`} style={{ background: `var(--hl-solid-${i})` }} onClick={() => { setHighlight(ids, i); onClear(); }} />)}
          <button type="button" class="none" aria-label="Remove highlight" title="Remove highlight" onClick={() => { setHighlight(ids, null); onClear(); }}><Icon name="nocolor" size={20} /></button>
        </div>
        <IconButton icon="close" label="Clear selection" onClick={onClear} />
      </div>
      <div class="actions">{act.map(([icon, name, f]) => <button type="button" onClick={f}><Icon name={icon} /><span>{name}</span></button>)}</div>
    </div>
  );
}

function BookmarkSheet({ index, onOpen }: { index: number; onOpen: (id: number) => void }) {
  const { book: b, chapter: c } = chapters[index], id = verseId(b, c, 0), marked = isBookmarked(id), label = refLabel(b, c);
  const { data } = useAsync<Verse[]>(() => bookmarkVerses(bookmarks.value.map((x) => x[0])), [bookmarks.value]);
  const when = new Map(bookmarks.value);
  return (
    <>
      <h2>Bookmarks</h2>
      <Btn kind={marked ? "outlined" : "filled"} icon={marked ? "bookmark_remove" : "bookmark_add"} onClick={() => (marked ? removeBookmarks([id]) : addBookmarks([id]))}>{marked ? "Remove bookmark on" : "Bookmark"} {label}</Btn>
      <p class="muted small">To bookmark one verse, tap it and choose Bookmark.</p>
      {data?.length === 0 && <p class="muted">No bookmarks yet.</p>}
      {data?.map((v) => (
        <div class="list-row" key={v.id}>
          <Icon name="bookmark_f" class={v.verse === 0 ? "accent" : "accent3"} />
          <button type="button" class="grow card-hit" onClick={() => onOpen(v.id)}>
            <b>{idLabel(v.id)} <small>{when.has(v.id) && new Date(when.get(v.id)!).toLocaleDateString(undefined, { month: "short", day: "numeric" })}</small></b>
            <span class="clamp2 muted">{v.text}</span>
          </button>
          <IconButton icon="close" label={`Remove bookmark on ${idLabel(v.id)}`} onClick={() => removeBookmarks([v.id])} />
        </div>
      ))}
    </>
  );
}

function QuickStyle({ onMore }: { onMore: () => void }) {
  const s = settings.value;
  return (
    <>
      <h2>Text style</h2>
      <Slider label="Text size" value={s.fontSize} show={`${Math.round(s.fontSize)}`} min={12} max={40} step={1} onChange={(fontSize) => set({ fontSize })} />
      <Slider label="Line spacing" value={s.lineHeight} show={s.lineHeight.toFixed(2)} min={1.1} max={2.4} step={0.05} onChange={(lineHeight) => set({ lineHeight })} />
      <Toggle title="Turning book" sub="Off shows each chapter as one scrolling page" on={s.bookView} onChange={(bookView) => set({ bookView })} />
      <Toggle title="Strong's numbers" sub="Tap a word to study the Hebrew or Greek behind it" on={s.showStrongs} onChange={(showStrongs) => set({ showStrongs })} />
      <Toggle title="Words of Christ in red" sub="Red-letter edition" on={s.redLetters} onChange={(redLetters) => set({ redLetters })} />
      <Toggle title="Paragraph layout" sub="Off shows one verse per line" on={s.layout === "paragraph"} onChange={(p) => set({ layout: p ? "paragraph" : "verse" })} />
      <h3>Font</h3><FontPicker />
      <h3>Colors</h3><PalettePicker />
      <ThemePicker />
      <div class="row end"><Btn onClick={onMore}>All style options</Btn></div>
    </>
  );
}
