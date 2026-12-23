import { book, books, chapters, epochDay, verseCount, type Book, type ChapterRef } from "./data";

/** Days hold chapters as book * 1000 + chapter; start is the day number of day 1. */
export interface Plan { id: number; name: string; about: string; start: number; days: number[][]; done: number[] }

export const toRef = (n: number): ChapterRef => ({ book: Math.floor(n / 1000), chapter: n % 1000 });
export const doneCount = (p: Plan) => p.done.filter((d) => d < p.days.length).length;
export const finished = (p: Plan) => doneCount(p) >= p.days.length;
export function nextDay(p: Plan): number {
  const done = new Set(p.done), i = p.days.findIndex((_, d) => !done.has(d));
  return i < 0 ? p.days.length : i;
}
export const scheduledDay = (p: Plan) => epochDay() - p.start;
/** Days before today still unread. Today's reading doesn't count yet. */
export const behind = (p: Plan) => Math.max(0, Math.min(scheduledDay(p), p.days.length) - doneCount(p));
export const dateOf = (p: Plan, day: number) => { const d = new Date((p.start + day) * 86_400_000); return new Date(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()); };
export const behindLabel = (n: number) => (n === 1 ? "1 day behind" : `${n} days behind`);

/** "Genesis 1–3", "Genesis 50; Exodus 1–2". */
export function dayLabel(day: number[]): string {
  const parts: string[] = [];
  for (let i = 0; i < day.length; ) {
    let j = i;
    while (j + 1 < day.length && day[j + 1] === day[j] + 1) j++;
    const a = toRef(day[i]);
    parts.push(`${book(a.book)?.name} ${a.chapter}${j > i ? `–${toRef(day[j]).chapter}` : ""}`);
    i = j + 1;
  }
  return parts.join("; ");
}

const size = (c: ChapterRef) => verseCount(c.book, c.chapter);

/** Splits chapters, in order, into days of about equal length, so a long chapter can take a day to itself. */
export function spread(list: ChapterRef[], days: number): ChapterRef[][] {
  if (!list.length) return [];
  const n = Math.min(Math.max(days, 1), list.length);
  const total = list.reduce((a, c) => a + size(c), 0);
  const out: ChapterRef[][] = Array.from({ length: n }, () => []);
  let acc = 0, day = 0;
  list.forEach((c, i) => {
    const w = size(c);
    // Move on when this day has its share, but never leave later days empty.
    if (out[day].length && day < n - 1 && (acc + w / 2 > (total * (day + 1)) / n || list.length - i <= n - day - 1)) day++;
    out[day].push(c);
    acc += w;
  });
  return out.filter((d) => d.length);
}
/** Two lists read side by side each day. */
export const parallel = (a: ChapterRef[][], b: ChapterRef[][]) =>
  Array.from({ length: Math.max(a.length, b.length) }, (_, i) => [...(a[i] ?? []), ...(b[i] ?? [])]);

const of = (f: (b: Book) => boolean) => {
  const ids = new Set(books.filter(f).map((b) => b.id));
  return chapters.filter((c) => ids.has(c.book));
};
export const TEMPLATES: { title: string; about: string; build: () => ChapterRef[][] }[] = [
  { title: "Bible in a Year", about: "Genesis to Revelation in 365 days, about 85 verses a day.", build: () => spread(chapters, 365) },
  { title: "Old & New Testament", about: "A year of daily readings from both testaments side by side.", build: () => parallel(spread(of((b) => b.old), 365), spread(of((b) => !b.old), 365)) },
  { title: "New Testament in 90 Days", about: "Matthew to Revelation in three months.", build: () => spread(of((b) => !b.old), 90) },
  { title: "The Gospels in 30 Days", about: "Matthew, Mark, Luke and John in a month.", build: () => spread(of((b) => b.id >= 40 && b.id <= 43), 30) },
  { title: "Psalms & Proverbs", about: "Psalms and Proverbs in two months.", build: () => spread(of((b) => b.id === 19 || b.id === 20), 60) },
];
