/** The Bible as a shelf of 66 books: pull one out to choose its chapter. */
import { useEffect, useRef, useState } from "preact/hooks";
import { book, books, chapterOf, bookOf, verseId, type Book } from "../data";
import { bookmarks, position } from "../store";
import { cx, openVerse, Segmented, TopBar } from "../ui";

const SECTIONS: [string, number, number, number][] = [
  ["Law", 1, 5, 14], ["History", 6, 17, 40], ["Poetry", 18, 22, 95], ["Major prophets", 23, 27, 205], ["Minor prophets", 28, 39, 255],
  ["Gospels and Acts", 40, 44, 14], ["Letters of Paul", 45, 57, 205], ["General letters", 58, 65, 95], ["Prophecy", 66, 66, 285],
];
// Spines vary a little, like a real shelf, but always the same way for the same book.
const height = (b: Book) => 190 + ((b.id * 37) % 5) * 9;
const width = (b: Book) => Math.round(30 + Math.sqrt(b.chapters) * 4.6);

export function Books() {
  const pos = position.value;
  const [open, setOpen] = useState(pos.book);
  const [old, setOld] = useState(book(pos.book)!.old);
  const panel = useRef<HTMLDivElement>(null);
  const b = book(open)!;
  const marked = new Set(bookmarks.value.filter((x) => bookOf(x[0]) === open).map((x) => chapterOf(x[0])));
  const first = useRef(true);
  useEffect(() => { if (first.current) { first.current = false; return; } panel.current?.scrollIntoView({ block: "nearest", behavior: "smooth" }); }, [open]);
  const switchTo = (o: boolean) => { setOld(o); if (b.old !== o) setOpen(o ? 1 : 40); };
  return (
    <div class="page books">
      <TopBar title="Books" sub="66 books, 1,189 chapters" />
      <Segmented label="Testament" value={old ? 0 : 1} onChange={(v) => switchTo(v === 0)} options={[{ value: 0, label: "Old Testament" }, { value: 1, label: "New Testament" }]} />
      <div class="chapters" ref={panel}>
        <h2>{b.name}</h2>
        <div class="chapter-grid" role="group" aria-label={`Chapters of ${b.name}`}>
          {Array.from({ length: b.chapters }, (_, i) => i + 1).map((c) => (
            <button type="button" class={cx(pos.book === open && pos.chapter === c && "on", marked.has(c) && "marked")} aria-label={`${b.name} ${c}${marked.has(c) ? ", bookmarked" : ""}`} onClick={() => openVerse(verseId(open, c, 0))}>{c}</button>
          ))}
        </div>
      </div>
      <div class="shelves">
        {SECTIONS.filter((s) => (s[1] < 40) === old).map(([name, lo, hi, hue]) => (
          <section class="shelf" style={{ "--hue": hue }}>
            <div class="spines">
              {books.slice(lo - 1, hi).map((x) => (
                <button type="button" class={cx("spine", x.id === open && "out")} aria-pressed={x.id === open} title={`${x.name}, ${x.chapters} chapter${x.chapters === 1 ? "" : "s"}`}
                  style={{ "--sw": width(x) + "px", "--sh": height(x) + "px" }} onClick={() => setOpen(x.id)}>
                  <span><i /><b>{x.name}</b><i /></span>
                </button>
              ))}
            </div>
            <h3>{name}</h3>
          </section>
        ))}
      </div>
    </div>
  );
}
