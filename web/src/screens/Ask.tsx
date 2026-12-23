import { useEffect, useRef, useState } from "preact/hooks";
import type { ComponentChildren } from "preact";
import { ask, chooseModel, chosenModel, deleteModel, differences, gpuKind, ground, isDownloaded, isLoaded, loadModel, MODELS, stop, unload, type Grounding, type Model } from "../assistant";
import { idLabel, placesNamed, references, shortStrong, verse, webster, type Place } from "../data";
import { Icon } from "../icons";
import { route } from "../router";
import { reducedMotion } from "../theme";
import { back, Btn, Chip, Confirm, cx, go, IconButton, openVerse, Spinner, to, useAsync } from "../ui";
import { Linked } from "./Dictionary";

interface Item { id: number; question: string; answer: string; grounding?: Grounding; done: boolean; error?: string; found?: string[]; model: boolean }
const SUGGESTIONS = [
  "What does the Bible say about the blood of Jesus?", "Why does 1 Timothy 3:16 say God was manifest in the flesh?", "Where is Bethlehem and what happened there?",
  "What does G26 agape mean in 1 Corinthians 13?", "Which verses do modern versions remove?", "Explain John 1:1", "What does \"conversation\" mean in the KJV?",
];
const ABOUT_VERSE = ["What does this verse mean?", "Do modern versions change this verse?", "What do the Greek or Hebrew words mean here?", "What other verses teach the same thing?"];
// The conversation stays while you follow a link and come back.
let kept: Item[] = [], keptFor = 0;

export function Ask() {
  const q = route.value.query;
  const [focus] = useState(+(q.get("verse") ?? 0));
  const [input, setInput] = useState(q.get("q") ?? "");
  if (keptFor !== focus) { kept = []; keptFor = focus; }
  const [items, setItems] = useState<Item[]>(kept);
  const [model, setModel] = useState<Model | undefined>(chosenModel());
  const [setup, setSetup] = useState(false);
  const [progress, setProgress] = useState<{ text: string; done: number } | null>(null);
  const [problem, setProblem] = useState("");
  const { data: kind, loading: checking } = useAsync(gpuKind, []);
  const { data: about } = useAsync(async () => (focus ? verse(focus) : null), [focus]);
  const list = useRef<HTMLDivElement>(null);
  const turn = useRef(0);
  const ready = !!model && isLoaded(model) && !progress;
  const busy = items.length > 0 && !items[items.length - 1].done;

  const change = (id: number, patch: Partial<Item>) => { kept = kept.map((x) => (x.id === id ? { ...x, ...patch } : x)); setItems(kept); };
  const start = async (m: Model) => {
    setProblem("");
    setModel(m);
    setSetup(false);
    setProgress({ text: "Starting", done: 0 });
    try {
      await loadModel(m, (p) => setProgress({ text: /fetch|download/i.test(p.text) ? "Downloading" : "Getting ready", done: p.progress }));
      if (isLoaded(m)) chooseModel(m);
    } catch (e) { setProblem(e instanceof Error ? e.message : String(e)); }
    setProgress(null);
  };
  useEffect(() => {
    const m = chosenModel();
    if (m && kind && !isLoaded(m)) void start(m);
  }, [kind]);
  useEffect(() => () => { turn.current++; stop(); }, []);

  const send = async (raw: string) => {
    const question = raw.trim();
    if (!question || busy) return;
    setInput("");
    const item: Item = { id: Date.now(), question, answer: "", done: false, model: ready }, my = ++turn.current;
    const history = kept.filter((x) => x.answer && !x.error), about = kept.length ? 0 : focus;
    kept = [...kept, item];
    setItems(kept);
    try {
      const g = await ground(question, about);
      if (my !== turn.current) return change(item.id, { done: true });
      change(item.id, { grounding: g });
      if (item.model) await ask(question, about, history, g, (answer) => my === turn.current && change(item.id, { answer }));
      else change(item.id, { found: await differences(g.verses.slice(0, 6).map((v) => v.id)) });
    } catch (e) { change(item.id, { error: e instanceof Error ? e.message : String(e) }); }
    change(item.id, { done: true });
  };
  const last = items[items.length - 1];
  useEffect(() => {
    // Bring the newest question to the top, so its answer reads from the start.
    list.current?.querySelector(".talk:last-of-type")?.scrollIntoView({ block: "start", behavior: reducedMotion.value ? "auto" : "smooth" });
  }, [items.length, last?.done]);

  return (
    <div class="full-page ask">
      <header class="ask-head"><IconButton icon="back" label="Back" onClick={back} /><div class="grow"><h1>Ask</h1><p class="muted small">{ready ? `Study assistant · ${model!.name}, on this device` : "Study assistant"}</p></div>
        {items.length > 0 && <IconButton icon="reset" label="New conversation" onClick={() => { turn.current++; stop(); kept = []; setItems([]); }} />}
        {kind && !progress && <Btn kind="tonal" icon="spark" onClick={() => setSetup(!setup)}>{setup ? "Close" : "Models"}</Btn>}
      </header>
      <div class="full-scroll" ref={list}><div class="ask-body">
        {setup ? <Setup current={model} onUse={start} onGone={() => setModel(undefined)} /> : (
          <>
            {progress && (
              <div class="card status"><b>{progress.text} · {model?.name}</b><progress value={progress.done || undefined} max={1} />
                <div class="row"><span class="muted small grow">{Math.round(progress.done * 100)}%{progress.text === "Downloading" && ` of ${model?.size}. Keep this page open; it's saved for next time.`}</span><Btn onClick={() => { unload(); setProgress(null); if (!chosenModel()) setModel(undefined); }}>Cancel</Btn></div></div>
            )}
            {problem && <div class="card status problem"><b>The assistant couldn't start</b><p class="small">{problem}</p><div class="row"><Btn onClick={() => model && start(model)}>Try again</Btn><Btn onClick={() => setProblem("")}>Carry on without it</Btn></div></div>}
            {about && <div class="focus-verse"><small>Asking about {idLabel(about.id)}</small><p>{about.text}</p></div>}
            {!items.length && (
              <>
                {!ready && !progress && !checking && <Offer able={!!kind} onSetup={() => setSetup(true)} />}
                <h2>Try asking</h2>
                <div class="chips wrap">{(focus ? ABOUT_VERSE : SUGGESTIONS).map((s) => <Chip onClick={() => send(s)}>{s}</Chip>)}</div>
              </>
            )}
            {items.map((x) => <Bubble x={x} key={x.id} />)}
          </>
        )}
      </div></div>
      {!setup && (
        <form class="ask-bar" onSubmit={(e) => { e.preventDefault(); if (busy) { turn.current++; stop(); if (last) change(last.id, { done: true }); } else void send(input); }}>
          <textarea rows={1} value={input} placeholder="Ask about a verse, word or place" aria-label="Your question" onInput={(e) => setInput(e.currentTarget.value)}
            onKeyDown={(e) => { if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); void send(input); } }} />
          <button type="submit" class="send" aria-label={busy ? "Stop" : "Send"} disabled={!busy && !input.trim()}><Icon name={busy ? "stop" : "send"} /></button>
        </form>
      )}
    </div>
  );
}

