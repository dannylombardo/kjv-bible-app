import { useEffect, useState } from "preact/hooks";
import type { ComponentChildren } from "preact";
import { referenceSpans, vocabWord, webster, websterSearch, websterWord } from "../data";
import { route } from "../router";
import { Btn, Empty, go, Growing, IconButton, openVerse, Problem, SearchField, Spinner, to, TopBar, useAsync, useDebounced } from "../ui";

const SAMPLES = ["charity", "conversation", "prevent", "let", "quick", "meat", "suffer", "peculiar", "atonement", "grace", "faith", "righteousness"];
const cap = (w: string) => w[0].toUpperCase() + w.slice(1);
const open = (w: string) => go("dictionary?word=" + encodeURIComponent(w));
let lastQuery = "";

export function Dictionary() {
  const word = route.value.query.get("word");
  const [query, setQuery] = useState(lastQuery);
  useEffect(() => { lastQuery = query; }, [query]);
  const q = useDebounced(query, 180);
  const { data, error, retry } = useAsync(() => websterSearch(q), [q]);
  if (word) return <Entry asked={word} key={word} />;
  return (
    <div class="page">
      <TopBar title="Webster's 1828" sub="American Dictionary of the English Language" />
      <SearchField autofocus value={query} onChange={setQuery} placeholder="Look up a word, or words in a definition" onEnter={() => data?.[0] && open(data[0])} />
      {!query.trim() && (
        <>
          <p class="muted hint">Noah Webster's 1828 dictionary defines English words as they were understood close to the time of the King James Bible, often with Scripture as the example.</p>
          <div class="cards words">{SAMPLES.map((w) => <button type="button" class="card tilt" onClick={() => open(w)}><b>{cap(w)}</b></button>)}</div>
        </>
      )}
      {error && <Problem error={error} retry={retry} />}
      {query.trim() && q.trim() && data && (data.length
        ? <Growing items={data} resetKey={data} render={(w) => <button type="button" class="list-row wide-hit line" key={w} onClick={() => open(w)}><b>{cap(w)}</b></button>} />
        : <Empty icon="study">Nothing in the dictionary matches “{q}”.</Empty>)}
    </div>
  );
}
/** Scripture references in a definition open the verse. */
export function Linked({ text }: { text: string }) {
  const out: ComponentChildren[] = [];
  let last = 0;
  for (const s of referenceSpans(text)) {
    out.push(text.slice(last, s.start), <button type="button" class="ref-link" onClick={() => openVerse(s.id)}>{text.slice(s.start, s.end)}</button>);
    last = s.end;
  }
  return <>{out}{text.slice(last)}</>;
}
function Entry({ asked }: { asked: string }) {
  const { data, error, retry } = useAsync(async () => {
    const word = (await websterWord(asked)) ?? asked.toLowerCase();
    return { word, senses: await webster(word), kjv: await vocabWord(asked) };
  }, [asked]);
  const word = data?.word ?? asked, first = data?.senses[0];
  return (
    <div class="page-narrow">
      <TopBar title="Webster's 1828" sub={cap(word)} actions={<IconButton icon="search" label="Search another word" onClick={() => go("dictionary")} />} />
      {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : !data.senses.length ? <Empty icon="study">Webster's has no entry for “{asked}”.</Empty> : (
        <>
          <div class="focus-verse entry"><h2>{cap(word)}</h2><p class="small">{[first?.pos, first?.etym].filter(Boolean).join(" · ")}</p>
            <div class="row">
              {data.kjv && <Btn icon="spell" onClick={() => go(to.word(asked))}>In {data.kjv.verses.toLocaleString()} KJV verse{data.kjv.verses === 1 ? "" : "s"}</Btn>}
              <Btn icon="spark" onClick={() => go(to.ask(0, `What does "${word}" mean in the King James Bible?`))}>Ask</Btn>
            </div>
          </div>
          <div class="senses">{data.senses.map((s, i) => (
            <div key={i}>{i > 0 && s.pos && data.senses[i - 1].pos !== s.pos && <b class="accent">{s.pos}</b>}<p><b>{s.sense}.</b> <Linked text={s.def} /></p></div>
          ))}</div>
          <p class="muted small">Webster's 1828 American Dictionary of the English Language, public domain. The text comes from a scanned edition and may have small errors.</p>
        </>
      )}
    </div>
  );
}
