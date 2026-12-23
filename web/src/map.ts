/** The 3D map behind the atlas and the journeys: a globe with real mountains, on OpenFreeMap or, without a connection, on coastlines kept with the site. */
import type * as GeoJSON from "geojson";
import * as maplibregl from "maplibre-gl";
import "maplibre-gl/dist/maplibre-gl.css";
import workerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url";

maplibregl.setWorkerUrl(workerUrl);
export type MapGL = maplibregl.Map;
export const TERRAIN = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png";
export const CREDIT = "OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors · Terrain: Mapzen, USGS and others";
export const FONT = ["Noto Sans Bold"];

/** A plain map from the site's own coastlines, lakes and rivers. */
function simpleStyle(dark: boolean): maplibregl.StyleSpecification {
  const [sea, land, line, river] = dark ? ["#11222c", "#25282a", "#3f4a50", "#2c4c5d"] : ["#a9d3de", "#f1ebdc", "#c9bd9f", "#8dc0d0"];
  const kind = (k: string): maplibregl.FilterSpecification => ["==", ["get", "k"], k];
  return {
    version: 8,
    sources: { coast: { type: "geojson", data: new URL("coast.json", document.baseURI).href } },
    layers: [
      { id: "background", type: "background", paint: { "background-color": sea } },
      { id: "land", type: "fill", source: "coast", filter: kind("land"), paint: { "fill-color": land } },
      { id: "lakes", type: "fill", source: "coast", filter: kind("lakes"), paint: { "fill-color": sea } },
      { id: "rivers", type: "line", source: "coast", filter: kind("rivers"), paint: { "line-color": river, "line-width": ["interpolate", ["linear"], ["zoom"], 3, 0.6, 9, 2.4] } },
      { id: "shore", type: "line", source: "coast", filter: kind("land"), paint: { "line-color": line, "line-width": 1 } },
    ],
  };
}
async function loadStyle(dark: boolean): Promise<{ style: maplibregl.StyleSpecification; simple: boolean }> {
  try {
    const r = await fetch(`https://tiles.openfreemap.org/styles/${dark ? "dark" : "liberty"}`, { signal: AbortSignal.timeout(7000) });
    if (!r.ok) throw new Error(String(r.status));
    const style = (await r.json()) as maplibregl.StyleSpecification;
    style.layers = style.layers.filter((l) => l.type !== "fill-extrusion" && !l.id.includes("shield")); // modern buildings and road numbers
    for (const l of style.layers) {
      // English place names only, instead of English plus Hebrew or Arabic.
      if (l.type === "symbol" && JSON.stringify(l.layout?.["text-field"] ?? "").includes("name")) {
        l.layout!["text-field"] = ["coalesce", ["get", "name:en"], ["get", "name:latin"], ["get", "name"]];
      }
    }
    return { style, simple: false };
  } catch { return { style: simpleStyle(dark), simple: true }; }
}

export interface MapOptions { dark: boolean; deep: boolean; still: boolean; center: [number, number]; zoom: number }
/** Makes the map, ready for pins and routes. Resolves to null if the page was left first. */
export async function createMap(host: HTMLElement, o: MapOptions, live: () => boolean): Promise<{ map: MapGL; simple: boolean } | null> {
  const { style, simple } = await loadStyle(o.dark);
  if (!live()) return null;
  const map = new maplibregl.Map({
    container: host, style, center: o.center, zoom: o.zoom, minZoom: 1.6, maxZoom: 15, pitch: o.deep ? 48 : 0, maxPitch: 75,
    attributionControl: false, fadeDuration: o.still ? 0 : 200, canvasContextAttributes: { antialias: true },
  });
  if (o.deep) map.addControl(new maplibregl.NavigationControl({ showZoom: false, visualizePitch: true }), "top-right");
  map.addControl(new maplibregl.ScaleControl({ unit: "imperial" }), "bottom-right");
  // A missing tile shouldn't fill the console; the rest of the map carries on.
  map.on("error", () => {});
  await new Promise<void>((done) => map.once("style.load", () => done()));
  if (!live()) { map.remove(); return null; }
  if (o.deep) {
    map.setProjection({ type: "globe" });
    const dem: maplibregl.SourceSpecification = { type: "raster-dem", tiles: [TERRAIN], encoding: "terrarium", tileSize: 256, maxzoom: 12 };
    map.addSource("dem", dem);
    map.addSource("shade", dem);
    // Hills are shaded above the land's own colors and below water, roads and names.
    const layers = map.getStyle().layers;
    const above = layers.find((l) => l.id === "water" || l.id === "lakes" || l.type === "line" || l.type === "symbol")?.id;
    map.addLayer({
      id: "hills", type: "hillshade", source: "shade",
      paint: { "hillshade-exaggeration": o.dark ? 0.6 : 0.5, "hillshade-shadow-color": o.dark ? "#000000" : "#5d4a2f", "hillshade-highlight-color": o.dark ? "#8a939a" : "#fffaf0", "hillshade-accent-color": o.dark ? "#1b1e20" : "#8a7550" },
    }, above);
    map.setTerrain({ source: "dem", exaggeration: 1.5 });
    map.setSky({
      "sky-color": o.dark ? "#0a1420" : "#86b8dc", "horizon-color": o.dark ? "#22303c" : "#e8f1f4", "fog-color": o.dark ? "#161c21" : "#f3eee2",
      "sky-horizon-blend": 0.6, "horizon-fog-blend": 0.6, "fog-ground-blend": 0.75, "atmosphere-blend": ["interpolate", ["linear"], ["zoom"], 0, 0.9, 6, 0.5, 8, 0],
    });
  }
  return { map, simple };
}

