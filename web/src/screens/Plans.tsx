import { useEffect, useRef, useState } from "preact/hooks";
import { book, books, chapters, epochDay, refLabel, verseCount, verseId } from "../data";
import { Icon } from "../icons";
import { behind, behindLabel, dateOf, dayLabel, doneCount, finished, nextDay, parallel, scheduledDay, spread, TEMPLATES, toRef, type Plan } from "../plans";
import { route } from "../router";
import { addPlan, catchUp, deletePlan, plans, setDayDone } from "../store";
import { back, Btn, Chip, Chips, Confirm, cx, Empty, go, Growing, IconButton, openVerse, Toggle, TopBar } from "../ui";

const short = (d: Date) => d.toLocaleDateString("en-US", { month: "short", day: "numeric" });
const long = (d: Date) => d.toLocaleDateString("en-US", { month: "long", day: "numeric", year: "numeric" });
const today = (add = 0) => { const d = new Date(); d.setDate(d.getDate() + add); return d; };
function status(p: Plan): string {
  if (finished(p)) return "Finished";
  const late = behind(p), next = nextDay(p), sched = scheduledDay(p);
  return late ? behindLabel(late) : next > sched + 1 ? "Ahead of schedule" : next > sched ? "Done for today" : "On track";
}

export function Plans() {
  const [starting, setStarting] = useState<(typeof TEMPLATES)[0] | null>(null);
  const mine = plans.value;
  return (
    <div class="page">
      <TopBar title="Reading plans" actions={<Btn kind="filled" icon="add" onClick={() => go("plan-new")}>Make your own</Btn>} />
      {mine.length > 0 && <><h2 class="section">Your plans</h2><div class="cards two">{mine.map((p) => (
        <button type="button" class="plan-card tilt" key={p.id} onClick={() => go(`plan/${p.id}`)}>
          <span class="row"><b class="grow">{p.name}</b><em>{Math.round((doneCount(p) / p.days.length) * 100)}%</em></span>
          <i class="progress"><i style={{ width: `${(doneCount(p) / p.days.length) * 100}%` }} /></i>
          {!finished(p) && <span>Day {nextDay(p) + 1} of {p.days.length}: {dayLabel(p.days[nextDay(p)])}</span>}
          <small class={cx(behind(p) > 0 && !finished(p) && "late")}>{status(p)}</small>
        </button>
      ))}</div></>}
      <h2 class="section">{mine.length ? "Start another plan" : "Start a plan"}</h2>
      <div class="cards two">
        {TEMPLATES.map((t) => <button type="button" class="card tilt nav-card" onClick={() => setStarting(t)}><span class="badge" style={{ "--tint": "var(--primary)" }}><Icon name="calendar" /></span><span class="grow"><b>{t.title}</b><small>{t.about}</small></span></button>)}
        <button type="button" class="card tilt nav-card" onClick={() => go("plan-new")}><span class="badge" style={{ "--tint": "var(--tertiary)" }}><Icon name="add" /></span><span class="grow"><b>Make your own</b><small>Choose the books, how many days or chapters a day, and when to start.</small></span></button>
      </div>
      {starting && <Confirm title={`Start ${starting.title}?`} action="Start" onClose={() => setStarting(null)} text={`${starting.about}\n\nDay 1 is today. You can mark days as read, and catch up any time if you fall behind.`}
        onYes={() => go(`plan/${addPlan(starting.title, starting.about, epochDay(), starting.build())}`)} />}
    </div>
  );
}

