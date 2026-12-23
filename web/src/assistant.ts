/** The study assistant: finds the KJV verses, places and definitions for a question, then has a small model in the browser answer from them. */
import type { InitProgressReport, WebWorkerMLCEngine } from "@mlc-ai/web-llm";
import {
  altVerses, idLabel, lexicon, placesNamed, references, verses, vocabWord, webster, websterWord, wholeText, vocabulary, verseId, chapters, verseCount,
  type Place, type Verse,
} from "./data";
import { topics } from "./defense";

export interface Model { key: string; name: string; about: string; size: string; bytes: number; id: string }
export const MODELS: Model[] = [
  { key: "standard", name: "Standard", about: "Qwen3 1.7B. For most computers and recent phones.", size: "about 1 GB", bytes: 1.1e9, id: "Qwen3-1.7B-q4f16_1-MLC" },
  { key: "large", name: "Large", about: "Qwen3.5 4B. Better answers, but needs a recent computer with a good graphics card.", size: "about 2.5 GB", bytes: 2.7e9, id: "Qwen3.5-4B-q4f16_1-MLC" },
];
const KEY = "kjv.assistant";
export const chosenModel = (): Model | undefined => MODELS.find((m) => m.key === localStorage.getItem(KEY));
export const chooseModel = (m: Model | null) => { try { if (m) localStorage.setItem(KEY, m.key); else localStorage.removeItem(KEY); } catch { /* storage is blocked */ } };

/** Half-precision numbers keep the models small; graphics cards without them get the other build. */
let suffix: Promise<"f16" | "f32" | null> | undefined;
export const gpuKind = () => (suffix ??= (async () => {
  try {
    const adapter = await (navigator as any).gpu?.requestAdapter({ powerPreference: "high-performance" });
    return !adapter ? null : adapter.features.has("shader-f16") ? "f16" : "f32";
  } catch { return null; }
})());
const buildOf = async (m: Model) => ((await gpuKind()) === "f32" ? m.id.replace("q4f16", "q4f32") : m.id);
export const isDownloaded = async (m: Model) => { try { return (await import("@mlc-ai/web-llm")).hasModelInCache(await buildOf(m)); } catch { return false; } };
export async function deleteModel(m: Model) {
  if (loaded === m.key) unload();
  await (await import("@mlc-ai/web-llm")).deleteModelAllInfoInCache(await buildOf(m));
}

let engine: WebWorkerMLCEngine | undefined, worker: Worker | undefined, loaded = "";
export const isLoaded = (m: Model) => loaded === m.key;
export function unload() { worker?.terminate(); worker = engine = undefined; loaded = ""; }
/** Downloads the model if needed (pieces already here are kept) and starts it. unload() cancels. */
export async function loadModel(m: Model, progress: (p: InitProgressReport) => void) {
  if (loaded === m.key) return;
  unload();
  const { CreateWebWorkerMLCEngine } = await import("@mlc-ai/web-llm");
  const mine = (worker = new Worker(new URL("./assistant.worker.ts", import.meta.url), { type: "module" }));
  const failed = new Promise<never>((_, no) => (mine.onerror = () => no(new Error("The assistant couldn't start in this browser."))));
  try {
    const made = await Promise.race([CreateWebWorkerMLCEngine(mine, await buildOf(m), { initProgressCallback: progress }), failed]);
    if (worker !== mine) return;
    engine = made;
    loaded = m.key;
  } catch (e) { if (worker === mine) unload(); throw e; }
}

// ------------------------------------------------------------------ looking things up

export interface Grounding { verses: Verse[]; places: Place[]; strongs: string[]; words: string[] }
export interface Turn { question: string; answer: string }
const STOP = new Set(`the and that what who why how does did for with about this from was were are bible verse verses say says said mean means tell explain where
when which his her their there you your can will shall into unto have has had not but all any kjv king james please show give find book
modern version versions translation change changed changes remove removed leave greek hebrew word words other same thing teach`.split(/\s+/));

