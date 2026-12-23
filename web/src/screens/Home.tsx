import { useEffect, useRef } from "preact/hooks";
import { chapter, idLabel, refLabel, verseId, verseOfTheDay, verses } from "../data";
import { Icon, type IconName } from "../icons";
import { behind, behindLabel, dayLabel, finished, nextDay, toRef, type Plan } from "../plans";
import { highlights, notes, plans, position, setDayDone, settings } from "../store";
import { colors, dark, fontCss, hasWebGL, reducedMotion, threeD } from "../theme";
import { Btn, go, IconButton, openVerse, shareText, to, useAsync } from "../ui";

const greeting = (h: number) => (h >= 5 && h < 12 ? "Good morning" : h >= 12 && h < 17 ? "Good afternoon" : "Good evening");

function Scene({ onOpen, api }: { onOpen: () => void; api: { current: { enter(): void } | null } }) {
  const host = useRef<HTMLDivElement>(null);
  const { book: b, chapter: c } = position.value, { font } = settings.value, scheme = colors.value, isDark = dark.value, still = reducedMotion.value;
  useEffect(() => {
    let book: { enter(): void; destroy(): void } | undefined, live = true;
    const family = fontCss(font);
    Promise.all([
      import("../three/home-book"), chapter(b, c),
      document.fonts.load(`400 38px ${family}`), document.fonts.load("600 64px Lora"),
    ]).then(([{ homeBook }, list]) => {
      if (!live) return;
      book = homeBook(host.current!, { text: { book: refLabel(b, c).replace(/ \d+$/, ""), chapter: c, verses: list.map((v) => v.text), font: family }, colors: scheme, dark: isDark, still, onOpen });
      api.current = book;
      host.current!.classList.add("ready");
    }).catch(() => {});
    return () => { live = false; api.current = null; book?.destroy(); };
  }, [b, c, font, scheme, isDark, still]);
  return <div class="home-scene" ref={host} onClick={() => (api.current ? api.current.enter() : onOpen())} />;
}

function TodayReading({ p }: { p: Plan }) {
  const day = nextDay(p), late = behind(p), first = toRef(p.days[day][0]);
  return (
    <div class="card today tilt">
      <button type="button" class="card-hit grow" onClick={() => go(`plan/${p.id}`)}>
        <small>{p.name} · Day {day + 1} of {p.days.length}</small><b>{dayLabel(p.days[day])}</b>
        {late > 0 && <small class="late">{behindLabel(late)}</small>}
      </button>
      <IconButton icon="read" label="Read" class="tonal" onClick={() => openVerse(verseId(first.book, first.chapter, 0))} />
      <IconButton icon="check" label="Mark read" class="filled" onClick={() => setDayDone(p.id, day, true)} />
    </div>
  );
}

export function Home() {
  const pos = position.value, now = new Date();
  const api = useRef<{ enter(): void } | null>(null);
  const read = () => go(to.read(pos.book, pos.chapter));
  const show3d = threeD.value && hasWebGL();
  const { data: v } = useAsync(verseOfTheDay, []);
  const { data: recent } = useAsync(() => verses(highlights.value.slice(0, 5).map((h) => h[0])), [highlights.value]);
  const active = plans.value.filter((p) => !finished(p)).slice(0, 2);
  const label = refLabel(pos.book, pos.chapter);
  const count = (n: number, one: string) => (n ? `${one} (${n})` : one);
  const tiles: [IconName, string, string][] = [
    ["books", "Books", "books"], ["timeline", "Timeline", to.timeline()], ["map", "Bible atlas", to.map()], ["route", "Journeys", to.journeys()],
    ["translate", "Hebrew & Greek", to.words(verseId(pos.book, pos.chapter, pos.verse))],
    ["calendar", plans.value.length ? count(plans.value.length, "Plans") : "Reading plans", "plans"],
    ["note", count(notes.value.length, "Notes"), "notes"], ["bookmarks", "Bookmarks", "saved?tab=0"],
  ];
  const colorOf = new Map(highlights.value);
  return (
    <div class="home">
      <section class={show3d ? "hero" : "hero no-scene"}>
        <div class="hero-text">
          <p>{now.toLocaleDateString("en-US", { weekday: "long", month: "long", day: "numeric" })}</p>
          <h1>{greeting(now.getHours())}</h1>
          <Btn kind="filled" icon="read" onClick={() => (api.current ? api.current.enter() : read())}>Continue reading {label}</Btn>
        </div>
        <IconButton icon="info" label="About" class="about" onClick={() => go("about")} />
        {show3d && <Scene onOpen={read} api={api} />}
      </section>
      <div class="home-grid">
        <div class="stack">
          {v && (
            <div class="votd tilt">
              <button type="button" class="card-hit" onClick={() => openVerse(v.id)}>
                <span class="votd-head"><Icon name="sun" size={18} />Verse of the day</span>
                <q>{v.text}</q>
              </button>
              <div class="row"><b class="grow">{idLabel(v.id)}</b>
                <IconButton icon="translate" label="Hebrew and Greek" class="tonal" onClick={() => go(to.words(v.id))} />
                <IconButton icon="share" label="Share" class="tonal" onClick={() => shareText(`“${v.text}”\n— ${idLabel(v.id)} (KJV)`)} />
              </div>
            </div>
          )}
          {active.length > 0 && <><h2 class="section">Today's reading</h2>{active.map((p) => <TodayReading p={p} key={p.id} />)}</>}
        </div>
        <div class="stack">
          <h2 class="section">Explore</h2>
          <div class="tiles">{tiles.map(([icon, name, addr]) => <button type="button" class="tile tilt" onClick={() => go(addr)}><Icon name={icon} /><span>{name}</span></button>)}</div>
        </div>
        {!!recent?.length && (
          <div class="stack wide"><h2 class="section">Recent highlights</h2>
            <div class="cards">{recent.map((r) => (
              <button type="button" class="card tilt marked" style={{ "--mark": `var(--hl-solid-${colorOf.get(r.id) ?? 0})` }} onClick={() => openVerse(r.id)}><b class="ref">{idLabel(r.id)}</b><span class="clamp3">{r.text}</span></button>
            ))}</div>
          </div>
        )}
      </div>
    </div>
  );
}