export function PlanPage() {
  const p = plans.value.find((x) => x.id === +(route.value.path[1] ?? 0));
  const [asking, setAsking] = useState(false);
  const list = useRef<HTMLDivElement>(null);
  if (!p) return <div class="page"><TopBar title="Reading plan" /><Empty icon="calendar">This plan has been deleted, or it's saved in another browser.</Empty></div>;
  const n = p.days.length, done = new Set(p.done), next = nextDay(p), late = behind(p), pct = doneCount(p) / n, over = finished(p);
  const read = (day: number[]) => { const r = toRef(day[0]); openVerse(verseId(r.book, r.chapter, 0)); };
  // Long plans open at the days around today's reading.
  const [from, setFrom] = useState(Math.max(0, next - 3));
  const rows = p.days.map((d, i) => [d, i] as const).slice(from);
  return (
    <div class="page">
      <TopBar title={p.name} sub={`Started ${long(dateOf(p, 0))}`} actions={<>
        {!over && scheduledDay(p) !== next && <IconButton icon="repeat" label={`Make today day ${next + 1}`} onClick={() => catchUp(p.id)} />}
        <IconButton icon="delete" label="Delete plan" onClick={() => setAsking(true)} />
      </>} />
      <div class="plan-head">
        <div class="ring" style={{ "--p": pct }} role="img" aria-label={`${Math.round(pct * 100)}% read`}><b>{Math.round(pct * 100)}%</b></div>
        <div class="grow"><h2>{doneCount(p)} of {n} days read</h2>
          <p class="muted">{over ? "Finished" : `Finish ${long(today(n - doneCount(p) - 1))} at one day a day`}</p>
          {late > 0 && !over && <div class="row"><span class="late">{behindLabel(late)}</span><Chip icon="repeat" onClick={() => catchUp(p.id)}>Catch up</Chip></div>}
        </div>
      </div>
      {p.about && <p class="muted">{p.about}</p>}
      {!over && (
        <div class="focus-verse"><small>Day {next + 1} · {short(dateOf(p, next))}</small><h2>{dayLabel(p.days[next])}</h2>
          <div class="chips wrap">{p.days[next].map((c) => { const r = toRef(c); return <Chip icon="read" onClick={() => openVerse(verseId(r.book, r.chapter, 0))}>{refLabel(r.book, r.chapter)}</Chip>; })}</div>
          <button type="button" class="btn filled" onClick={() => setDayDone(p.id, next, true)}><Icon name="check" size={18} />Mark day {next + 1} read</button>
        </div>
      )}
      <h2 class="section">All days</h2>
      {from > 0 && <Btn kind="tonal" onClick={() => setFrom(0)}>Show days 1 to {from}</Btn>}
      <div ref={list} class="days"><Growing items={rows} resetKey={from} render={([day, i]) => (
        <div class={cx("day", done.has(i) && "done", i === scheduledDay(p) && "today")} key={i}>
          <button type="button" role="checkbox" aria-checked={done.has(i)} aria-label={`Day ${i + 1} read`} onClick={() => setDayDone(p.id, i, !done.has(i))}><span>{done.has(i) && <Icon name="check" size={18} />}</span></button>
          <button type="button" class="grow" onClick={() => read(day)}><b>{dayLabel(day)}</b><small>Day {i + 1} · {short(dateOf(p, i))}{i === scheduledDay(p) && " · Today"}</small></button>
        </div>
      )} /></div>
      {asking && <Confirm title={`Delete ${p.name}?`} text="Your progress in this plan will be removed." action="Delete" onClose={() => setAsking(false)} onYes={() => { deletePlan(p.id); back(); }} />}
    </div>
  );
}

