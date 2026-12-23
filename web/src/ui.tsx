/** Pieces shared by every screen. */
import type { ComponentChildren, HTMLAttributes } from "preact";
import { useEffect, useLayoutEffect, useRef, useState } from "preact/hooks";
import { signal } from "@preact/signals";
import { book, idLabel, lexicon, shortStrong, strongsConcordance, type Verse } from "./data";
import { Icon, type IconName } from "./icons";
import { back, go, openVerse, to } from "./router";

type Kids = { children?: ComponentChildren };
export const cx = (...c: (string | false | null | undefined)[]) => c.filter(Boolean).join(" ");

/** Runs an async loader; keeps showing the old value while a new one loads, and offers a retry on failure. */
export function useAsync<T>(load: () => Promise<T>, deps: unknown[], fresh = false): { data: T | undefined; error: Error | undefined; loading: boolean; retry: () => void } {
  const [s, setS] = useState<{ data?: T; error?: Error; loading: boolean }>({ loading: true });
  const [n, setN] = useState(0);
  useEffect(() => {
    let live = true;
    setS((o) => ({ data: fresh ? undefined : o.data, loading: true }));
    load().then((data) => live && setS({ data, loading: false }), (error) => live && setS({ error, loading: false }));
    return () => { live = false; };
  }, [...deps, n]);
  return { data: s.data, error: s.error, loading: s.loading, retry: () => setN(n + 1) };
}
export function useDebounced<T>(value: T, ms: number): T {
  const [v, setV] = useState(value);
  useEffect(() => { const t = setTimeout(() => setV(value), ms); return () => clearTimeout(t); }, [value, ms]);
  return v;
}

export const Spinner = ({ label = "Loading" }: { label?: string }) => <div class="spinner" role="status" aria-label={label}><i /><i /><i /></div>;
export function Problem({ error, retry }: { error: Error; retry?: () => void }) {
  return (
    <div class="empty" role="alert">
      <Icon name="offline" size={44} />
      <p>{navigator.onLine ? "This page couldn't load. " + error.message : "You're offline, and this part hasn't been saved on this device yet."}</p>
      {retry && <button class="btn tonal" onClick={retry}>Try again</button>}
    </div>
  );
}
export const Empty = ({ icon, children }: { icon: IconName } & Kids) => <div class="empty"><Icon name={icon} size={48} /><p>{children}</p></div>;

export function TopBar({ title, sub, actions, onBack = back }: { title: ComponentChildren; sub?: ComponentChildren; actions?: ComponentChildren; onBack?: () => void }) {
  return (
    <header class="topbar">
      <IconButton icon="back" label="Back" onClick={onBack} />
      <div class="grow"><h1>{title}</h1>{sub && <p>{sub}</p>}</div>
      {actions}
    </header>
  );
}
export function IconButton({ icon, label, class: c, on, ...rest }: { icon: IconName; label: string; class?: string; on?: boolean; disabled?: boolean } & Omit<HTMLAttributes<HTMLButtonElement>, "icon" | "class">) {
  return <button type="button" class={cx("icon-btn", c, on && "on")} aria-label={label} title={label} aria-pressed={on} {...(rest as any)}><Icon name={icon} /></button>;
}
export function Btn({ icon, kind = "text", children, ...rest }: { icon?: IconName; kind?: "filled" | "tonal" | "outlined" | "text"; disabled?: boolean } & Kids & HTMLAttributes<HTMLButtonElement>) {
  return <button type="button" class={"btn " + kind} {...(rest as any)}>{icon && <Icon name={icon} size={18} />}{children}</button>;
}
export function Chip({ on, icon, children, onClick, dot }: { on?: boolean; icon?: IconName; onClick: () => void; dot?: string } & Kids) {
  return <button type="button" class={cx("chip", on && "on")} aria-pressed={on} onClick={onClick}>{dot && <i class="dot" style={{ background: dot }} />}{icon && <Icon name={icon} size={18} />}<span>{children}</span></button>;
}
export const Chips = ({ children, label, wrap }: { label?: string; wrap?: boolean } & Kids) => <div class={cx("chips", wrap && "wrap")} role="group" aria-label={label}>{children}</div>;

