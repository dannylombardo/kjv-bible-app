import { useEffect, useRef, useState } from "preact/hooks";
import { rangeLabel, verses } from "../data";
import { Icon } from "../icons";
import { note as noteAddress, route } from "../router";
import { deleteNote, newNoteId, notes, saveNote, type Note } from "../store";
import { back, Btn, Chip, Chips, Confirm, Empty, go, IconButton, openVerse, SearchField, shareText, to, TopBar, useAsync } from "../ui";

function whenLabel(ms: number): string {
  const d = new Date(ms), now = new Date(), day = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const ago = Math.round((day(now) - day(d)) / 86_400_000);
  if (ago === 0) return d.toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
  if (ago === 1) return "Yesterday";
  return d.toLocaleDateString(undefined, { month: "short", day: "numeric", year: d.getFullYear() === now.getFullYear() ? undefined : "numeric" });
}
const refOf = (n: { verseId: number; verseEnd: number }) => (n.verseId ? rangeLabel(n.verseId, Math.max(n.verseId, n.verseEnd)) : "");

export function Notes() {
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState(0);
  const all = notes.value, q = query.trim().toLowerCase();
  const kinds: [string, (n: Note) => boolean][] = [["All", () => true], ["On verses", (n) => n.verseId > 0], ["General", (n) => n.verseId === 0]];
  const shown = all.filter((n) => kinds[filter][1](n) && (!q || `${n.title}\n${n.body}\n${refOf(n)}`.toLowerCase().includes(q)));
  return (
    <div class="page">
      <TopBar title="Notes" actions={<Btn kind="filled" icon="add" onClick={() => go(to.note())}>New note</Btn>} />
      {all.length > 0 && <><SearchField value={query} onChange={setQuery} placeholder="Search your notes" />
        <Chips label="Which notes">{kinds.map(([label, test], i) => <Chip on={filter === i} onClick={() => setFilter(i)}>{label} ({all.filter(test).length})</Chip>)}</Chips></>}
      {!all.length ? <Empty icon="note">No notes yet. Choose New note for a general note, or tap a verse while reading and choose Note.</Empty> : !shown.length ? <Empty icon="note">No notes match.</Empty> : (
        <div class="cards notes">{shown.map((n) => (
          <button type="button" class="note-card tilt" key={n.id} onClick={() => go(to.note(n.id))}>
            <span class="row"><b class="ref grow">{refOf(n)}</b><small>{whenLabel(n.updated)}</small></span>
            {n.title && <b>{n.title}</b>}{n.body && <span class="pre body">{n.body}</span>}
          </button>
        ))}</div>
      )}
    </div>
  );
}

export function NotePage() {
  const q = route.value.query;
  const [first] = useState(() => {
    const old = notes.peek().find((n) => n.id === +(q.get("id") ?? 0));
    return { old, id: old?.id ?? newNoteId(), verseId: old?.verseId ?? +(q.get("verse") ?? 0), verseEnd: old?.verseEnd ?? +(q.get("end") ?? 0) };
  });
  const [title, setTitle] = useState(first.old?.title ?? "");
  const [body, setBody] = useState(first.old?.body ?? "");
  const [asking, setAsking] = useState(false);
  const live = useRef({ title, body, saved: title + "\0" + body, gone: false });
  live.current.title = title; live.current.body = body;
  const save = () => {
    const l = live.current, now = l.title + "\0" + l.body;
    if (l.gone || l.saved === now) return;
    l.saved = now;
    saveNote(first.id, first.verseId, first.verseEnd, l.title, l.body);
  };
  // Saves as you type, and once more on the way out. Opening a note without changing it saves nothing.
  useEffect(() => { const t = setTimeout(() => { const before = live.current.saved; save(); if (!first.old && before === "\0" && live.current.saved !== before) noteAddress(to.note(first.id)); }, 700); return () => clearTimeout(t); }, [title, body]);
  useEffect(() => { addEventListener("pagehide", save); return () => { removeEventListener("pagehide", save); save(); }; }, []);
  const area = useRef<HTMLTextAreaElement>(null);
  useEffect(() => { const a = area.current!; a.style.height = "auto"; a.style.height = a.scrollHeight + "px"; }, [body]);
  useEffect(() => { if (!first.old) area.current?.focus(); }, []);
  const { data } = useAsync(async () => (first.verseId ? verses(first.verseEnd > first.verseId ? Array.from({ length: first.verseEnd - first.verseId + 1 }, (_, i) => first.verseId + i) : [first.verseId]) : []), []);
  const ref = refOf(first);
  const share = () => {
    const quote = data?.map((v) => v.text).join(" ");
    shareText([title.trim(), quote && `“${quote}” — ${ref} (KJV)`, body.trim()].filter(Boolean).join("\n\n"));
  };
  return (
    <div class="page-narrow">
      <TopBar title={first.old ? "Note" : "New note"} sub={ref} actions={<>
        <IconButton icon="share" label="Share" onClick={share} />
        {(title || body) && <IconButton icon="delete" label="Delete" onClick={() => setAsking(true)} />}
        <IconButton icon="check" label="Done" onClick={back} />
      </>} />
      {!!data?.length && <button type="button" class="focus-verse quote" onClick={() => openVerse(first.verseId)}><p class="clamp8">{data.map((v) => (data.length > 1 ? `${v.verse} ${v.text}` : v.text)).join(" ")}</p><b class="row"><Icon name="read" size={18} />{ref}</b></button>}
      <div class="paper">
        <input class="note-title" value={title} aria-label="Title" placeholder="Title" onInput={(e) => setTitle(e.currentTarget.value)} />
        <textarea ref={area} value={body} aria-label="Note" placeholder={first.verseId ? "What does this verse say to you?" : "Write anything: a sermon outline, prayer list, study notes"} onInput={(e) => setBody(e.currentTarget.value)} />
      </div>
      {first.old && <p class="muted small hint">Written {whenLabel(first.old.created)}</p>}
      {asking && <Confirm title="Delete this note?" action="Delete" onClose={() => setAsking(false)} onYes={() => { live.current.gone = true; deleteNote(first.id); back(); }} />}
    </div>
  );
}