const SCOPES = ["Whole Bible", "Old Testament", "New Testament", "Choose books"];
export function PlanNew() {
  const [name, setName] = useState("");
  const [scope, setScope] = useState(0);
  const [picked, setPicked] = useState<number[]>([]);
  const [mixed, setMixed] = useState(false);
  const [byChapters, setByChapters] = useState(false);
  const [daysText, setDaysText] = useState("365");
  const [perText, setPerText] = useState("3");
  const [tomorrow, setTomorrow] = useState(false);
  useEffect(() => setMixed(false), [scope]);
  const chosen = books.filter((b) => (scope === 0 ? true : scope === 1 ? b.old : scope === 2 ? !b.old : picked.includes(b.id)));
  const ids = new Set(chosen.map((b) => b.id)), list = chapters.filter((c) => ids.has(c.book));
  const both = chosen.some((b) => b.old) && chosen.some((b) => !b.old);
  const per = Math.max(0, +perText), days = Math.min(list.length, byChapters ? (per ? Math.ceil(list.length / per) : 0) : Math.min(3650, +daysText));
  const total = list.reduce((a, c) => a + verseCount(c.book, c.chapter), 0), valid = list.length > 0 && days > 0;
  const start = () => {
    const isOld = (c: { book: number }) => book(c.book)!.old;
    const made = byChapters ? Array.from({ length: days }, (_, i) => list.slice(i * per, (i + 1) * per))
      : mixed && both ? parallel(spread(list.filter(isOld), days), spread(list.filter((c) => !isOld(c)), days)) : spread(list, days);
    const names = chosen.map((b) => b.name).join(", ");
    const title = name.trim() || `${scope < 3 ? SCOPES[scope] : chosen.length <= 3 ? names : "My reading plan"} in ${made.length} days`;
    const about = `${scope < 3 ? SCOPES[scope] : names}${mixed && both && !byChapters ? ", Old and New Testament each day" : ""}.`;
    go(`plan/${addPlan(title, about, epochDay() + (tomorrow ? 1 : 0), made)}`, { replace: true });
  };
  const digits = (s: string, n: number) => s.replace(/\D/g, "").slice(0, n);
  const flip = (id: number) => setPicked(picked.includes(id) ? picked.filter((x) => x !== id) : [...picked, id]);
  return (
    <div class="page-narrow plan-new">
      <TopBar title="Make a reading plan" />
      <label class="text-field">Name (optional)<input value={name} onInput={(e) => setName(e.currentTarget.value)} /></label>
      <h2 class="section">What to read</h2>
      <Chips wrap label="What to read">{SCOPES.map((s, i) => <Chip on={scope === i} onClick={() => setScope(i)}>{s}</Chip>)}</Chips>
      {scope === 3 && (
        <div class="card pick-books">
          <div class="row"><b class="grow">{picked.length} book{picked.length === 1 ? "" : "s"}</b><Btn onClick={() => setPicked([40, 41, 42, 43])}>Gospels</Btn><Btn onClick={() => setPicked(Array.from({ length: 13 }, (_, i) => 45 + i))}>Paul</Btn><Btn onClick={() => setPicked([])}>Clear</Btn></div>
          {[true, false].map((o) => <><h3>{o ? "Old Testament" : "New Testament"}</h3><Chips wrap>{books.filter((b) => b.old === o).map((b) => <Chip on={picked.includes(b.id)} onClick={() => flip(b.id)}>{b.name}</Chip>)}</Chips></>)}
        </div>
      )}
      <h2 class="section">How long</h2>
      <Chips wrap label="How to divide it"><Chip on={!byChapters} onClick={() => setByChapters(false)}>Number of days</Chip><Chip on={byChapters} onClick={() => setByChapters(true)}>Chapters a day</Chip></Chips>
      {byChapters ? (
        <div class="row wrap"><label class="text-field num">Chapters a day<input inputMode="numeric" value={perText} onInput={(e) => setPerText(digits(e.currentTarget.value, 3))} /></label><Chips wrap>{[1, 2, 3, 4, 5].map((n) => <Chip on={perText === String(n)} onClick={() => setPerText(String(n))}>{n}</Chip>)}</Chips></div>
      ) : (
        <>
          <div class="row wrap"><label class="text-field num">Days<input inputMode="numeric" value={daysText} onInput={(e) => setDaysText(digits(e.currentTarget.value, 4))} /></label><Chips wrap>{[30, 60, 90, 180, 365, 730].map((d) => <Chip on={daysText === String(d)} onClick={() => setDaysText(String(d))}>{d === 365 ? "1 year" : d === 730 ? "2 years" : `${d} days`}</Chip>)}</Chips></div>
          {both && <Toggle title="Old and New Testament each day" sub="Read both side by side instead of front to back" on={mixed} onChange={setMixed} />}
        </>
      )}
      <h2 class="section">Start</h2>
      <Chips label="Start"><Chip on={!tomorrow} onClick={() => setTomorrow(false)}>Today</Chip><Chip on={tomorrow} onClick={() => setTomorrow(true)}>Tomorrow</Chip></Chips>
      <div class="plan-bar"><p>{valid ? `${list.length} chapters over ${days} day${days === 1 ? "" : "s"} · about ${(list.length / days).toFixed(1)} chapters (${Math.floor(total / days)} verses) a day` : "Pick what to read and how long."}</p><Btn kind="filled" disabled={!valid} onClick={start}>Start plan</Btn></div>
    </div>
  );
}
