/** Read-only Bible data: small JSON files made by tools/export_data.py, loaded as they are needed. */

export interface Book { id: number; name: string; short: string; old: boolean; chapters: number }
export interface Verse { id: number; book: number; chapter: number; verse: number; text: string }
export interface Token { word: string; strongs: string[]; italic: boolean; red: boolean }
export interface Word { original: string; translit: string; gloss: string; strong: string; morph: string }
export interface LexEntry { strong: string; lemma: string; translit: string; morph: string; gloss: string; definition: string }
export interface Place { id: number; name: string; lat: number; lon: number; region: string; description: string; verses: number[] }
export interface VersionInfo { id: number; code: string; name: string; about: string }
export interface AltVerse { id: number; text: string; dropped: string[]; missing: boolean }
export interface ChapterRef { book: number; chapter: number }
export interface CrossRef { start: number; end: number; votes: number }
export interface Vocab { word: string; count: number; verses: number }
export interface Hit { id: number; words: Set<string> }
export interface Stop { seq: number; name: string; lat: number; lon: number; verse: number; place: number; note: string }
export interface Journey { id: number; name: string; about: string; color: string; start: number; end: number; verse: number; stops: Stop[] }
export interface TimelineItem {
  id: number; kind: string; title: string; start: number; end: number; verse: number; place: number; note: string; tag: string;
  writtenStart: number; writtenEnd: number; runs: number[];
}
export interface Sense { pos: string; etym: string; sense: number; def: string }

export const verseId = (b: number, c: number, v: number) => b * 1_000_000 + c * 1000 + v;
export const bookOf = (id: number) => Math.floor(id / 1_000_000);
export const chapterOf = (id: number) => Math.floor(id / 1000) % 1000;
export const verseOf = (id: number) => id % 1000;

// ------------------------------------------------------------------ loading

const cache = new Map<string, Promise<any>>();
let version = "";

/** Loads one data file, once. A failed load is forgotten so it can be tried again. */
export function load<T>(name: string): Promise<T> {
  let p = cache.get(name);
  if (!p) {
    p = fetch(`./data/${name}.json${version ? `?v=${version}` : ""}`).then((r) => {
      if (!r.ok) throw new Error(`Could not load ${name} (${r.status})`);
      return r.json();
    });
    p.catch(() => cache.delete(name));
    cache.set(name, p);
  }
  return p as Promise<T>;
}

/** Like load, but a file that was never made (no words start with "xq") counts as empty. */
async function shard<T extends object>(name: string): Promise<T> {
  return (await loadManifest()).has(name) ? load<T>(name) : ({} as T);
}

let manifest: Promise<Set<string>> | undefined;
export interface Manifest { version: string; bytes: number; files: string[] }
let manifestRaw: Manifest | undefined;
function loadManifest(): Promise<Set<string>> {
  manifest ??= fetch("./data/manifest.json", { cache: "no-cache" }).then(async (r) => {
    if (!r.ok) throw new Error("Could not load the Bible data");
    manifestRaw = await r.json();
    version = manifestRaw!.version;
    return new Set(manifestRaw!.files);
  });
  manifest.catch(() => (manifest = undefined));
  return manifest;
}
export const dataManifest = async () => (await loadManifest(), manifestRaw!);

// ------------------------------------------------------------------ books and references

export let books: Book[] = [];
export let counts: number[][] = [];
export let chapters: ChapterRef[] = [];
export let versions: VersionInfo[] = [];
export let attribution = "";
/** Index of a chapter's first verse in the whole-Bible verse list. */
const firstVerse = new Map<number, number>();
const chapterIndex = new Map<number, number>();

export async function init() {
  await loadManifest();
  const core = await load<any>("core");
  books = core.books.map((b: any[]) => ({ id: b[0], name: b[1], short: b[2], old: b[3] === 0, chapters: b[4] }));
  counts = core.counts;
  versions = core.versions.map((v: any[]) => ({ id: v[0], code: v[1], name: v[2], about: v[3] }));
  attribution = core.attribution;
  let n = 0;
  chapters = [];
  for (const b of books) {
    for (let c = 1; c <= b.chapters; c++) {
      chapterIndex.set(b.id * 1000 + c, chapters.length);
      firstVerse.set(b.id * 1000 + c, n);
      chapters.push({ book: b.id, chapter: c });
      n += counts[b.id - 1][c - 1];
    }
  }
}

