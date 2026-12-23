import type { ComponentType } from "preact";
import { useEffect, useState } from "preact/hooks";
import { init } from "./data";
import { Icon, type IconName } from "./icons";
import { direction, go, route } from "./router";
import { position, storageError } from "./store";
import { reducedMotion, threeD } from "./theme";
import { cx, Problem, Spinner, to, toast, useAsync } from "./ui";
import { Books } from "./screens/Books";
import { Concordance, CrossRefs, Lexicon, Strongs } from "./screens/Concordance";
import { Dictionary } from "./screens/Dictionary";
import { Home } from "./screens/Home";
import { NotePage, Notes } from "./screens/Notes";
import { PlanNew, PlanPage, Plans } from "./screens/Plans";
import { Reader } from "./screens/Reader";
import { Saved } from "./screens/Saved";
import { Search } from "./screens/Search";
import { Study } from "./screens/Study";
import { Fonts, Style } from "./screens/Style";
import { Changes, Compare, Defense, DefenseTopic } from "./screens/Versions";
import { Words } from "./screens/Words";
import { About } from "./screens/About";

/** Screens with big 3D or map code load it when first opened. */
function lazy(load: () => Promise<ComponentType>): ComponentType {
  let ready: ComponentType | undefined;
  return function Lazy() {
    const [, redraw] = useState(0);
    const [error, setError] = useState<Error>();
    const start = () => { setError(undefined); load().then((c) => { ready = c; redraw((n) => n + 1); }, setError); };
    useEffect(() => { if (!ready) start(); }, []);
    if (ready) { const C = ready; return <C />; }
    return error ? <Problem error={error} retry={start} /> : <Spinner />;
  };
}
const SCREENS: Record<string, [ComponentType, string]> = {
  "": [Home, "Home"], read: [Reader, "Read"], search: [Search, "Search"], study: [Study, "Study"], style: [Style, "Style"],
  books: [Books, "Books"], fonts: [Fonts, "Font"], saved: [Saved, "Saved"], concordance: [Concordance, "Concordance"], strongs: [Strongs, "Strong's"],
  lexicon: [Lexicon, "Lexicon"], xrefs: [CrossRefs, "Cross references"], words: [Words, "Hebrew and Greek"], compare: [Compare, "Compare"],
  defense: [Defense, "Defending the KJV"], changes: [Changes, "Changes"], dictionary: [Dictionary, "Webster's 1828"],
  plans: [Plans, "Reading plans"], plan: [PlanPage, "Reading plan"], "plan-new": [PlanNew, "New plan"], notes: [Notes, "Notes"], note: [NotePage, "Note"], about: [About, "About"],
  timeline: [lazy(() => import("./screens/Timeline").then((m) => m.Timeline)), "Timeline"],
  map: [lazy(() => import("./screens/Atlas").then((m) => m.Atlas)), "Bible atlas"],
  journeys: [lazy(() => import("./screens/Journeys").then((m) => m.Journeys)), "Journeys"],
  ask: [lazy(() => import("./screens/Ask").then((m) => m.Ask)), "Ask"],
};
/** Which tab a page belongs to, so the menu keeps its place. */
const HOME_TAB: Record<string, string> = { "": "", books: "read", read: "read", search: "search", style: "style", fonts: "style", about: "" };
const TABS: [string, string, IconName, IconName][] = [
  ["", "Home", "home", "home_f"], ["read", "Read", "read", "read_f"], ["search", "Search", "search", "search"],
  ["study", "Study", "study", "study_f"], ["style", "Style", "style", "style_f"],
];
/** The full-window screens, which manage their own scrolling. */
const FULL = new Set(["timeline", "map", "journeys", "ask"]);

/** Cards lean toward the pointer. */
function useTilt() {
  useEffect(() => {
    let last: HTMLElement | null = null;
    const move = (e: PointerEvent) => {
      const card = threeD.peek() && !reducedMotion.peek() && e.pointerType === "mouse" ? (e.target as Element).closest?.<HTMLElement>(".tilt") ?? null : null;
      if (last && last !== card) { last.style.removeProperty("--rx"); last.style.removeProperty("--ry"); }
      last = card;
      if (!card) return;
      const r = card.getBoundingClientRect();
      const x = (e.clientX - r.left) / r.width - 0.5, y = (e.clientY - r.top) / r.height - 0.5;
      const k = Math.min(1, 260 / r.width); // wide cards turn less
      card.style.setProperty("--rx", (-y * 11).toFixed(2) + "deg");
      card.style.setProperty("--ry", (x * 15 * k).toFixed(2) + "deg");
    };
    document.addEventListener("pointermove", move, { passive: true });
    return () => document.removeEventListener("pointermove", move);
  }, []);
}

export function App() {
  const { data: ready, error, retry } = useAsync(() => init().then(() => true), []);
  useTilt();
  const r = route.value, name = SCREENS[r.path[0] ?? ""] ? r.path[0] ?? "" : "";
  let [Screen, title] = SCREENS[name];
  if (name === "defense" && r.path[1]) Screen = DefenseTopic;
  useEffect(() => { document.title = name ? `${title} · KJV Bible` : "KJV Bible"; }, [name]);
  const tab = HOME_TAB[name] ?? "study";
  const open = (key: string) => go(key === "read" ? to.read(position.value.book, position.value.chapter) : key, { tab: true });
  return (
    <div class={cx("shell", "at-" + (name || "home"), FULL.has(name) && "full")}>
      <nav class="nav" aria-label="Main">
        <img src="./icon.png" alt="" width="40" height="40" />
        {TABS.map(([key, label, icon, iconOn]) => (
          <button type="button" class={tab === key ? "on" : ""} aria-current={tab === key ? "page" : undefined} onClick={() => open(key)}>
            <span><Icon name={tab === key ? iconOn : icon} /></span>{label}
          </button>
        ))}
      </nav>
      <main>
        {error ? <Problem error={error} retry={retry} /> : !ready ? <Spinner label="Opening the Bible" /> : (
          // The reader stays open while its chapter changes, so pages can turn.
          <div class={cx("view", "enter-" + direction.value)} key={name === "read" ? "read" : r.key + location.hash}><Screen /></div>
        )}
      </main>
      {storageError.value && <p class="banner" role="alert">This browser isn't letting the site save. New notes and bookmarks will be lost when you close it.</p>}
      <div class="toast" role="status" data-show={toast.value ? "" : undefined}>{toast.value}</div>
    </div>
  );
}