const Offer = ({ able, onSetup }: { able: boolean; onSetup: () => void }) => (
  <div class="card offer">
    <Icon name="spark" size={32} />
    <div class="grow"><b>{able ? "Add the AI model for written answers" : "Written answers need a newer browser"}</b>
      <p class="muted small">{able ? "It downloads once and runs on this device, so nothing you ask is sent anywhere. Until then, Ask looks up the verses, places and definitions for you." : "The AI model needs WebGPU, found in current Chrome, Edge and Safari. Ask still looks up the verses, places and definitions for you."}</p></div>
    {able && <Btn kind="filled" onClick={onSetup}>Choose a model</Btn>}
  </div>
);
function Setup({ current, onUse, onGone }: { current?: Model; onUse: (m: Model) => void; onGone: () => void }) {
  const { data: have, retry } = useAsync(async () => Promise.all(MODELS.map(isDownloaded)), []);
  const [gone, setGone] = useState<Model | null>(null);
  return (
    <>
      <h2>A study assistant that runs on this device</h2>
      <p>Ask about any verse, word or place. It first looks up the KJV verses, places and dictionary entries, then answers from them, with links to read and compare.</p>
      <p class="muted">It downloads once, then works offline. Nothing you ask leaves this device.</p>
      {MODELS.map((m, i) => (
        <div class={cx("card model", m === current && "chosen")} key={m.key}>
          <div class="grow"><b>{m.name} · {m.size}</b><p class="muted small">{m.about}</p></div>
          {!have ? <Spinner /> : <><Btn kind={have[i] ? "tonal" : "filled"} onClick={() => onUse(m)}>{have[i] ? "Use" : "Download"}</Btn>{have[i] && <IconButton icon="delete" label={`Delete ${m.name}`} onClick={() => setGone(m)} />}</>}
        </div>
      ))}
      <p class="muted small">Qwen models by Alibaba, Apache 2.0 license, from Hugging Face. Answers come from a small AI model and can be wrong, so check them against the verses shown.</p>
      {gone && <Confirm title={`Delete ${gone.name}?`} text="You can download it again later." action="Delete" onClose={() => setGone(null)} onYes={async () => { await deleteModel(gone); if (gone === chosenModel()) { chooseModel(null); onGone(); } retry(); }} />}
    </>
  );
}