/** A rounded pin with a lit side, drawn at twice its size so it stays sharp. */
export function pinImage(scale: number): ImageData {
  const k = 2 * scale, w = 30 * k, h = 44 * k, cv = document.createElement("canvas");
  cv.width = w; cv.height = h;
  const g = cv.getContext("2d")!;
  g.scale(k, k);
  g.fillStyle = "rgba(0,0,0,.28)";
  g.beginPath(); g.ellipse(15, 41, 7, 2.4, 0, 0, 7); g.fill();
  const body = g.createRadialGradient(10, 9, 1, 15, 15, 17);
  body.addColorStop(0, "#ff9a8c"); body.addColorStop(0.35, "#ea4335"); body.addColorStop(1, "#a31a0e");
  g.fillStyle = body;
  g.beginPath(); g.moveTo(15, 41); g.bezierCurveTo(12, 30, 2, 24, 2, 14); g.arc(15, 14, 13, Math.PI, 0); g.bezierCurveTo(28, 24, 18, 30, 15, 41); g.fill();
  g.fillStyle = "#7c1209"; g.beginPath(); g.arc(15, 14, 4.6, 0, 7); g.fill();
  g.fillStyle = "rgba(255,255,255,.55)"; g.beginPath(); g.ellipse(9.6, 7.4, 3, 1.7, -0.7, 0, 7); g.fill();
  return g.getImageData(0, 0, w, h);
}
export const point = (lon: number, lat: number, properties: Record<string, unknown>): GeoJSON.Feature => ({ type: "Feature", geometry: { type: "Point", coordinates: [lon, lat] }, properties });
export const collection = (features: GeoJSON.Feature[]): GeoJSON.FeatureCollection => ({ type: "FeatureCollection", features });
export const setData = (map: MapGL, source: string, features: GeoJSON.Feature[]) => (map.getSource(source) as maplibregl.GeoJSONSource | undefined)?.setData(collection(features));

/** Space to keep clear around the map's edges for the panels. */
export const padding = () => (innerWidth >= 840 ? { left: 430, right: 90, top: 60, bottom: 60 } : { left: 40, right: 60, top: 150, bottom: 270 });
export function fit(map: MapGL, points: { lat: number; lon: number }[], maxZoom: number, still: boolean) {
  if (!points.length) return;
  const b = new maplibregl.LngLatBounds();
  points.forEach((p) => b.extend([p.lon, p.lat]));
  map.fitBounds(b, { padding: padding(), maxZoom, pitch: map.getPitch(), bearing: map.getBearing(), duration: still ? 0 : 1100 });
}
export function flyTo(map: MapGL, p: { lat: number; lon: number }, zoom: number, still: boolean, more: { bearing?: number; pitch?: number } = {}) {
  const pad = padding();
  // Shift the target into the clear part of the window, without leaving padding set on the map.
  map.flyTo({ center: [p.lon, p.lat], zoom, ...more, offset: [(pad.left - pad.right) / 2, (pad.top - pad.bottom) / 2], duration: still ? 0 : 1500, essential: !still });
}
