/** Everything the reader saves (style, place, bookmarks, highlights, notes, plans), kept in this browser. */
import { signal, effect, type Signal } from "@preact/signals";
import { epochDay, type ChapterRef } from "./data";
import type { Plan } from "./plans";

export interface Settings {
  font: string; fontSize: number; lineHeight: number; letterSpacing: number; fontWeight: number; justify: boolean;
  layout: "verse" | "paragraph"; showVerseNumbers: boolean; verseSpacing: number; margin: number;
  themeMode: "system" | "light" | "dark"; palette: string; customColor: string; pureBlack: boolean;
  originalScale: number; showTranslit: boolean; dropCap: boolean; showStrongs: boolean; showItalics: boolean; redLetters: boolean;
  /** Website only: 3D scenes and motion, and whether the reader is a turning book or one scrolling page. */
  threeD: boolean; bookView: boolean;
}
export const DEFAULTS: Settings = {
  font: "literata", fontSize: 19, lineHeight: 1.65, letterSpacing: 0, fontWeight: 400, justify: false, layout: "verse",
  showVerseNumbers: true, verseSpacing: 6, margin: 20, themeMode: "system", palette: "parchment", customColor: "#7a5ea8", pureBlack: false,
  originalScale: 1.25, showTranslit: true, dropCap: true, showStrongs: false, showItalics: true, redLetters: true,
  threeD: true, bookView: true,
};
export interface Position { book: number; chapter: number; verse: number }
export interface Note { id: number; verseId: number; verseEnd: number; title: string; body: string; created: number; updated: number }

const PREFIX = "kjv.";
export const storageError = signal(false);

function saved<T>(key: string, initial: T, revive: (v: any) => T = (v) => v): Signal<T> {
  const read = () => {
    try {
      const raw = localStorage.getItem(PREFIX + key);
      return raw === null ? initial : revive(JSON.parse(raw));
    } catch { return initial; }
  };
  const s = signal<T>(read());
  let last = JSON.stringify(s.value), timer = 0;
  const write = () => {
    clearTimeout(timer);
    timer = 0;
    const text = JSON.stringify(s.value);
    if (text === last) return;
    try { localStorage.setItem(PREFIX + key, text); last = text; } catch { storageError.value = true; }
  };
  effect(() => { s.value; if (!timer) timer = window.setTimeout(write, 150); });
  addEventListener("pagehide", write);
  // Another tab changed it.
  addEventListener("storage", (e) => { if (e.key === PREFIX + key && e.newValue !== null) { last = e.newValue; s.value = read(); } });
  return s;
}

export const settings = saved<Settings>("settings", DEFAULTS, (v) => ({ ...DEFAULTS, ...v }));
export const position = saved<Position>("position", { book: 43, chapter: 1, verse: 1 });
/** [verse id, time] pairs, newest first. Verse 0 is a whole chapter. */
export const bookmarks = saved<[number, number][]>("bookmarks", []);
/** [verse id, color index] pairs, newest first. */
export const highlights = saved<[number, number][]>("highlights", []);
/** Most recently edited first. */
export const notes = saved<Note[]>("notes", []);
export const plans = saved<Plan[]>("plans", []);

export const set = (patch: Partial<Settings>) => { settings.value = { ...settings.value, ...patch }; };

export const isBookmarked = (id: number) => bookmarks.value.some((b) => b[0] === id);
export function addBookmarks(ids: number[]) {
  const now = Date.now();
  bookmarks.value = [...ids.map((id): [number, number] => [id, now]), ...bookmarks.value.filter((b) => !ids.includes(b[0]))];
}
export const removeBookmarks = (ids: number[]) => { bookmarks.value = bookmarks.value.filter((b) => !ids.includes(b[0])); };
export function toggleBookmarks(ids: number[]) {
  if (ids.every(isBookmarked)) removeBookmarks(ids);
  else addBookmarks(ids.filter((id) => !isBookmarked(id)));
}
export function setHighlight(ids: number[], color: number | null) {
  const rest = highlights.value.filter((h) => !ids.includes(h[0]));
  highlights.value = color === null ? rest : [...ids.map((id): [number, number] => [id, color]), ...rest];
}

export const newNoteId = () => Math.max(Date.now(), ...notes.value.map((n) => n.id + 1));
/** Creates or updates a note. An empty note is deleted. */
export function saveNote(id: number, verseId: number, verseEnd: number, title: string, body: string) {
  title = title.trim(); body = body.trimEnd();
  const old = notes.value.find((n) => n.id === id);
  const rest = notes.value.filter((n) => n.id !== id);
  const now = Date.now();
  notes.value = title || body ? [{ id, verseId, verseEnd, title, body, created: old?.created ?? now, updated: now }, ...rest] : rest;
}
export const deleteNote = (id: number) => { notes.value = notes.value.filter((n) => n.id !== id); };

export function addPlan(name: string, about: string, start: number, days: ChapterRef[][]): number {
  const id = Math.max(Date.now(), ...plans.value.map((p) => p.id + 1));
  plans.value = [...plans.value, { id, name, about, start, days: days.map((d) => d.map((c) => c.book * 1000 + c.chapter)), done: [] }];
  return id;
}
export const deletePlan = (id: number) => { plans.value = plans.value.filter((p) => p.id !== id); };
const patchPlan = (id: number, f: (p: Plan) => Partial<Plan>) => { plans.value = plans.value.map((p) => (p.id === id ? { ...p, ...f(p) } : p)); };
export const setDayDone = (id: number, day: number, done: boolean) =>
  patchPlan(id, (p) => ({ done: done ? [...new Set([...p.done, day])] : p.done.filter((d) => d !== day) }));
/** Moves the schedule so the first unread day is today. */
export const catchUp = (id: number) => patchPlan(id, (p) => {
  const next = p.days.findIndex((_, i) => !p.done.includes(i));
  return { start: epochDay() - (next < 0 ? p.days.length : next) };
});

// ------------------------------------------------------------------ backup

export const backup = () => JSON.stringify({
  app: "kjv-bible", format: 1, settings: settings.value, position: position.value,
  bookmarks: bookmarks.value, highlights: highlights.value, notes: notes.value, plans: plans.value,
}, null, 1);

/** Merges a backup into what is here: nothing already saved is removed. */
export function restore(text: string) {
  const b = JSON.parse(text);
  if (b?.app !== "kjv-bible" || ![b.bookmarks, b.highlights, b.notes, b.plans].every(Array.isArray)) throw new Error("This isn't a KJV Bible backup file.");
  const merge = <T,>(mine: T[], theirs: T[], key: (t: T) => number) => [...mine, ...theirs.filter((t) => !mine.some((m) => key(m) === key(t)))];
  bookmarks.value = merge(bookmarks.value, b.bookmarks, (x) => x[0]);
  highlights.value = merge(highlights.value, b.highlights, (x) => x[0]);
  notes.value = merge(notes.value, b.notes as Note[], (x) => x.id).sort((x, y) => y.updated - x.updated);
  plans.value = merge(plans.value, b.plans as Plan[], (x) => x.id);
  if (b.settings) set(b.settings);
}