export const book = (id: number): Book | undefined => books[id - 1];
export const chapterIndexOf = (b: number, c: number) => chapterIndex.get(b * 1000 + c) ?? 0;
export const verseCount = (b: number, c: number) => counts[b - 1]?.[c - 1] ?? 0;
export function refLabel(b: number, c: number, v?: number | null): string {
  const name = book(b)?.name ?? "?";
  return v ? `${name} ${c}:${v}` : `${name} ${c}`;
}
export const idLabel = (id: number) => refLabel(bookOf(id), chapterOf(id), verseOf(id));
export function rangeLabel(a: number, b: number): string {
  if (a === b) return idLabel(a);
  if (bookOf(a) === bookOf(b)) {
    return chapterOf(a) === chapterOf(b) ? `${idLabel(a)}–${verseOf(b)}` : `${idLabel(a)}–${chapterOf(b)}:${verseOf(b)}`;
  }
  return `${idLabel(a)} – ${idLabel(b)}`;
}

const squash = (s: string) => s.replace(/[.\s]/g, "").toLowerCase();

/** Understands "John 3:16", "1 cor 13", "ps 23:1". */
export function parseReference(raw: string): { book: number; chapter: number; verse: number | null } | null {
  const m = /^\s*([1-3]?\s*[a-zA-Z][a-zA-Z .]*?)\s*(\d+)(?:\s*[:.]\s*(\d+))?\s*$/.exec(raw);
  if (!m) return null;
  const name = squash(m[1]);
  if (!name) return null;
  const b = books.find((x) => squash(x.name) === name || squash(x.short) === name) ??
    books.find((x) => name.length >= 2 && squash(x.name).startsWith(name));
  if (!b) return null;
  const chapter = +m[2];
  if (chapter < 1 || chapter > b.chapters) return null;
  const verse = m[3] ? +m[3] : null;
  if (verse !== null && (verse < 1 || verse > verseCount(b.id, chapter))) return null;
  return { book: b.id, chapter, verse };
}

let refRegex: RegExp | undefined;
/** Every reference written in a text, with its position. Verse 0 means the whole chapter. */
export function referenceSpans(text: string): { start: number; end: number; id: number }[] {
  refRegex ??= new RegExp(
    `\\b(${[...new Set(books.flatMap((b) => [b.name, b.short]))].sort((a, b) => b.length - a.length)
      .map((s) => s.replace(/ /g, "\\s*")).join("|")}|Psalm)\\.?\\s+(\\d{1,3})(?::(\\d{1,3})(?:\\s*[-–]\\s*(\\d{1,3}))?)?`, "gi");
  const out = [];
  for (const m of text.matchAll(refRegex)) {
    const r = parseReference(`${m[1]} ${m[2]}`);
    if (r) out.push({ start: m.index!, end: m.index! + m[0].length, id: verseId(r.book, r.chapter, m[3] ? +m[3] : 0), last: m[4] ? +m[4] : 0 });
  }
  return out;
}
/** Verse ids for the references in a text: "Romans 8:28-30", "Psalm 23" (its first verses). */
export function references(text: string, max = 12): number[] {
  const out = new Set<number>();
  for (const s of referenceSpans(text) as { id: number; last?: number }[]) {
    const v = verseOf(s.id);
    if (v === 0) for (let i = 1; i <= 6; i++) out.add(s.id + i);
    else if (s.last && s.last >= v) for (let i = v; i <= Math.min(s.last, v + 9); i++) out.add(s.id - v + i);
    else out.add(s.id);
    if (out.size >= max) break;
  }
  return [...out].filter((id) => verseOf(id) <= verseCount(bookOf(id), chapterOf(id))).slice(0, max);
}

// ------------------------------------------------------------------ verses

let allText: string[] | undefined;
let allIds: number[] | undefined;
/** The whole Bible's text, for search and lists. About 1.4 MB over the network, loaded once. */
export async function wholeText(): Promise<string[]> {
  allText ??= await load<string[]>("text");
  return allText;
}
function verseIds(): number[] {
  if (!allIds) {
    allIds = [];
    for (const { book: b, chapter: c } of chapters) for (let v = 1; v <= verseCount(b, c); v++) allIds.push(verseId(b, c, v));
  }
  return allIds;
}
const toVerse = (id: number, text: string): Verse => ({ id, book: bookOf(id), chapter: chapterOf(id), verse: verseOf(id), text });

