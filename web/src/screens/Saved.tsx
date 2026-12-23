import { bookmarkVerses, idLabel, verses, type Verse } from "../data";
import type { IconName } from "../icons";
import { route } from "../router";
import { bookmarks, highlights, removeBookmarks, setHighlight } from "../store";
import { Empty, go, Growing, IconButton, Problem, Spinner, Tabs, TopBar, useAsync, VerseCard } from "../ui";

export function Saved() {
  const tab = +(route.value.query.get("tab") ?? 0) === 1 ? 1 : 0;
  const { data, error, retry } = useAsync(() => (tab ? verses(highlights.value.map((h) => h[0])) : bookmarkVerses(bookmarks.value.map((b) => b[0]))), [tab, tab ? highlights.value : bookmarks.value]);
  const color = new Map(highlights.value);
  const [icon, hint]: [IconName, string] = tab ? ["highlight", "Tap a verse while reading and pick a color to highlight it."] : ["bookmarks", "Tap the ribbon while reading to bookmark a chapter, or tap a verse, then Bookmark."];
  return (
    <div class="page">
      <TopBar title="Saved" />
      <Tabs value={tab} onChange={(t) => go(`saved?tab=${t}`, { replace: true })} options={[`Bookmarks (${bookmarks.value.length})`, `Highlights (${highlights.value.length})`]} />
      <div class="verses spaced">
        {error ? <Problem error={error} retry={retry} /> : !data ? <Spinner /> : !data.length ? <Empty icon={icon}>{hint}</Empty> : (
          <Growing<Verse> items={data} resetKey={tab} render={(v) => (
            <VerseCard v={v} key={v.id} before={tab === 1 && <i class="dot" style={{ background: `var(--hl-solid-${color.get(v.id) ?? 0})` }} />}
              after={<IconButton icon="delete" label={`Remove ${idLabel(v.id)}`} onClick={() => (tab ? setHighlight([v.id], null) : removeBookmarks([v.id]))} />} />
          )} />
        )}
      </div>
    </div>
  );
}
