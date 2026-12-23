import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import { ETERNITY, FUTURE, idLabel, spanLabel, timeline, verse, yearLabel, type TimelineItem } from "../data";
import { route } from "../router";
import { colors, dark, reducedMotion, threeD } from "../theme";
import { EVIL, HISTORY_END, RIGHT, TimelineChart } from "../timeline-chart";
import { Btn, Chip, Chips, cx, Empty, go, Growing, IconButton, openVerse, Problem, SearchField, Sheet, Spinner, Tabs, to, TopBar, useAsync } from "../ui";

const KINDS: Record<string, string> = { era: "Era", event: "Event", person: "Lifetime", judah: "King of Judah", israel: "King of Israel", united: "King of all Israel", prophet: "Prophet", dispensation: "Dispensation", book: "Book of the Bible" };
/** "40 years", "3 months", "" for a single day. */
function lengthLabel(t: TimelineItem): string {
  const y = t.end - t.start;
  if (t.end >= ETERNITY - 1) return "for ever";
  if (t.start < FUTURE - 1 && t.end >= FUTURE - 1) return "";
  return y >= 1.5 ? `${Math.round(y)} years` : y >= 0.95 ? "1 year" : y >= 1.5 / 12 ? `${Math.round(y * 12)} months` : "";
}
const about = (t: TimelineItem) => [spanLabel(t.start, t.end), lengthLabel(t), t.verse ? idLabel(t.verse) : ""].filter(Boolean).join(" · ");
type Pick = (t: TimelineItem) => void;

export function Timeline() {
  const { data: all, error, retry } = useAsync(timeline, []);
  const q = route.value.query;
  const [tab, setTab] = useState(+(q.get("tab") ?? 0));
  const [open, setOpen] = useState<TimelineItem | null>(null);
  const [focus, setFocus] = useState<TimelineItem | null>(null);
  useEffect(() => { const t = all?.find((x) => x.id === +(q.get("item") ?? 0)); if (t) { setFocus(t); setOpen(t); } }, [all]);
  return (
    <div class="full-page">
      <div class="full-head">
        <TopBar title="Bible timeline" sub="Dates after Ussher, as printed in older KJV Bibles" actions={<IconButton icon="route" label="Journeys on the map" onClick={() => go(to.journeys())} />} />
        <Tabs value={tab} onChange={setTab} options={["Chart", "Events", "Kings and prophets", "Books"]} />
      </div>
      {error ? <Problem error={error} retry={retry} /> : !all ? <Spinner /> : tab === 0 ? <Chart all={all} focus={focus} onPick={setOpen} /> : (
        <div class="full-scroll"><div class="page">{tab === 1 ? <Events all={all} onPick={setOpen} /> : tab === 2 ? <Kings all={all} onPick={setOpen} /> : <BookList all={all} onPick={setOpen} />}</div></div>
      )}
      {open && <Sheet label={open.title} onClose={() => setOpen(null)}><ItemSheet t={open} onChart={() => { setFocus({ ...open }); setOpen(null); setTab(0); }} /></Sheet>}
    </div>
  );
}

