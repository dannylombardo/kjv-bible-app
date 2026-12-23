import { useState } from "preact/hooks";
import { idLabel, parseReference, refLabel, verseId } from "../data";
import { Icon, type IconName } from "../icons";
import { bookmarks, highlights, notes, plans, position } from "../store";
import { cx, go, SearchField, to } from "../ui";

export function Study() {
  const [query, setQuery] = useState("");
  const pos = position.value, here = verseId(pos.book, pos.chapter, Math.max(1, pos.verse)), chap = refLabel(pos.book, pos.chapter);
  const submit = () => {
    const q = query.trim();
    if (!q) return;
    const ref = parseReference(q);
    if (/^[hg]\s*\d{1,4}$/i.test(q)) go(to.strongs(q.replace(/\s/g, "").toUpperCase()));
    else if (ref) go(`xrefs/${verseId(ref.book, ref.chapter, ref.verse ?? 1)}`);
    else go(q.includes(" ") ? `lexicon?q=${encodeURIComponent(q)}` : to.word(q));
  };
  type Card = [string, string, IconName, "primary" | "secondary" | "tertiary" | "error", string];
  const groups: [string, Card[]][] = [
    ["", [
      ["Ask", "Your study assistant: questions, verses, places", "spark", "primary", to.ask()],
      ["Defending the KJV", "History, manuscripts, and what modern versions change", "shield", "error", "defense"],
    ]],
    ["People, places and time", [
      ["Timeline", "Events, kings, prophets and when each book was written", "timeline", "secondary", to.timeline()],
      ["Bible atlas", `Places in ${chap}`, "map", "primary", to.map({ book: pos.book, chapter: pos.chapter })],
      ["Journeys", "Abraham, the Exodus, Jesus, Paul and more on the map", "route", "error", to.journeys()],
    ]],
    ["Words", [
      ["Concordance", "Every word in the KJV and every verse it's in", "spell", "primary", "concordance"],
      ["Strong's lexicon", "Hebrew and Greek words, meanings and KJV usage", "language", "tertiary", "lexicon"],
      ["Original text", idLabel(here), "translate", "primary", to.words(here)],
      ["Webster's 1828", "Word definitions from the 1828 dictionary", "study", "tertiary", "dictionary"],
      ["Cross references", idLabel(here), "split", "secondary", `xrefs/${here}`],
      ["Compare versions", `KJV beside the BSB or ASV, ${chap}`, "compare", "secondary", to.compare(pos.book, pos.chapter)],
    ]],
    ["Yours", [
      ["Reading plans", plans.value.length ? `${plans.value.length} active` : "Bible in a year, or make your own", "calendar", "primary", "plans"],
      ["Notes", notes.value.length ? `${notes.value.length} note${notes.value.length === 1 ? "" : "s"}` : "Notes on verses and general notes", "note", "tertiary", "notes"],
      ["Bookmarks", `${bookmarks.value.length} saved`, "bookmarks", "tertiary", "saved?tab=0"],
      ["Highlights", `${highlights.value.length} highlighted`, "highlight", "secondary", "saved?tab=1"],
    ]],
  ];
  return (
    <div class="page">
      <header class="big-title"><h1>Study</h1></header>
      <SearchField value={query} onChange={setQuery} onEnter={submit} placeholder="A word, H430 or G26, or John 3:16" />
      <p class="muted small hint">Words open the concordance, numbers open Strong's, references open cross references.</p>
      {groups.map(([title, cards]) => (
        <section>
          {title && <h2 class="section">{title}</h2>}
          <div class={cx("study-grid", !title && "lead")}>
            {cards.map(([name, sub, icon, tint, addr]) => (
              <button type="button" class="study-card tilt" style={{ "--tint": `var(--${tint})` }} onClick={() => go(addr)}>
                <span class="badge"><Icon name={icon} /></span><b>{name}</b><small>{sub}</small>
              </button>
            ))}
          </div>
        </section>
      ))}
    </div>
  );
}
