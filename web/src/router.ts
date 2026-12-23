/** Addresses live after the "#", so links and the back button work on plain file hosting. */
import { signal } from "@preact/signals";
import { bookOf, chapterOf, verseOf } from "./data";
import { position } from "./store";

export interface Route { path: string[]; query: URLSearchParams; key: number }
function parse(): Route {
  const [p, q = ""] = location.hash.replace(/^#\/?/, "").split("?");
  return { path: p.split("/").filter(Boolean).map(decodeURIComponent), query: new URLSearchParams(q), key: history.state?.key ?? 0 };
}
if (history.state?.key === undefined) history.replaceState({ key: 0, depth: 0 }, "");
if (history.scrollRestoration) history.scrollRestoration = "manual";

export const route = signal<Route>(parse());
export const direction = signal<"forward" | "back" | "tab">("tab");
const scrolls = new Map<number, number>();
let depth: number = history.state?.depth ?? 0;
let lastKey: number = history.state?.key ?? 0;

export function go(to: string, opts: { replace?: boolean; tab?: boolean } = {}) {
  const hash = "#/" + to.replace(/^\/+/, "");
  if (hash === location.hash && !opts.replace) { window.scrollTo({ top: 0, behavior: "smooth" }); return; }
  scrolls.set(lastKey, window.scrollY);
  if (!opts.replace) depth++;
  lastKey = Date.now() + Math.random();
  history[opts.replace ? "replaceState" : "pushState"]({ key: lastKey, depth }, "", hash);
  direction.value = opts.tab ? "tab" : "forward";
  route.value = parse();
  window.scrollTo(0, 0);
}
/** Goes back inside the site, or home when this page was opened directly. */
export function back() {
  if (depth > 0) history.back();
  else go("", { replace: true });
}
addEventListener("popstate", (e) => {
  scrolls.set(lastKey, window.scrollY);
  if (!e.state) { history.replaceState({ key: Date.now(), depth: ++depth }, ""); direction.value = "forward"; }
  else { direction.value = e.state.depth < depth ? "back" : "forward"; depth = e.state.depth; }
  lastKey = history.state.key;
  route.value = parse();
  // Put the page back where it was, giving lists a moment to load.
  const y = scrolls.get(lastKey) ?? 0;
  let tries = 0;
  const settle = () => { window.scrollTo(0, y); if (Math.abs(window.scrollY - y) > 2 && tries++ < 40) setTimeout(settle, 25); };
  settle();
});
/** Changes the address without opening anything, for a reader turning pages. */
export function note(to: string) {
  history.replaceState(history.state, "", "#/" + to);
}

const q = (o: Record<string, string | number | undefined>) => {
  const s = new URLSearchParams();
  for (const [k, v] of Object.entries(o)) if (v) s.set(k, String(v));
  return s.size ? "?" + s : "";
};
export const to = {
  read: (b: number, c: number, v = 0) => `read/${b}/${c}${v ? "/" + v : ""}`,
  verse: (id: number) => to.read(bookOf(id), chapterOf(id), verseOf(id)),
  words: (id: number) => `words/${bookOf(id)}/${chapterOf(id)}/${Math.max(1, verseOf(id))}`,
  map: (o: { book?: number; chapter?: number; verse?: number; place?: number } = {}) => "map" + q(o),
  compare: (b: number, c: number, v = 0) => "compare" + q({ book: b, chapter: c, verse: v }),
  ask: (verse = 0, text = "") => "ask" + q({ verse, q: text }),
  note: (id = 0, verse = 0, end = 0) => "note" + q({ id, verse, end }),
  word: (w: string) => "concordance" + q({ word: w }),
  strongs: (s: string) => `strongs/${s}`,
  timeline: (item = 0) => "timeline" + q({ item }),
  journeys: (id = 0) => "journeys" + q({ id }),
};
export function openVerse(id: number) {
  position.value = { book: bookOf(id), chapter: chapterOf(id), verse: Math.max(1, verseOf(id)) };
  go(to.verse(id));
}