function Chart({ all, focus, onPick }: { all: TimelineItem[]; focus: TimelineItem | null; onPick: Pick }) {
  const host = useRef<HTMLDivElement>(null), chart = useRef<TimelineChart | null>(null), chips = useRef<HTMLDivElement>(null);
  const [view, setView] = useState({ label: "", era: 0 });
  const scheme = colors.value, isDark = dark.value, deep = threeD.value, still = reducedMotion.value;
  useEffect(() => {
    const c = new TimelineChart(host.current!, all, scheme, isDark, deep, still);
    chart.current = c;
    c.onPick = onPick;
    c.onView = (label, era) => setView((v) => (v.label === label && v.era === era ? v : { label, era }));
    if (focus) c.setFocus(focus);
    document.fonts.load('600 13px "Inter"').then(() => c.draw());
    return () => c.destroy();
  }, [all, scheme, isDark, deep, still]);
  useEffect(() => { if (focus) chart.current?.setFocus(focus); }, [focus]);
  // Keep the era in the middle of the chart in view among the chips.
  useEffect(() => {
    const row = chips.current?.firstElementChild, on = row?.querySelector<HTMLElement>(".on");
    if (row && on) row.scrollTo({ left: on.offsetLeft - row.clientWidth / 2 + on.offsetWidth / 2, behavior: still ? "auto" : "smooth" });
  }, [view.era]);
  return (
    <>
      <div ref={chips} class="era-chips"><Chips label="Jump to">
        <Chip onClick={() => chart.current?.showAll(false)}>All</Chip><Chip onClick={() => chart.current?.showAll(true)}>Bible history</Chip>
        {all.filter((t) => t.kind === "era").map((e) => <Chip on={view.era === e.id} onClick={() => chart.current?.showEra(e.id)}>{e.title}</Chip>)}
      </Chips></div>
      <div class="chart" ref={host}>
        <p class="chart-note">{view.label}</p>
        <div class="float-btns"><IconButton icon="add" label="Zoom in" onClick={() => chart.current?.zoomBy(2.5)} /><IconButton icon="remove" label="Zoom out" onClick={() => chart.current?.zoomBy(0.4)} /></div>
      </div>
    </>
  );
}

function ItemSheet({ t, onChart }: { t: TimelineItem; onChart: () => void }) {
  const { data: v } = useAsync(async () => (t.verse ? verse(t.verse) : null), [t], true);
  const len = lengthLabel(t), right = t.tag === "right";
  return (
    <>
      <b class="accent small">{KINDS[t.kind] ?? t.kind}</b>
      <h2>{t.title}</h2>
      <p class="muted">{spanLabel(t.start, t.end)}{len && t.kind !== "book" && ` · ${len}`}</p>
      {(right || t.tag === "evil") && <p class="verdict" style={{ "--tint": right ? RIGHT : EVIL }}>{right ? "Did that which was right in the sight of the LORD" : "Did evil in the sight of the LORD"}</p>}
      {t.kind === "book" ? (
        <><dl class="facts"><dt>Written</dt><dd>{spanLabel(t.writtenStart, t.writtenEnd)}</dd><dt>Takes place</dt><dd>{spanLabel(t.start, t.end)}</dd><dt>Writer</dt><dd>{t.note}</dd></dl><p class="muted small">Traditional dates. Book dates are approximate.</p></>
      ) : t.note && <p>{t.note}</p>}
      {v && <button type="button" class="card" onClick={() => openVerse(v.id)}><span><b class="ref">{idLabel(v.id)}</b>{v.text}</span></button>}
      <div class="chips wrap">
        {t.verse > 0 && <Btn kind="filled" icon="read" onClick={() => openVerse(t.verse)}>Read</Btn>}
        {t.place > 0 && <Btn kind="tonal" icon="place" onClick={() => go(to.map({ place: t.place }))}>Map</Btn>}
        <Btn kind="outlined" icon="timeline" onClick={onChart}>Show on chart</Btn>
      </div>
    </>
  );
}