/** The verses that share the question's rarest words. */
export async function relevantVerses(question: string, limit = 8): Promise<Verse[]> {
  const asked = [...new Set((question.toLowerCase().match(/[a-z]+/g) ?? []).filter((w) => w.length > 2 && !STOP.has(w)))];
  const known = new Map((await vocabulary()).filter((v) => asked.includes(v.word)).map((v) => [v.word, Math.log(31102 / (v.verses + 1))]));
  const useful = asked.filter((w) => (known.get(w) ?? 0) > 1).sort((a, b) => known.get(b)! - known.get(a)!).slice(0, 6).map((w) => ({ rx: new RegExp(`\\b${w}\\b`, "i"), weight: known.get(w)! }));
  if (!useful.length) return [];
  const text = await wholeText(), scored: { id: number; score: number }[] = [];
  let i = 0;
  for (const { book, chapter } of chapters) for (let v = 1; v <= verseCount(book, chapter); v++, i++) {
    let score = 0;
    for (const w of useful) if (w.rx.test(text[i])) score += w.weight;
    if (score) scored.push({ id: verseId(book, chapter, v), score });
  }
  return verses(scored.sort((a, b) => b.score - a.score).slice(0, limit).map((s) => s.id).sort((a, b) => a - b));
}
/** Words to look up in Webster's: quoted words, words after "mean" or "define", or uncommon KJV words. */
async function dictionaryWords(question: string): Promise<string[]> {
  const q = question.toLowerCase(), asked = new Set<string>();
  for (const m of q.matchAll(/["“']([a-z-]{3,})["”']/g)) asked.add(m[1]);
  if (/\bmean|defin/.test(q)) for (const m of q.matchAll(/(?:define|definition of|meaning of|word|does|did)\s+([a-z-]{3,})/g)) asked.add(m[1]);
  for (const m of q.matchAll(/([a-z-]{3,})\s+mean/g)) asked.add(m[1]);
  const skip = new Set(["what", "does", "did", "the", "this", "that", "word", "words", "verse", "bible", "kjv", "mean", "means"]), out = new Set<string>();
  const add = async (w: string) => { const found = skip.has(w) ? null : await websterWord(w); if (found) out.add(found); };
  for (const w of asked) if (out.size < 2) await add(w);
  if (!out.size) for (const w of new Set(q.match(/[a-z]{4,}/g))) {
    if (out.size >= 2) break;
    const n = (await vocabWord(w))?.verses ?? 0;
    if (n >= 1 && n <= 250) await add(w);
  }
  return [...out];
}
export async function ground(question: string, focus: number): Promise<Grounding> {
  const ids = [...new Set([...(focus ? [focus] : []), ...references(question)])];
  const direct = await verses(ids);
  const related = direct.length >= 8 ? [] : await relevantVerses(question, 8 - Math.min(4, direct.length));
  const strongs = [...new Set([...question.matchAll(/\b([HhGg])\s?(\d{1,4})\b/g)].map((m) => m[1].toUpperCase() + m[2].padStart(4, "0")))].slice(0, 3);
  return { verses: [...direct, ...related.filter((v) => !ids.includes(v.id))].slice(0, 12), places: await placesNamed(question), strongs, words: await dictionaryWords(question) };
}

/** What versions change in these verses, in plain sentences. */
export async function differences(ids: number[]): Promise<string[]> {
  const alt = await altVerses(1, ids);
  return [
    ...ids.flatMap((id) => {
      const a = alt.get(id);
      if (!a) return [];
      if (a.missing) return [`${idLabel(id)}: modern versions (NIV, ESV, BSB) leave this verse out.`];
      return a.dropped.length ? [`${idLabel(id)}: the BSB/NIV-type text reads "${a.text}" and does not have: ${a.dropped.join(", ")}.`] : [];
    }),
    ...topics.flatMap((t) => t.verses).filter((d) => ids.includes(d.id)).map((d) => `${idLabel(d.id)}: ${d.note}`),
  ];
}
const plain = (html: string) => html.replace(/<[^>]+>/g, " ").replace(/\s+/g, " ").trim();
async function contextBlock(g: Grounding, question: string, focus: number): Promise<string> {
  const parts: string[] = [];
  if (g.verses.length) parts.push("KJV verses:\n" + g.verses.map((v) => `${idLabel(v.id)}: ${v.text}`).join("\n"));
  const asked = /\b(niv|esv|nasb|nkjv|csb|rsv|asv|bsb|nlt|version|translation|modern|changed|removed|missing|omit)/i.test(question);
  const noted = topics.some((t) => t.verses.some((d) => g.verses.some((v) => v.id === d.id)));
  if (asked || noted || focus) {
    const changes = await differences(g.verses.slice(0, 6).map((v) => v.id));
    if (changes.length) parts.push("How modern versions differ:\n" + changes.join("\n"));
  }
  if (g.places.length) parts.push("Places:\n" + g.places.map((p) => `${p.name}: ${p.description.slice(0, 300)}`).join("\n"));
  for (const w of g.words) {
    const senses = (await webster(w)).slice(0, 4);
    if (senses.length) parts.push(`Webster's 1828 dictionary, "${w}":\n` + senses.map((s) => `${s.sense}. ${s.def.slice(0, 260)}`).join("\n"));
  }
  for (const s of g.strongs) {
    const e = await lexicon(s);
    if (e) parts.push(`Strong's ${s} ${e.lemma} (${e.translit}): ${e.gloss}. ${plain(e.definition).slice(0, 300)}`);
  }
  // The model reads about 4,000 word pieces at most, its answer included.
  return parts.join("\n\n").slice(0, 9000);
}

const SYSTEM = `You are a Bible study helper inside a King James Bible app. The user believes the King James Version is the preserved word of God in English, and you answer from that conviction.
Rules:
- Use only the King James Version. Quote it word for word from the verses given to you, and give the reference in brackets, like (John 3:16).
- Prefer the verses given to you. If you cite another verse, give only its reference unless you are sure of the exact KJV words.
- Answer plainly and warmly in under 200 words. Use short paragraphs or a short list.
- When modern versions change a verse, explain what the KJV says and what was changed.
- When a Webster's 1828 definition is given, use it to explain what the English word meant in the KJV.
- If you do not know, say so. Never invent verses.`;
const clean = (s: string) => s.replace(/<think>[\s\S]*?(<\/think>|$)/g, "").replace("</think>", "").trimStart();

export const stop = () => engine?.interruptGenerate();
/** Streams an answer, handing over the whole answer so far each time. */
export async function ask(question: string, focus: number, history: Turn[], g: Grounding, show: (answer: string) => void) {
  if (!engine) throw new Error("The assistant isn't loaded.");
  const found = await contextBlock(g, question, focus);
  const reply = await engine.chat.completions.create({
    stream: true, temperature: 0.4, top_p: 0.9, max_tokens: 600, extra_body: { enable_thinking: false },
    messages: [
      { role: "system", content: SYSTEM },
      ...history.slice(-2).flatMap((t) => [{ role: "user" as const, content: t.question }, { role: "assistant" as const, content: t.answer.slice(0, 700) }]),
      { role: "user", content: `${found ? found + "\n\n" : ""}Question: ${question.trim()}` },
    ],
  });
  let text = "";
  for await (const part of reply) { text += part.choices[0]?.delta.content ?? ""; show(clean(text)); }
}
