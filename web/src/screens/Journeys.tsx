import type * as GeoJSON from "geojson";
import { useEffect, useRef, useState } from "preact/hooks";
import { idLabel, journeys as allJourneys, spanLabel, verse, type Journey, type Stop } from "../data";
import { Icon } from "../icons";
import { createMap, fit, flyTo, FONT, point, setData, type MapGL } from "../map";
import { note, route } from "../router";
import { dark, hasWebGL, reducedMotion, slowGraphics, threeD } from "../theme";
import { back, Btn, cx, go, IconButton, openVerse, Sheet, to, useAsync } from "../ui";
import { MapFrame } from "./Atlas";

const bearing = (a: Stop, b: Stop) => {
  const r = Math.PI / 180, d = (b.lon - a.lon) * r;
  return (Math.atan2(Math.sin(d) * Math.cos(b.lat * r), Math.cos(a.lat * r) * Math.sin(b.lat * r) - Math.sin(a.lat * r) * Math.cos(b.lat * r) * Math.cos(d)) / r + 360) % 360;
};

export function Journeys() {
  const { data: list } = useAsync(allJourneys, []);
  const [id, setId] = useState(+(route.value.query.get("id") ?? 0));
  const [step, setStep] = useState(0); // 0 is the introduction, then one per stop
  const [playing, setPlaying] = useState(false);
  const [picking, setPicking] = useState(false);
  const j = list?.find((x) => x.id === id) ?? list?.[0];
  const stop = j?.stops[step - 1];
  const host = useRef<HTMLDivElement>(null);
  const [view, setView] = useState<{ map: MapGL; simple: boolean } | null>(null);
  const isDark = dark.value, deep = threeD.value && !slowGraphics(), still = reducedMotion.value;
  const pick = useRef<(seq: number) => void>(() => {});
  pick.current = (seq) => { setPlaying(false); setStep(seq + 1); };

  useEffect(() => {
    if (!hasWebGL()) return;
    let live = true, made: MapGL | undefined;
    createMap(host.current!, { dark: isDark, deep, still, center: [35.23, 31.78], zoom: 4.4 }, () => live).then((m) => {
      if (!m) return;
      const { map } = m, halo = isDark ? "#202124" : "#ffffff";
      made = map;
      for (const s of ["route", "done", "stops", "current"]) map.addSource(s, { type: "geojson", data: { type: "FeatureCollection", features: [] } });
      const round = { "line-cap": "round" as const, "line-join": "round" as const };
      map.addLayer({ id: "route-casing", type: "line", source: "route", layout: round, paint: { "line-color": halo, "line-width": 7, "line-opacity": 0.85 } });
      map.addLayer({ id: "route-line", type: "line", source: "route", layout: { "line-join": "round" }, paint: { "line-color": ["get", "color"], "line-width": 4, "line-dasharray": [2, 1.2] } });
      map.addLayer({ id: "done-line", type: "line", source: "done", layout: round, paint: { "line-color": ["get", "color"], "line-width": 6 } });
      map.addLayer({ id: "glow", type: "circle", source: "current", paint: { "circle-radius": 26, "circle-color": ["get", "color"], "circle-opacity": 0.3 } });
      map.addLayer({ id: "stops", type: "circle", source: "stops", paint: { "circle-radius": 12, "circle-color": ["get", "color"], "circle-stroke-color": halo, "circle-stroke-width": 2 } });
      map.addLayer({ id: "numbers", type: "symbol", source: "stops", layout: { "text-field": ["get", "n"], "text-font": FONT, "text-size": 11.5, "text-allow-overlap": true, "text-ignore-placement": true }, paint: { "text-color": "#ffffff" } });
      map.addLayer({ id: "names", type: "symbol", source: "stops", layout: { "text-field": ["get", "name"], "text-font": FONT, "text-size": 13, "text-anchor": "left", "text-offset": [1.2, 0], "text-optional": true }, paint: { "text-color": isDark ? "#f1f3f4" : "#2f2a22", "text-halo-color": halo, "text-halo-width": 1.6 } });
      map.on("click", "stops", (e) => { const f = e.features?.[0]; if (f) pick.current(+f.properties.seq); });
      map.on("mouseenter", "stops", () => (map.getCanvas().style.cursor = "pointer"));
      map.on("mouseleave", "stops", () => (map.getCanvas().style.cursor = ""));
      setView(m);
    });
    return () => { live = false; setView(null); made?.remove(); };
  }, [isDark, deep, still]);

  const line = (stops: Stop[]): GeoJSON.Feature[] => (stops.length > 1 ? [{ type: "Feature", properties: { color: j!.color }, geometry: { type: "LineString", coordinates: stops.map((s) => [s.lon, s.lat]) } }] : []);
  useEffect(() => {
    if (!view || !j) return;
    setData(view.map, "route", line(j.stops));
    // Number each place once, with every visit ("2,6"), so return visits don't stack.
    const visits = new Map<string, Stop[]>();
    for (const s of j.stops) visits.set(`${s.lat},${s.lon}`, [...(visits.get(`${s.lat},${s.lon}`) ?? []), s]);
    setData(view.map, "stops", [...visits.values()].map((v) => {
      const n = v.map((s) => s.seq + 1).join(",");
      return point(v[0].lon, v[0].lat, { seq: v[0].seq, n: n.length > 5 ? `${v[0].seq + 1}+` : n, name: v[0].name, color: j.color });
    }));
  }, [view, j]);
  useEffect(() => {
    if (!view || !j) return;
    setData(view.map, "done", step > 1 ? line(j.stops.slice(0, step)) : []);
    setData(view.map, "current", stop ? [point(stop.lon, stop.lat, { color: j.color })] : []);
    if (!stop) { if (deep) view.map.setBearing(0); return fit(view.map, j.stops, 9, still); }
    const before = j.stops[step - 2], after = j.stops[step];
    // Following the journey, the camera turns to face the way ahead.
    const ahead = playing && deep ? (after && (after.lat !== stop.lat || after.lon !== stop.lon) ? bearing(stop, after) : before ? bearing(before, stop) : undefined) : undefined;
    flyTo(view.map, stop, Math.min(9.5, Math.max(view.map.getZoom(), 7.4)), still, ahead === undefined ? {} : { bearing: ahead, pitch: 62 });
  }, [view, j, step]);
  useEffect(() => {
    if (!playing || !j) return;
    if (step >= j.stops.length) { setPlaying(false); return; }
    const t = setTimeout(() => setStep(step + 1), step === 0 ? 700 : 3400);
    return () => clearTimeout(t);
  }, [playing, step, j]);

  const choose = (x: Journey) => { setPicking(false); setPlaying(false); setStep(0); setId(x.id); note(to.journeys(x.id)); };
  const strip = useRef<HTMLDivElement>(null);
  useEffect(() => { strip.current?.querySelector(".on")?.scrollIntoView({ block: "nearest", inline: "center", behavior: still ? "auto" : "smooth" }); }, [step, j]);
  return (
    <MapFrame host={host} note={(view?.simple ? "Showing the simple map: the detailed one couldn't be reached. " : "") + (threeD.value && slowGraphics() ? "Flat map: this browser isn't using a graphics card. " : "")}>
      <div class="map-top">
        <div class="field map-field journey-field">
          <IconButton icon="back" label="Back" onClick={back} />
          <button type="button" class="grow" onClick={() => setPicking(true)}><i class="dot" style={{ background: j?.color }} /><span><b>{j?.name ?? "Journeys"}</b><small>{j && `${spanLabel(j.start, j.end)} · ${j.stops.length} stops`}</small></span><Icon name="down" /></button>
        </div>
      </div>
      {j && (
        <div class="map-bottom">
          <div class="map-card journey-card" style={{ "--tint": j.color }}>
            {stop ? <StopCard s={stop} key={step} /> : <><h2>{j.name}</h2><p>{j.about}</p>{j.verse > 0 && <Btn icon="read" onClick={() => openVerse(j.verse)}>{idLabel(j.verse)}</Btn>}</>}
            <div class="row"><Btn kind="filled" icon={playing ? "pause" : "play"} onClick={() => { if (!playing && step >= j.stops.length) setStep(0); setPlaying(!playing); }}>{playing ? "Pause" : "Follow the journey"}</Btn><span class="grow" />
              <IconButton icon="left" label="Previous stop" disabled={step === 0} onClick={() => { setPlaying(false); setStep(step - 1); }} /><IconButton icon="right" label="Next stop" disabled={step >= j.stops.length} onClick={() => { setPlaying(false); setStep(step + 1); }} /></div>
            <div class="stop-strip" ref={strip}>
              <button type="button" class={cx(step === 0 && "on")} onClick={() => { setPlaying(false); setStep(0); }}><i><Icon name="route" size={16} /></i>Whole route</button>
              {j.stops.map((s, i) => <button type="button" key={s.seq} class={cx(step === i + 1 && "on")} onClick={() => { setPlaying(false); setStep(i + 1); }}><i>{i + 1}</i>{s.name}</button>)}
            </div>
          </div>
        </div>
      )}
      <div class="float-btns map-btns"><IconButton icon="map" label="Bible atlas" onClick={() => go(to.map())} /><IconButton icon="add" label="Zoom in" onClick={() => view?.map.zoomIn()} /><IconButton icon="remove" label="Zoom out" onClick={() => view?.map.zoomOut()} /></div>
      {picking && <Sheet label="Choose a journey" onClose={() => setPicking(false)}><h2>Choose a journey</h2>{list?.map((x) => (
        <button type="button" class={cx("list-row wide-hit", x === j && "chosen")} key={x.id} onClick={() => choose(x)}><i class="dot" style={{ background: x.color }} /><span class="grow"><b>{x.name}</b><small>{spanLabel(x.start, x.end)} · {x.stops.length} stops</small></span></button>
      ))}</Sheet>}
    </MapFrame>
  );
}
function StopCard({ s }: { s: Stop }) {
  const { data } = useAsync(() => verse(s.verse), [s]);
  return (
    <>
      <div class="row"><i class="stop-n">{s.seq + 1}</i><h2 class="grow">{s.name}</h2></div>
      {s.note && <p>{s.note}</p>}
      <button type="button" class="stop-verse" onClick={() => openVerse(s.verse)}><b class="ref">{idLabel(s.verse)}</b><span class="clamp3">{data?.text ?? " "}</span></button>
      {s.place > 0 && <Btn icon="place" onClick={() => go(to.map({ place: s.place }))}>About {s.name}</Btn>}
    </>
  );
}
