import { useEffect, useRef, useState } from "preact/hooks";
import { idLabel, places as allPlaces, placesForChapter, placesForVerse, refLabel, verseId, verses, type Place } from "../data";
import { Icon } from "../icons";
import { createMap, CREDIT, fit, flyTo, FONT, pinImage, point, setData, type MapGL } from "../map";
import { route } from "../router";
import { dark, hasWebGL, reducedMotion, slowGraphics, threeD } from "../theme";
import { back, Btn, Chip, Chips, go, IconButton, openVerse, Spinner, to, useAsync } from "../ui";

const MANY = 120;
export function MapFrame({ host, children, note }: { host: { current: HTMLDivElement | null }; children: preact.ComponentChildren; note: string }) {
  return <div class="map-page"><div class="map" ref={host} />{!hasWebGL() && <p class="no-map">Your browser can't draw maps. The lists still work.</p>}{children}<p class="credit">{note}{CREDIT}</p></div>;
}

export function Atlas() {
  const q = route.value.query, n = (k: string) => +(q.get(k) ?? 0);
  const [passage] = useState({ b: n("book"), c: n("chapter"), v: n("verse"), place: n("place") });
  const { b, c, v } = passage, has = b > 0 && c > 0;
  const [scope, setScope] = useState<"verse" | "chapter" | "all">(!has ? "all" : v ? "verse" : "chapter");
  const [selected, setSelected] = useState<Place | null>(null);
  const [query, setQuery] = useState("");
  const { data: every } = useAsync(allPlaces, []);
  const { data: list } = useAsync(async () => ({ scope, places: await (scope === "verse" ? placesForVerse(verseId(b, c, v)) : scope === "chapter" ? placesForChapter(b, c) : allPlaces()) }), [scope]);
  const shown = list?.scope === scope ? list.places : undefined;
  const host = useRef<HTMLDivElement>(null);
  const [view, setView] = useState<{ map: MapGL; simple: boolean } | null>(null);
  const isDark = dark.value, deep = threeD.value && !slowGraphics(), still = reducedMotion.value;

  const pick = (p: Place) => {
    setQuery("");
    if (scope !== "all" && !shown?.some((x) => x.id === p.id)) setScope("all");
    setSelected(p);
    if (view) flyTo(view.map, p, Math.max(view.map.getZoom(), 9.3), still);
  };
  const pickRef = useRef<(id: number | null) => void>(() => {});
  pickRef.current = (id) => { const p = every?.find((x) => x.id === id); if (p) pick(p); else setSelected(null); };

  const camera = useRef<{ center: [number, number]; zoom: number }>({ center: [35.23, 31.78], zoom: 5.4 });
  const fitted = useRef<unknown>(null);
  useEffect(() => {
    if (!hasWebGL()) return;
    let live = true, made: MapGL | undefined;
    createMap(host.current!, { dark: isDark, deep, still, ...camera.current }, () => live).then((m) => {
      if (!m) return;
      const { map } = m;
      made = map;
      const label = { "text-font": FONT, "text-anchor": "left" as const }, ink = { "text-color": isDark ? "#f1f3f4" : "#2f2a22", "text-halo-color": isDark ? "#202124" : "#ffffff" };
      for (const s of ["places", "selected"]) map.addSource(s, { type: "geojson", data: { type: "FeatureCollection", features: [] } });
      map.addImage("pin", pinImage(1), { pixelRatio: 2 });
      map.addImage("pin-big", pinImage(1.35), { pixelRatio: 2 });
      map.addLayer({ id: "dots", type: "circle", source: "places", paint: { "circle-radius": ["interpolate", ["linear"], ["zoom"], 3, 3.5, 9, 7], "circle-color": "#ea4335", "circle-stroke-color": "#fff", "circle-stroke-width": 1.5 } });
      map.addLayer({ id: "dot-names", type: "symbol", source: "places", minzoom: 7, layout: { ...label, "text-field": ["get", "name"], "text-size": 12, "text-offset": [0.9, 0], "text-optional": true }, paint: { ...ink, "text-halo-width": 1.5 } });
      map.addLayer({ id: "pins", type: "symbol", source: "places", layout: { ...label, "icon-image": "pin", "icon-anchor": "bottom", "icon-allow-overlap": true, "text-field": ["get", "name"], "text-size": 13, "text-offset": [1.1, -1.9], "text-optional": true }, paint: { ...ink, "text-halo-width": 1.6 } });
      map.addLayer({ id: "sel-pin", type: "symbol", source: "selected", layout: { ...label, "icon-image": "pin-big", "icon-anchor": "bottom", "icon-allow-overlap": true, "text-field": ["get", "name"], "text-size": 16, "text-offset": [1.2, -2.1], "text-allow-overlap": true }, paint: { ...ink, "text-halo-width": 2 } });
      const layers = ["sel-pin", "pins", "dots"];
      map.on("click", (e) => {
        const r = 14, f = map.queryRenderedFeatures([[e.point.x - r, e.point.y - r], [e.point.x + r, e.point.y + r]], { layers })[0];
        pickRef.current(f ? +f.properties.id : null);
      });
      for (const l of layers) { map.on("mouseenter", l, () => (map.getCanvas().style.cursor = "pointer")); map.on("mouseleave", l, () => (map.getCanvas().style.cursor = "")); }
      map.on("moveend", () => { const at = map.getCenter(); camera.current = { center: [at.lng, at.lat], zoom: map.getZoom() }; });
      setView(m);
    });
    return () => { live = false; setView(null); made?.remove(); };
  }, [isDark, deep, still]);

  const showAll = (places: Place[]) => {
    if (!view) return;
    if (places.length > MANY) flyTo(view.map, { lat: 31.6, lon: 35.3 }, 5.8, still); else fit(view.map, places, 8.6, still);
  };
  // The place asked for, or the only one, opens on its own; the lists don't wait for the map.
  const opened = useRef<Place[] | null>(null), wanted = useRef<Place | undefined>(undefined);
  useEffect(() => {
    if (!shown || opened.current === shown) return;
    const target = !opened.current && passage.place ? shown.find((p) => p.id === passage.place) : shown.length === 1 ? shown[0] : undefined;
    opened.current = shown;
    wanted.current = target;
    if (target) setSelected(target);
  }, [shown]);
  useEffect(() => {
    if (!view || !shown) return;
    const many = shown.length > MANY;
    setData(view.map, "places", shown.filter((p) => p.id !== selected?.id).map((p) => point(p.lon, p.lat, { id: p.id, name: p.name })));
    setData(view.map, "selected", selected ? [point(selected.lon, selected.lat, { id: selected.id, name: selected.name })] : []);
    for (const [l, on] of [["dots", many], ["dot-names", many], ["pins", !many]] as const) view.map.setLayoutProperty(l, "visibility", on ? "visible" : "none");
    if (fitted.current === shown) return;
    fitted.current = shown;
    const at = selected ?? wanted.current;
    if (at) flyTo(view.map, at, Math.max(view.map.getZoom(), 9.3), still); else showAll(shown);
  }, [view, shown, selected]);

  const text = query.trim().toLowerCase();
  const suggestions = text.length < 2 || !every ? [] : every.filter((p) => p.name.toLowerCase().includes(text)).sort((x, y) => +y.name.toLowerCase().startsWith(text) - +x.name.toLowerCase().startsWith(text)).slice(0, 30);
  const scopes = !has ? [] : ([["verse", "This verse"], ["chapter", "This chapter"], ["all", "All places"]] as const).slice(v ? 0 : 1);
  const hint = scope === "verse" ? `Places in ${refLabel(b, c, v)}` : scope === "chapter" ? `Places in ${refLabel(b, c)}` : "Search Bible places";
  return (
    <MapFrame host={host} note={(view?.simple ? "Showing the simple map: the detailed one couldn't be reached. " : "") + (threeD.value && slowGraphics() ? "Flat map: this browser isn't using a graphics card. " : "")}>
      <div class="map-top">
        <form class="field map-field" role="search" onSubmit={(e) => { e.preventDefault(); if (suggestions[0]) pick(suggestions[0]); }}>
          <IconButton icon="back" label="Back" onClick={back} />
          <input value={query} placeholder={hint} aria-label="Search Bible places" autocomplete="off" onInput={(e) => setQuery(e.currentTarget.value)} />
          {query ? <IconButton icon="close" label="Clear" onClick={() => setQuery("")} /> : <b class="count-dot">{shown?.length ?? "…"}</b>}
        </form>
        {suggestions.length > 0 ? (
          <div class="suggest">{suggestions.map((p) => <button type="button" key={p.id} onClick={() => pick(p)}><Icon name="place" size={20} /><span><b>{p.name}</b><small>{p.region}</small></span></button>)}</div>
        ) : scopes.length > 0 && <Chips label="Which places">{scopes.map(([k, l]) => <Chip on={scope === k} onClick={() => { setSelected(null); setScope(k); }}>{l}</Chip>)}</Chips>}
      </div>
      <div class="map-bottom">
        {selected ? <PlaceSheet p={selected} key={selected.id} onClose={() => setSelected(null)} /> : (
          <div class="map-card">
            <h2>{!shown ? "Finding places" : !shown.length ? "No places here" : `${shown.length.toLocaleString()} place${shown.length === 1 ? "" : "s"}${scope === "all" ? "" : " mentioned"}`}</h2>
            {!shown ? <Spinner /> : !shown.length ? <p class="muted">No mapped places are named here. Try a wider choice above.</p> : scope === "all" ? <p class="muted">Tap a dot or search by name. Drag to move{deep ? (matchMedia("(pointer: coarse)").matches ? ", with two fingers to tilt" : ", with the right button to tilt") : ""}.</p> : (
              <div class="place-strip">{shown.map((p) => <button type="button" class="place-tile" key={p.id} onClick={() => pick(p)}><b><Icon name="place_f" size={18} />{p.name}</b><small class="clamp2">{p.description || p.region}</small></button>)}</div>
            )}
          </div>
        )}
      </div>
      <div class="float-btns map-btns">
        <IconButton icon="route" label="Journeys" onClick={() => go(to.journeys())} />
        <IconButton icon="fit" label="Show all" onClick={() => { setSelected(null); if (shown) showAll(shown); }} />
        <IconButton icon="add" label="Zoom in" onClick={() => view?.map.zoomIn()} /><IconButton icon="remove" label="Zoom out" onClick={() => view?.map.zoomOut()} />
      </div>
    </MapFrame>
  );
}

function PlaceSheet({ p, onClose }: { p: Place; onClose: () => void }) {
  const [all, setAll] = useState(false);
  const { data } = useAsync(async () => (all ? verses(p.verses.slice(0, 60)) : []), [all]);
  return (
    <div class="map-card">
      <div class="row top"><div class="grow"><h2>{p.name}</h2><p class="muted small">{[p.region, `${p.verses.length} verse${p.verses.length === 1 ? "" : "s"}`].filter(Boolean).join(" · ")}</p></div><IconButton icon="close" label="Close" onClick={onClose} /></div>
      {p.description && <p class={all ? "clamp3" : ""}>{p.description}</p>}
      <div class="chips wrap">{p.verses.length > 0 && <Btn kind="tonal" icon="read" onClick={() => openVerse(p.verses[0])}>First mention</Btn>}<Btn kind="outlined" onClick={() => setAll(!all)}>{all ? "Hide verses" : "All verses"}</Btn></div>
      {all && <div class="place-verses">{data?.map((v) => <button type="button" key={v.id} onClick={() => openVerse(v.id)}><b class="ref">{idLabel(v.id)}</b>{v.text}</button>)}{p.verses.length > 60 && <p class="muted small">Showing the first 60.</p>}</div>}
    </div>
  );
}
