/** Builds a chapter's page markup. It is plain text so the book can show the same chapter on several leaves. */
import { book, shortStrong, verseId, yearLabel, type ChapterRef, type Journey, type TimelineItem, type Token } from "./data";
import { iconSvg } from "./icons";
import type { Settings } from "./store";

export interface ChapterInfo { ref: ChapterRef; tokens: Token[][]; places: Set<number>; event?: TimelineItem; journeys: Journey[] }
const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

export function chapterHtml(info: ChapterInfo, s: Settings, bookmarked: Set<number>, noted: Map<number, number>): string {
  const { book: b, chapter: c } = info.ref;
  const tag = s.layout === "verse" ? "p" : "span";
  const verses = info.tokens.map((tokens, i) => {
    const v = i + 1, id = verseId(b, c, v), drop = s.dropCap && v === 1;
    const words = tokens.map((t, k) => {
      let w = esc(t.word), cls = "";
      if (drop && k === 0) w = `<span class="drop">${w[0]}</span>${w.slice(1)}`;
      if (s.showItalics && t.italic) cls += " it";
      if (s.redLetters && t.red) cls += " red";
      const st = s.showStrongs && t.strongs.length;
      if (st) w += `<sup class="st">${t.strongs.map(shortStrong).join(" ")}</sup>`;
      return cls || st ? `<span class="w${cls}"${st ? ` data-s="${esc(t.strongs[0])}"` : ""}>${w}</span>` : w;
    }).join(" ");
    const num = s.showVerseNumbers && !drop ? `<sup class="n">${v}</sup>&#8239;` : "";
    const marks =
      (bookmarked.has(id) ? ` <span class="ic bm" title="Bookmarked">${iconSvg("bookmark_f")}</span>` : "") +
      (noted.has(id) ? ` <button type="button" class="ic nt" data-note="${noted.get(id)}" aria-label="Open note">${iconSvg("note")}</button>` : "") +
      (info.places.has(v) ? ` <button type="button" class="ic pin" data-pin="${v}" aria-label="Show on map">${iconSvg("place_f")}</button>` : "");
    return `<${tag} class="v" data-v="${id}">${num}${words}${marks}</${tag}>`;
  }).join(" ");
  const chips =
    (info.event ? `<button type="button" class="chip" data-event="${info.event.id}"><span class="icon">${iconSvg("timeline")}</span><span>${yearLabel(info.event.start)} · ${esc(info.event.title)}</span></button>` : "") +
    info.journeys.slice(0, 2).map((j) => `<button type="button" class="chip" data-journey="${j.id}"><span class="icon" style="color:${j.color}">${iconSvg("route")}</span><span>${esc(j.name)}</span></button>`).join("");
  return `<header class="chapter-head"><b>${esc(book(b)?.name ?? "")}</b><h1>${c}</h1><i></i>${chips ? `<div class="chips wrap">${chips}</div>` : ""}</header>` +
    (tag === "span" ? `<p class="para">${verses}</p>` : verses);
}