const TAG = "\u001f", ITALIC = "\u001e", RED = "\u001d";
export function parseTokens(raw: string): Token[] {
  return raw.split(" ").filter(Boolean).map((t) => {
    const red = t[0] === RED;
    if (red) t = t.slice(1);
    const italic = t[0] === ITALIC;
    if (italic) t = t.slice(1);
    const i = t.indexOf(TAG);
    return i < 0 ? { word: t, strongs: [], italic, red } : { word: t.slice(0, i), strongs: t.slice(i + 1).split(","), italic, red };
  });
}
/** A chapter's verses as styled words: Strong's numbers, supplied words in italics, words of Christ. */
export async function markup(b: number, c: number): Promise<Token[][]> {
  return ((await load<string[][]>(`read/${b}`))[c - 1] ?? []).map(parseTokens);
}

/** Verses by id, in the order given; unknown ids are skipped. */
export async function verses(ids: number[]): Promise<Verse[]> {
  const byBook = new Set(ids.map(bookOf));
  if (!allText && byBook.size <= 2) {
    // Only a book or two needed: use the reader's files instead of waiting for the whole Bible.
    const got = new Map<number, string[][]>();
    for (const b of byBook) if (book(b)) got.set(b, await load<string[][]>(`read/${b}`));
    return ids.flatMap((id) => {
      const raw = got.get(bookOf(id))?.[chapterOf(id) - 1]?.[verseOf(id) - 1];
      return raw === undefined ? [] : [toVerse(id, parseTokens(raw).map((t) => t.word).join(" "))];
    });
  }
  const text = await wholeText();
  return ids.flatMap((id) => {
    const first = firstVerse.get(Math.floor(id / 1000));
    const v = verseOf(id);
    return first === undefined || v < 1 || v > verseCount(bookOf(id), chapterOf(id)) ? [] : [toVerse(id, text[first + v - 1])];
  });
}
export const verse = async (id: number): Promise<Verse | null> => (await verses([id]))[0] ?? null;
export const chapter = (b: number, c: number) => verses(Array.from({ length: verseCount(b, c) }, (_, i) => verseId(b, c, i + 1)));

/** Bookmarks: verse 0 is a whole chapter, shown with its first verse. */
export async function bookmarkVerses(ids: number[]): Promise<Verse[]> {
  const list = await verses(ids.map((id) => (verseOf(id) === 0 ? id + 1 : id)));
  return list.map((v, i) => (verseOf(ids[i]) === 0 ? { ...v, id: ids[i], verse: 0 } : v));
}

const esc = (s: string) => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

