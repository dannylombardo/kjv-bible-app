import { useEffect, useMemo, useState } from "preact/hooks";
import { parseReference, refLabel, search, verseId } from "../data";
import { Icon } from "../icons";
import { route } from "../router";
import { Chip, Chips, Emphasize, Empty, Growing, openVerse, Problem, SearchField, Spinner, useAsync, useDebounced, VerseCard } from "../ui";

// Kept while the site is open, so coming back from a verse shows the same results.
let lastQuery = "", lastPart = -1;

export function Search() {
  const [query, setQuery] = useState(route.value.query.get("q") ?? lastQuery);
  const [part, setPart] = useState(lastPart);
  useEffect(() => { lastQuery = query; lastPart = part; }, [query, part]);
  const q = useDebounced(query, 180);
  const ref = parseReference(query);
  const { data, error, loading, retry } = useAsync(async () => (q.trim().length < 2 ? null : search(q, part)), [q, part]);
  const pattern = useMemo(() => {
    const terms = q.split(/[^\p{L}\p{N}']+/u).filter((t) => t.length >= 2);
    return terms.length ? new RegExp(`\\b(${terms.join("|")})[\\p{L}']*`, "giu") : undefined;
  }, [q]);
  const open = () => ref && openVerse(verseId(ref.book, ref.chapter, ref.verse ?? 0));
  return (
    <div class="page">
      <header class="big-title"><h1>Search</h1></header>
      <SearchField autofocus value={query} onChange={setQuery} onEnter={() => open()} placeholder={'Words, a "phrase", or John 3:16'} />
      <Chips label="Where to search">{["Whole Bible", "Old Testament", "New Testament"].map((n, i) => <Chip on={part === i - 1} onClick={() => setPart(i - 1)}>{n}</Chip>)}</Chips>
      {ref && <button type="button" class="card go-ref tilt" onClick={open}><b class="grow">Go to {refLabel(ref.book, ref.chapter, ref.verse)}</b><Icon name="forward" /></button>}
      {error ? <Problem error={error} retry={retry} /> : loading && data === undefined ? <Spinner /> : null}
      {!query.trim() && <Empty icon="search">Search all 31,102 verses of the King James Bible. Try grace, "the Lord is my shepherd", or Romans 8.</Empty>}
      {data && q.trim() && query.trim() && (
        <>
          <p class="count" role="status">{data.length === 0 ? "No verses found" : data.length >= 1000 ? "1,000+ verses" : `${data.length} verse${data.length === 1 ? "" : "s"}`}</p>
          <div class="verses"><Growing items={data} resetKey={data} render={(v) => <VerseCard v={v} key={v.id}><Emphasize text={v.text} pattern={pattern ?? /$^/g} /></VerseCard>} /></div>
        </>
      )}
    </div>
  );
}