export function Segmented<T extends string | number>({ value, options, onChange, label }: { value: T; options: { value: T; label: string; icon?: IconName }[]; onChange: (v: T) => void; label: string }) {
  return (
    <div class="segmented" role="radiogroup" aria-label={label}>
      {options.map((o) => (
        <button type="button" role="radio" aria-checked={o.value === value} class={o.value === value ? "on" : ""} onClick={() => onChange(o.value)}>
          {o.icon && <Icon name={o.icon} size={18} />}{o.label}
        </button>
      ))}
    </div>
  );
}
export function Tabs({ value, options, onChange }: { value: number; options: string[]; onChange: (i: number) => void }) {
  return (
    <div class="tabs" role="tablist">
      {options.map((o, i) => <button type="button" role="tab" aria-selected={i === value} onClick={() => onChange(i)}>{o}</button>)}
    </div>
  );
}
export function Toggle({ title, sub, on, onChange }: { title: string; sub?: string; on: boolean; onChange: (v: boolean) => void }) {
  return (
    <label class="toggle">
      <span class="grow"><b>{title}</b>{sub && <small>{sub}</small>}</span>
      <input type="checkbox" role="switch" checked={on} onChange={(e) => onChange(e.currentTarget.checked)} />
    </label>
  );
}
export function Slider({ label, value, show, min, max, step = 0.01, onChange }: { label: string; value: number; show: string; min: number; max: number; step?: number; onChange: (v: number) => void }) {
  return (
    <label class="slider">
      <span><b>{label}</b><em>{show}</em></span>
      <input type="range" min={min} max={max} step={step} value={value} aria-valuetext={show}
        style={{ "--fill": `${((value - min) / (max - min)) * 100}%` }} onInput={(e) => onChange(+e.currentTarget.value)} />
    </label>
  );
}
export function SearchField({ value, placeholder, onChange, onEnter, autofocus }: { value: string; placeholder: string; onChange: (v: string) => void; onEnter?: () => void; autofocus?: boolean }) {
  const ref = useRef<HTMLInputElement>(null);
  useEffect(() => { if (autofocus && matchMedia("(hover: hover)").matches) ref.current?.focus({ preventScroll: true }); }, []);
  return (
    <form class="field" role="search" onSubmit={(e) => { e.preventDefault(); onEnter?.(); if (!matchMedia("(hover: hover)").matches) ref.current?.blur(); }}>
      <Icon name="search" />
      <input ref={ref} type="text" enterkeyhint="search" autocomplete="off" spellcheck={false} aria-label={placeholder} placeholder={placeholder} value={value} onInput={(e) => onChange(e.currentTarget.value)} />
      {value && <IconButton icon="close" label="Clear" onClick={() => { onChange(""); ref.current?.focus(); }} />}
    </form>
  );
}

// ------------------------------------------------------------------ sheets, dialogs, messages

export function Sheet({ onClose, label, children, wide }: { onClose: () => void; label: string; wide?: boolean } & Kids) {
  const ref = useRef<HTMLDialogElement>(null);
  useLayoutEffect(() => {
    const d = ref.current!;
    d.showModal();
    // Close with the page when the address changes underneath it.
    return () => d.close();
  }, []);
  return (
    <dialog ref={ref} class={cx("sheet", wide && "wide")} aria-label={label} onCancel={(e) => { e.preventDefault(); onClose(); }} onClick={(e) => { if (e.target === ref.current) onClose(); }}>
      <div class="sheet-body">
        <IconButton icon="close" label="Close" class="sheet-close" onClick={onClose} />
        {children}
      </div>
    </dialog>
  );
}
export function Confirm({ title, text, action, onYes, onClose }: { title: string; text?: ComponentChildren; action: string; onYes: () => void; onClose: () => void }) {
  return (
    <Sheet onClose={onClose} label={title}>
      <h2>{title}</h2>
      {text && <p class="muted pre">{text}</p>}
      <div class="row end"><Btn onClick={onClose}>Cancel</Btn><Btn kind="filled" onClick={() => { onClose(); onYes(); }}>{action}</Btn></div>
    </Sheet>
  );
}
export const toast = signal("");
let toastTimer = 0;
export function say(text: string) {
  toast.value = text;
  clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => (toast.value = ""), 2600);
}
export async function copyText(text: string, done = "Copied") {
  try { await navigator.clipboard.writeText(text); say(done); } catch { say("Your browser blocked copying"); }
}
/** The device's share menu where there is one, otherwise the clipboard. */
export async function shareText(text: string) {
  if (navigator.share && matchMedia("(pointer: coarse)").matches) {
    try { await navigator.share({ text }); } catch (e) { if ((e as Error).name !== "AbortError") copyText(text); }
  } else copyText(text, "Copied, ready to paste");
}

// ------------------------------------------------------------------ Bible pieces