/** Words match as prefixes; text in quotes matches as a phrase. */
export async function search(raw: string, testament: number, limit = 1000): Promise<Verse[]> {
  const tests: RegExp[] = [];
  for (const m of raw.matchAll(/"([^"]+)"|([^\s"]+)/g)) {
    if (m[1]?.trim()) {
      const w = m[1].split(/[^\p{L}\p{N}']+/u).filter(Boolean).map(esc);
      if (w.length) tests.push(new RegExp(`(?<![\\p{L}\\p{N}])${w.join("[^\\p{L}\\p{N}]+")}(?![\\p{L}\\p{N}])`, "iu"));
    } else {
      const w = (m[2] ?? "").replace(/[^\p{L}\p{N}']/gu, "");
      if (w) tests.push(new RegExp(`(?<![\\p{L}\\p{N}])${esc(w)}`, "iu"));
    }
  }
  if (!tests.length) return [];
  const text = await wholeText(), ids = verseIds(), out: Verse[] = [];
  const lo = testament === 1 ? 40_000_000 : 0, hi = testament === 0 ? 40_000_000 : Infinity;
  for (let i = 0; i < text.length && out.length < limit; i++) {
    if (ids[i] >= lo && ids[i] < hi && tests.every((t) => t.test(text[i]))) out.push(toVerse(ids[i], text[i]));
  }
  return out;
}

/** Every verse containing an exact English word. */
export async function wordVerses(word: string): Promise<Verse[]> {
  const w = word.toLowerCase().replace(/[^a-z']/g, "");
  if (!w) return [];
  const rx = new RegExp(`\\b${esc(w)}\\b`, "i");
  const text = await wholeText(), ids = verseIds();
  return text.flatMap((t, i) => (rx.test(t) ? [toVerse(ids[i], t)] : []));
}

const DAILY = `43003016 19023001 20003005 23040031 45008028 50004013 24029011 6001009 19046001 40011028 45012002 49002008
58011001 19119105 46013013 48005022 43014006 62001009 19027001 23041010 40006033 45005008 47005017 55001007 19037004 25003022
43016033 59001005 50004006 19091001 40005016 45010009 19034008 20018010 43001001 58004016 19118024 23026003 51003023 60005007
44001008 5031006 19139014 40028019 45015013 43015013 33006008 19121001 49006010 66021004 19103001 41010027 52005018 20016003
42001037 19016011 18019025 43011025 54006012 19051010`.split(/\s+/).map(Number);
export const epochDay = (d = new Date()) => Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / 86_400_000);
export const verseOfTheDay = () => verse(DAILY[epochDay() % DAILY.length]);

// ------------------------------------------------------------------ study data

export async function words(b: number, c: number, v: number): Promise<Word[]> {
  const w = (await load<any>(`words/${b}/${c}`))[v] ?? [];
  return w.map((x: string[]) => ({ original: x[0], translit: x[1], gloss: x[2], strong: x[3], morph: x[4] }));
}

export const baseStrong = (s: string) => {
  const m = /^([HG])(\d+)/.exec(s.toUpperCase());
  return m ? m[1] + m[2].padStart(4, "0").slice(0, 4) : s;
};
export const shortStrong = (s: string) => s[0] + s.slice(1).replace(/^0+/, "");

export async function lexicon(strong: string): Promise<LexEntry | null> {
  if (!/^[HG]\d/.test(strong)) return null;
  const group = await shard<Record<string, string[]>>(`lex/${strong.slice(0, 3)}`);
  const key = [strong, baseStrong(strong)].find((k) => group[k]);
  if (!key) return null;
  const [lemma, translit, morph, gloss, definition] = group[key];
  return { strong: key, lemma, translit, morph, gloss, definition };
}
export const occurrences = async (strong: string): Promise<number[]> =>
  (await shard<Record<string, number[]>>(`occurs/${strong.slice(0, 3).replace(/[^A-Za-z0-9]/g, "_")}`))[strong] ?? [];

/** How the KJV translated a Strong's number, and every verse where it occurs. */
export async function strongsConcordance(strong: string): Promise<{ renderings: [string, number][]; hits: Hit[]; total: number }> {
  const s = baseStrong(strong);
  const d = (await shard<Record<string, { w: string[]; v: number[] }>>(`strongs/${s.slice(0, 3)}`))[s];
  if (!d) return { renderings: [], hits: [], total: 0 };
  const n = new Map<string, number>(), hits = new Map<number, Hit>();
  for (let i = 0; i < d.v.length; i += 2) {
    const w = d.w[d.v[i + 1]];
    if (w) n.set(w, (n.get(w) ?? 0) + 1);
    const h = hits.get(d.v[i]) ?? { id: d.v[i], words: new Set<string>() };
    if (w) h.words.add(w);
    hits.set(d.v[i], h);
  }
  const renderings = [...n].sort((a, b) => b[1] - a[1]);
  return { renderings, hits: [...hits.values()], total: renderings.reduce((a, r) => a + r[1], 0) };
}

/** Strong's numbers behind an English word, most used first. */
export async function strongsForWord(word: string): Promise<[string, number][]> {
  const w = word.toLowerCase();
  const list = (await shard<Record<string, any[]>>(`english/${/^[a-z]/.test(w) ? w[0] : "_"}`))[w] ?? [];
  return Array.from({ length: list.length / 2 }, (_, i) => [list[i * 2], list[i * 2 + 1]]);
}

let vocabList: Vocab[] | undefined;
export async function vocabulary(): Promise<Vocab[]> {
  vocabList ??= (await load<any[][]>("vocab")).map(([word, count, verses]) => ({ word, count, verses }));
  return vocabList;
}
export const vocabWord = async (w: string) => (await vocabulary()).find((v) => v.word === w.toLowerCase());

export async function searchLexicon(raw: string, limit = 150): Promise<Omit<LexEntry, "morph" | "definition">[]> {
  const q = raw.trim().toLowerCase();
  if (!q) return [];
  const list = (await load<string[][]>("lexicon")).map(([strong, lemma, translit, gloss]) => ({ strong, lemma, translit, gloss }));
  const num = /^([hg])\s*0*(\d{1,4})$/.exec(q);
  if (num) return list.filter((e) => e.strong === num[1].toUpperCase() + num[2].padStart(4, "0"));
  const plain = (s: string) => s.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase();
  const pq = plain(q);
  return list
    .filter((e) => e.gloss.toLowerCase().includes(q) || plain(e.translit).includes(pq) || e.lemma.includes(raw.trim()))
    .sort((a, b) => +b.gloss.toLowerCase().startsWith(q) - +a.gloss.toLowerCase().startsWith(q) || a.gloss.length - b.gloss.length)
    .slice(0, limit);
}

export async function crossRefs(id: number): Promise<CrossRef[]> {
  const r = (await load<Record<string, number[]>>(`xrefs/${bookOf(id)}`))[id] ?? [];
  return Array.from({ length: r.length / 3 }, (_, i) => ({ start: r[i * 3], end: r[i * 3 + 1], votes: r[i * 3 + 2] }));
}

// ------------------------------------------------------------------ other versions

interface Diff { version: number; id: number; words: string[]; missing: boolean; text: string }
let diffs: Diff[] | undefined;
async function changesList(): Promise<Diff[]> {
  diffs ??= (await load<any[][]>("changes")).map(([version, id, w, miss, text]) => ({ version, id, words: w ? w.split(",") : [], missing: miss === 1, text }));
  return diffs;
}
export async function altVerses(version: number, ids: number[]): Promise<Map<number, AltVerse>> {
  const out = new Map<number, AltVerse>();
  const known = new Map((await changesList()).filter((d) => d.version === version).map((d) => [d.id, d]));
  for (const id of ids) {
    const d = known.get(id);
    const text = d ? d.text : (await load<Record<string, string>>(`alt/${version}/${bookOf(id)}`))[id] ?? "";
    out.set(id, { id, text, dropped: d?.words ?? [], missing: d?.missing || !text.trim() });
  }
  return out;
}
/** Verses where a version leaves out a KJV key word; "" means whole verses left out. */
export const changes = async (version: number, word: string) =>
  (await changesList()).filter((d) => d.version === version && (word ? d.words.includes(word) : d.missing)).map((d) => d.id);
export async function changeCounts(version: number): Promise<Record<string, number>> {
  const out: Record<string, number> = {};
  for (const d of await changesList()) {
    if (d.version !== version) continue;
    if (d.missing) out[""] = (out[""] ?? 0) + 1;
    for (const w of d.words) out[w] = (out[w] ?? 0) + 1;
  }
  return out;
}

// ------------------------------------------------------------------ places, journeys, timeline

let placeList: Place[] | undefined;
export async function places(): Promise<Place[]> {
  placeList ??= (await load<any[][]>("places")).map((p) => ({ id: p[0], name: p[1], lat: p[2], lon: p[3], region: p[4], description: p[5], verses: p[6] }));
  return placeList;
}
const between = (list: number[], lo: number, hi: number) => list.some((v) => v >= lo && v <= hi);
export const placesForVerse = async (id: number) => (await places()).filter((p) => p.verses.includes(id));
export const placesForChapter = async (b: number, c: number) =>
  (await places()).filter((p) => between(p.verses, verseId(b, c, 0), verseId(b, c, 999)));
export async function versesWithPlaces(b: number, c: number): Promise<Set<number>> {
  const lo = verseId(b, c, 0), out = new Set<number>();
  for (const p of await places()) for (const v of p.verses) if (v >= lo && v < lo + 1000) out.add(verseOf(v));
  return out;
}
export async function placesNamed(text: string): Promise<Place[]> {
  return (await places()).filter((p) => p.name.length > 2 && new RegExp(`\\b${esc(p.name)}\\b`, "i").test(text))
    .sort((a, b) => b.name.length - a.name.length).slice(0, 4);
}

let journeyList: Journey[] | undefined;
export async function journeys(): Promise<Journey[]> {
  journeyList ??= (await load<any[][]>("journeys")).map((j) => ({
    id: j[0], name: j[1], about: j[2], color: j[3], start: j[4], end: j[5], verse: j[6],
    stops: j[7].map((s: any[]) => ({ seq: s[0], name: s[1], lat: s[2], lon: s[3], verse: s[4], place: s[5], note: s[6] })),
  }));
  return journeyList;
}
export async function journeysForChapter(b: number, c: number): Promise<Journey[]> {
  const lo = verseId(b, c, 0);
  return (await journeys()).filter((j) => between(j.stops.map((s) => s.verse), lo, lo + 999));
}

let timelineList: TimelineItem[] | undefined;
export async function timeline(): Promise<TimelineItem[]> {
  timelineList ??= (await load<any[][]>("timeline")).map((t) => ({
    id: t[0], kind: t[1], title: t[2], start: t[3], end: t[4], verse: t[5], place: t[6], note: t[7], tag: t[8],
    writtenStart: t[9], writtenEnd: t[10], runs: t[11],
  }));
  return timelineList;
}
/** Timeline items told between two verses. */
export const timelineFor = async (lo: number, hi: number) =>
  (await timeline()).filter((t) => t.runs.some((v, i) => i % 2 === 0 && v <= hi && v + t.runs[i + 1] - 1 >= lo));

/** Prophesied events have no dates: they are stored as years after FUTURE (the Lord's coming for his church). */
export const FUTURE = 10000;
export const ETERNITY = FUTURE + 1120;
export function yearLabel(y: number): string {
  if (y >= FUTURE - 1) return "Future";
  const n = Math.floor(y + 1e-6);
  return n <= 0 ? `${1 - n} BC` : `AD ${n}`;
}
export function spanLabel(start: number, end: number): string {
  if (start >= FUTURE - 1) return "Future";
  if (end >= FUTURE - 1) return `${yearLabel(start)} – future`;
  const a = Math.floor(start + 1e-6), b = Math.floor(end + 1e-6);
  if (b <= a) return yearLabel(start);
  if (b <= 0) return `${1 - a}–${1 - b} BC`;
  if (a > 0) return `AD ${a}–${b}`;
  return `${yearLabel(start)} – ${yearLabel(end)}`;
}

// ------------------------------------------------------------------ Webster's 1828

const key2 = (w: string) => (w.toLowerCase() + "_").slice(0, 2).replace(/[^a-z0-9]/g, "_");
const heads = () => load<{ words: string[]; first: number[] }>("webster/heads");
export async function webster(word: string): Promise<Sense[]> {
  const w = word.toLowerCase();
  const list = (await shard<Record<string, any[][]>>(`webster/${key2(w)}`))[w] ?? [];
  return list.map(([pos, etym, sense, def]) => ({ pos, etym, sense, def }));
}
let headSet: Set<string> | undefined;
/** The dictionary headword for a word as the KJV has it (abaseth -> abase). */
export async function websterWord(raw: string): Promise<string | null> {
  const w = raw.toLowerCase().replace(/[^\p{L}-]/gu, "");
  if (!w) return null;
  headSet ??= new Set((await heads()).words);
  const tries = [w];
  const root = (await load<Record<string, string>>("webster/forms"))[w];
  if (root) tries.push(root);
  for (const [suf, rep] of [["eth", ""], ["eth", "e"], ["est", ""], ["est", "e"], ["ed", ""], ["ed", "e"], ["ies", "y"], ["es", ""], ["s", ""], ["ing", ""], ["ing", "e"]]) {
    if (w.endsWith(suf) && w.length > suf.length + 2) tries.push(w.slice(0, -suf.length) + rep);
  }
  return tries.find((t) => headSet!.has(t)) ?? null;
}
/** Headwords starting with the query, or, failing that or for several words, ones whose definitions contain them all. */
export async function websterSearch(raw: string, limit = 200): Promise<string[]> {
  const q = raw.trim().toLowerCase();
  if (!q) return [];
  const { words: list, first } = await heads();
  if (!q.includes(" ")) {
    const hits: string[] = [];
    for (const w of list) if (w.startsWith(q) && hits.push(w) >= limit) break;
    if (hits.length) return hits;
  }
  const terms = (q.match(/[a-z0-9]+/g) ?? []).filter((t) => t.length > 1);
  if (!terms.length) return [];
  let ids: Set<number> | undefined;
  for (const t of terms) {
    const deltas = (await shard<Record<string, number[]>>(`webster/index/${key2(t)}`))[t] ?? [];
    let n = 0;
    const got = deltas.map((d) => (n += d));
    ids = new Set(ids ? got.filter((i) => ids!.has(i)) : got);
  }
  const out = new Set<string>();
  for (const id of ids!) {
    let lo = 0, hi = first.length - 1;
    while (lo < hi) { const mid = (lo + hi + 1) >> 1; if (first[mid] <= id) lo = mid; else hi = mid - 1; }
    out.add(list[lo]);
    if (out.size >= limit) break;
  }
  return [...out];
}