function Events({ all, onPick }: { all: TimelineItem[]; onPick: Pick }) {
  const [query, setQuery] = useState("");
  const events = useMemo(() => all.filter((t) => t.kind === "event" || t.kind === "person").sort((a, b) => a.start - b.start), [all]);
  const eras = all.filter((t) => t.kind === "era");
  const q = query.trim().toLowerCase();
  const shown = events.filter((t) => !q || `${t.title}\n${t.note}`.toLowerCase().includes(q));
  const eraOf = (t: TimelineItem) => eras.filter((e) => e.start <= t.start + 1e-6).at(-1);
  return (
    <>
      <SearchField value={query} onChange={setQuery} placeholder={`Search ${events.length} events`} />
      {!shown.length && <Empty icon="timeline">No events match “{query}”.</Empty>}
      <Growing items={shown} resetKey={q} render={(t, i) => {
        const era = eraOf(t);
        return (
          <div key={t.id}>
            {era && (i === 0 || eraOf(shown[i - 1]) !== era) && <button type="button" class="era-head" onClick={() => onPick(era)}>{era.title} <small>{spanLabel(era.start, era.end)}</small></button>}
            <button type="button" class="event-row" onClick={() => onPick(t)}><small>{yearLabel(t.start)}</small><span><b>{t.title}</b><small>{[t.verse ? idLabel(t.verse) : "", lengthLabel(t)].filter(Boolean).join(" · ")}</small></span></button>
          </div>
        );
      }} />
    </>
  );
}

function Kings({ all, onPick }: { all: TimelineItem[]; onPick: Pick }) {
  const [filter, setFilter] = useState(0);
  const sets = [["judah", "israel", "united", "prophet"], ["judah", "united"], ["israel", "united"], ["prophet"]];
  const shown = all.filter((t) => sets[filter].includes(t.kind)).sort((a, b) => a.start - b.start);
  return (
    <>
      <Chips label="Show">{["All", "Judah", "Israel", "Prophets"].map((n, i) => <Chip on={filter === i} onClick={() => setFilter(i)}>{n}</Chip>)}</Chips>
      {filter < 3 && <p class="legend"><i style={{ background: RIGHT }} />Did right<i style={{ background: EVIL }} />Did evil</p>}
      <div class="cards">{shown.map((t) => (
        <button type="button" key={t.id} class="card tilt marked king" style={{ "--mark": t.kind === "prophet" ? "var(--primary)" : t.tag === "right" ? RIGHT : t.tag === "evil" ? EVIL : "var(--outline)" }} onClick={() => onPick(t)}>
          <b>{t.title}</b> <small>{KINDS[t.kind]}</small><small class="line2">{about(t)}</small>
          {(t.tag === "right" || t.tag === "evil") && <small class="line2">Did {t.tag} in the sight of the LORD</small>}
        </button>
      ))}</div>
    </>
  );
}

function BookList({ all, onPick }: { all: TimelineItem[]; onPick: Pick }) {
  const [order, setOrder] = useState(0);
  const books = useMemo(() => {
    const n = (t: TimelineItem) => +t.tag;
    return all.filter((t) => t.kind === "book").sort((a, b) => (order === 0 ? a.writtenStart - b.writtenStart : order === 1 ? a.start - b.start : 0) || n(a) - n(b));
  }, [all, order]);
  const x = (y: number) => Math.min(100, Math.max(0, ((y + 4010) / (HISTORY_END + 4010)) * 100));
  const bar = (a: number, b: number, cls: string) => <i class={cls} style={{ left: `${x(a)}%`, width: `max(4px, ${x(b) - x(a)}%)` }} />;
  return (
    <>
      <Chips label="Order">{["When written", "When it happened", "Bible order"].map((n, i) => <Chip on={order === i} onClick={() => setOrder(i)}>{n}</Chip>)}</Chips>
      <p class="legend"><i class="wrote" />Written<i class="told" />The time it tells of</p>
      <div class="verses">{books.map((t) => (
        <button type="button" key={t.id} class={cx("card", "book-time")} onClick={() => onPick(t)}>
          <span class="row"><b class="grow">{t.title}</b><small>Written {spanLabel(t.writtenStart, t.writtenEnd)}</small></span>
          <small>Takes place {spanLabel(t.start, t.end)} · {t.note}</small>
          <span class="track">{bar(t.start, t.end, "told")}{bar(t.writtenStart, t.writtenEnd, "wrote")}<u style={{ left: `${x(0)}%` }} /></span>
        </button>
      ))}</div>
    </>
  );
}