/** Light markdown: headings, bullets, bold and italics, with references that open. */
function Rich({ text }: { text: string }) {
  const inline = (s: string): ComponentChildren[] => s.split(/(\*\*.+?\*\*|\*[^*]+?\*)/g).map((p) => (p.startsWith("**") && p.length > 4 ? <b><Linked text={p.slice(2, -2)} /></b> : p.startsWith("*") && p.length > 2 ? <i><Linked text={p.slice(1, -1)} /></i> : <Linked text={p} />));
  return <>{text.split("\n").filter((l) => l.trim()).map((l) => {
    const bullet = /^\s*[-*•]\s+/.exec(l), s = l.replace(/^\s*[-*•]\s+|^#{1,6}\s*/, "");
    return <p class={bullet ? "bullet" : ""}>{inline(s)}</p>;
  })}</>;
}
function Bubble({ x }: { x: Item }) {
  const g = x.grounding;
  const { data: named } = useAsync(async () => (x.done ? placesNamed(x.answer) : []), [x.done]);
  const spots = [...new Map([...(g?.places ?? []), ...(named ?? [])].map((p) => [p.id, p])).values()].slice(0, 4);
  const refs = g ? [...new Set([...references(x.answer, 6), ...g.verses.map((v) => v.id)])].slice(0, 6) : [];
  return (
    <div class="talk">
      <p class="mine">{x.question}</p>
      <div class="answer" aria-live="polite">
        {x.error ? <p class="problem">{x.error}</p> : !g ? (x.done ? <p class="muted">Stopped.</p> : <p class="muted row"><Spinner />Looking it up</p>)
          : x.model ? (x.answer ? <Rich text={x.answer} /> : x.done ? <p class="muted">Stopped.</p> : <p class="muted row"><Spinner />Reading {g.verses.length} verses. The first words can take a little while.</p>)
          : <Found g={g} changes={x.found ?? []} places={spots} />}
        {g && x.done && !x.error && (
          <div class="chips wrap">
            {spots.map((p) => <Chip icon="map" onClick={() => go(to.map({ place: p.id }))}>{p.name}</Chip>)}
            {g.words.map((w) => <Chip icon="study" onClick={() => go("dictionary?word=" + encodeURIComponent(w))}>Webster: {w}</Chip>)}
            {g.strongs.map((s) => <Chip icon="translate" onClick={() => go(to.strongs(s))}>{shortStrong(s)}</Chip>)}
            {x.model && refs.map((id) => <Chip icon="read" onClick={() => openVerse(id)}>{idLabel(id)}</Chip>)}
          </div>
        )}
      </div>
    </div>
  );
}
/** Without the model: what the Bible, the atlas and the dictionary have on the question. */
function Found({ g, changes, places }: { g: Grounding; changes: string[]; places: Place[] }) {
  const { data: senses } = useAsync(async () => Promise.all(g.words.map(async (w) => ({ w, def: (await webster(w))[0]?.def ?? "" }))), [g]);
  if (!g.verses.length && !places.length && !g.words.length && !g.strongs.length) return <p>Nothing matched that. Try naming a verse, a place or a word from the Bible.</p>;
  return (
    <>
      {senses?.map((s) => <p><b>{s.w}</b> (Webster's 1828): <Linked text={s.def.slice(0, 320)} /></p>)}
      {places.map((p) => <p><b>{p.name}</b>: {p.description || p.region}</p>)}
      {changes.length > 0 && <><b class="found-head">What modern versions change</b>{changes.map((c) => <p class="bullet"><Linked text={c} /></p>)}</>}
      {g.verses.length > 0 && <><b class="found-head">Verses</b>{g.verses.map((v) => <button type="button" class="stop-verse" onClick={() => openVerse(v.id)}><b class="ref">{idLabel(v.id)}</b><span>{v.text}</span></button>)}</>}
    </>
  );
}
