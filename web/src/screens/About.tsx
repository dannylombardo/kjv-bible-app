import { useRef, useState } from "preact/hooks";
import { canSave, removeSaved, savedShare, saveAll, totalSize } from "../offline";
import { backup, restore } from "../store";
import { Btn, say, TopBar, useAsync } from "../ui";

const CREDITS: [string, string][] = [
  ["King James Version", "Public domain."],
  ["Hebrew Old Testament, Greek New Testament, word-by-word translation, lexicons and Bible places", "STEP Bible (STEPBible.org), data by Tyndale House Cambridge. Licensed CC BY 4.0. github.com/STEPBible/STEPBible-Data. The Greek shown is the Textus Receptus wording that underlies the KJV."],
  ["Cross references", "OpenBible.info cross references, CC BY."],
  ["Strong's numbers on KJV words", "Public domain KJV Strong's tagging, aligned from github.com/kaiserlik/kjv."],
  ["Words of Christ in red", "Public domain KJV red-letter markup from the eBible.org KJV, via github.com/seven1m/open-bibles."],
  ["Comparison versions", "Berean Standard Bible (2023) and American Standard Version (1901), both public domain."],
  ["Timeline", "Dated events, reigns and lifetimes from Theographic Bible Metadata by Robert Rouse (theographic.netlify.app), CC BY-SA 4.0, following Ussher's chronology. Eras, prophets, book dates and journeys compiled for this app."],
  ["Webster's 1828 dictionary", "Noah Webster's American Dictionary of the English Language (1828), public domain. Parsed edition from github.com/kayson-argyle/websters_1828."],
  ["Study assistant", "WebLLM (Apache 2.0) running Qwen models by Alibaba (Apache 2.0), downloaded from Hugging Face."],
  ["Place locations", "Based on OpenBible.info geocoding, via STEPBible TIPNR (CC BY 4.0)."],
  ["Maps", "OpenFreeMap vector maps, © OpenMapTiles, © OpenStreetMap contributors. Terrain: Mapzen terrain tiles on AWS, with data from USGS, NOAA and others. Simple map: Natural Earth, public domain. Drawn with MapLibre GL JS (BSD 3-Clause)."],
  ["3D and icons", "three.js (MIT). Material Symbols by Google (Apache 2.0)."],
  ["Fonts", "IM Fell English, Texturina, Literata, Lora, EB Garamond, Crimson Pro, Nunito, Inter, Atkinson Hyperlegible and the other fonts on the Style page, all under open licenses (SIL Open Font License or Apache 2.0)."],
];

export function About() {
  const file = useRef<HTMLInputElement>(null);
  const save = () => {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(new Blob([backup()], { type: "application/json" }));
    a.download = "kjv-bible-backup.json";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 10_000);
  };
  const load = async (f?: File) => {
    if (!f) return;
    try { restore(await f.text()); say("Backup restored"); }
    catch { say("That file isn't a KJV Bible backup"); }
    file.current!.value = "";
  };
  return (
    <div class="page-narrow about">
      <TopBar title="About" sub="KJV Bible" />
      <Offline />
      <section class="card">
        <h2>Your bookmarks and notes</h2>
        <p>Bookmarks, highlights, notes, plans and settings are kept in this browser only. Save a backup before clearing the browser's data, or to move them to another one.</p>
        <div class="chips wrap"><Btn kind="tonal" icon="bookmarks" onClick={save}>Save a backup</Btn><Btn kind="outlined" icon="reset" onClick={() => file.current!.click()}>Restore a backup</Btn></div>
        <input ref={file} type="file" accept=".json,application/json" hidden aria-label="Backup file" onChange={(e) => load(e.currentTarget.files?.[0])} />
      </section>
      <h2>Credits</h2>
      {CREDITS.map(([title, body]) => <div class="credit-row"><h3>{title}</h3><p class="muted">{body}</p></div>)}
    </div>
  );
}
function Offline() {
  const { data, retry } = useAsync(async () => ({ share: await savedShare(), size: await totalSize() }), []);
  const [share, setShare] = useState<number | null>(null);
  const stop = useRef<AbortController | null>(null);
  if (!canSave()) return null;
  const start = async () => {
    stop.current = new AbortController();
    setShare(0);
    try { await saveAll(setShare, stop.current.signal); say("Saved for offline"); }
    catch (e) { if (!stop.current.signal.aborted) say(e instanceof Error ? e.message : "Could not save everything"); stop.current.abort(); }
    setShare(null);
    retry();
  };
  const all = data?.share === 1;
  return (
    <section class="card">
      <h2>{all ? "Saved for offline" : "Use it without a connection"}</h2>
      <p>{all ? "The whole Bible and every study tool work on this device without a connection. Maps show the areas you've already viewed." : `Pages you've opened are kept already. You can also save the whole Bible and every study tool to this device${data ? `, about ${Math.round(data.size / 1e6)} MB` : ""}.`}</p>
      {share !== null ? <><progress value={share} max={1} /><div class="row"><span class="grow muted small">{Math.floor(share * 100)}%</span><Btn onClick={() => stop.current?.abort()}>Stop</Btn></div></>
        : all ? <Btn onClick={async () => { await removeSaved(); retry(); }}>Remove the saved copy</Btn>
        : <Btn kind="filled" onClick={start}>{data && data.share > 0.05 ? "Save the rest" : "Save everything"}</Btn>}
    </section>
  );
}