/** Bolds words of a verse: exact words from a set, or anything matching a pattern. */
export function Emphasize({ text, words, pattern }: { text: string; words?: Set<string>; pattern?: RegExp }) {
  const out: ComponentChildren[] = [];
  let last = 0;
  for (const m of text.matchAll(pattern ?? /[A-Za-z']+/g)) {
    if (words && !words.has(m[0].toLowerCase().replace(/^'+|'+$/g, ""))) continue;
    out.push(text.slice(last, m.index), <mark>{m[0]}</mark>);
    last = m.index! + m[0].length;
  }
  return <>{out}{text.slice(last)}</>;
}
export function VerseCard({ v, label, children, before, after }: { v: Verse; label?: string; before?: ComponentChildren; after?: ComponentChildren } & Kids) {
  return (
    <div class="card verse-card">
      {before}
      <button type="button" class="card-hit grow" onClick={() => openVerse(v.id)}><b class="ref">{label ?? idLabel(v.id)}</b><span>{children ?? v.text}</span></button>
      {after}
    </div>
  );
}
/** Shows a long list a screenful at a time as you scroll. */
export function Growing<T>({ items, render, step = 60, resetKey }: { items: T[]; render: (t: T, i: number) => ComponentChildren; step?: number; resetKey?: unknown }) {
  const [n, setN] = useState(step);
  const end = useRef<HTMLDivElement>(null);
  useEffect(() => setN(step), [resetKey]);
  useEffect(() => {
    if (n >= items.length || !end.current) return;
    const io = new IntersectionObserver((e) => { if (e[0].isIntersecting) setN((x) => x + step); }, { rootMargin: "1200px" });
    io.observe(end.current);
    return () => io.disconnect();
  }, [n, items]);
  return <>{items.slice(0, n).map(render)}{n < items.length && <div ref={end} class="more" />}</>;
}

export const StrongBadge = ({ strong }: { strong: string }) => <span class={cx("strong-badge", strong[0] === "H" && "heb")}>{shortStrong(strong)}</span>;
export function Renderings({ list, active, onPick }: { list: [string, number][]; active?: string | null; onPick?: (w: string) => void }) {
  return (
    <div class="chips wrap">
      {list.map(([w, n]) => onPick
        ? <button type="button" class={cx("render", active === w && "on")} aria-pressed={active === w} onClick={() => onPick(w)}>{w} <small>{n}</small></button>
        : <span class="render">{w} <small>{n}</small></span>)}
    </div>
  );
}
/** Dictionary text from the lexicon: only bold and italic are kept. */
export function Definition({ html, clamp }: { html: string; clamp?: number }) {
  const out: ComponentChildren[] = [];
  let bold = 0, italic = 0;
  for (const part of html.replace(/&nbsp;/g, " ").split(/(<[^>]*>)/)) {
    const tag = /^<(\/?)\s*(b|strong|i|em)\s*>$/i.exec(part);
    if (tag) {
      const by = tag[1] ? -1 : 1;
      if (/^(b|strong)$/i.test(tag[2])) bold = Math.max(0, bold + by); else italic = Math.max(0, italic + by);
    } else if (/^<br/i.test(part)) out.push("\n");
    else if (!/^<[^>]*>$/.test(part)) {
      const t = part.replace(/&lt;/g, "‹").replace(/&gt;/g, "›").replace(/&amp;/g, "&");
      out.push(bold ? <b>{italic ? <i>{t}</i> : t}</b> : italic ? <i>{t}</i> : t);
    }
  }
  return <p class="pre definition" style={clamp ? { display: "-webkit-box", WebkitLineClamp: clamp, WebkitBoxOrient: "vertical", overflow: "hidden" } : undefined}>{out}</p>;
}
/** A Strong's entry in brief, for the reader's pop-up. */
export function StrongSummary({ strong, onOpen }: { strong: string; onOpen: () => void }) {
  const { data, error } = useAsync(async () => ({ e: await lexicon(strong), c: await strongsConcordance(strong) }), [strong]);
  if (error) return <Problem error={error} />;
  if (!data) return <Spinner />;
  const { e, c } = data;
  return (
    <>
      <div class="row"><span class="original xl" lang={strong[0] === "H" ? "he" : "grc"}>{e?.lemma}</span><StrongBadge strong={strong} /></div>
      <p class="muted">{e?.translit}</p>
      <h2 class="accent">{e?.gloss}</h2>
      {e?.definition && <Definition html={e.definition} clamp={6} />}
      {c.renderings.length > 0 && <><h3>KJV translates it {c.total} times as</h3><Renderings list={c.renderings.slice(0, 12)} /></>}
      <Btn kind="filled" onClick={onOpen}>Open in concordance</Btn>
    </>
  );
}
export function BookBars({ counts, max }: { counts: [number, number][]; max: number }) {
  return (
    <div class="bars">
      {counts.map(([b, n]) => <div><span>{book(b)?.name}</span><i><b style={{ width: `${(n / max) * 100}%` }} /></i><em>{n}</em></div>)}
    </div>
  );
}
export const Link = ({ to: t, children, class: c }: { to: string; class?: string } & Kids) =>
  <a class={c} href={"#/" + t} onClick={(e) => { if (e.ctrlKey || e.metaKey || e.shiftKey) return; e.preventDefault(); go(t); }}>{children}</a>;
export const RefChips = ({ ids }: { ids: number[] }) => <div class="chips wrap">{ids.map((id) => <Chip onClick={() => openVerse(id)}>{idLabel(id)}</Chip>)}</div>;
export { go, back, to, openVerse };
