// The atlas map. The app sends it places, journeys and what is selected; it reports clicks back.
import * as maplibregl from './maplibre-gl.mjs';

maplibregl.setWorkerUrl(new URL('./maplibre-gl-worker.mjs', location.href).href);

const send = message => window.chrome?.webview?.postMessage(message);
const HOLY_LAND = [[34.0, 30.9], [36.4, 33.4]];
const STILL = matchMedia('(prefers-reduced-motion: reduce)').matches;

const state = { dark: false, places: [], shown: null, selected: 0, journey: null, stop: -1, online: false };
let map, land, attempt = 0, frame = 0;

// ---------------------------------------------------------------- Base maps

/** The map that ships with the app: Natural Earth coastlines, lakes and rivers. */
async function offlineStyle() {
  land ??= await (await fetch('land.json')).json();
  const [water, ground, river] = state.dark ? ['#0f1c26', '#23282b', '#1d3a4d'] : ['#cfe0ea', '#f4efe3', '#9dc3d8'];
  const kind = k => ['==', ['get', 'kind'], k];
  return {
    version: 8,
    sources: { land: { type: 'geojson', data: land, attribution: 'Natural Earth' } },
    layers: [
      { id: 'water', type: 'background', paint: { 'background-color': water } },
      { id: 'land', type: 'fill', source: 'land', filter: kind('land'), paint: { 'fill-color': ground } },
      { id: 'coast', type: 'line', source: 'land', filter: kind('land'), paint: { 'line-color': river, 'line-width': 1 } },
      { id: 'rivers', type: 'line', source: 'land', filter: kind('rivers'), paint: { 'line-color': river, 'line-width': ['interpolate', ['linear'], ['zoom'], 4, 0.6, 9, 2.5] } },
      { id: 'lakes', type: 'fill', source: 'land', filter: kind('lakes'), paint: { 'fill-color': water, 'fill-outline-color': river } },
    ],
  };
}

/** OpenStreetMap in full detail, with English names and without modern shops and road numbers. */
async function onlineStyle() {
  const url = `https://tiles.openfreemap.org/styles/${state.dark ? 'dark' : 'liberty'}`;
  const response = await fetch(url, { signal: AbortSignal.timeout(8000) });
  if (!response.ok) throw new Error(`${response.status}`);
  const style = await response.json();
  const clutter = new Set(['poi', 'transportation_name', 'housenumber', 'aerodrome_label', 'aeroway']);
  style.layers = style.layers.filter(l => !clutter.has(l['source-layer']));
  for (const l of style.layers) {
    const text = l.layout?.['text-field'];
    if (text && JSON.stringify(text).includes('name')) l.layout['text-field'] = ['coalesce', ['get', 'name:en'], ['get', 'name_en'], ['get', 'name:latin'], ['get', 'name']];
  }
  return style;
}

async function loadBase() {
  const mine = ++attempt;
  let style;
  try {
    style = await onlineStyle();
    state.online = true;
  } catch {
    style = await offlineStyle();
    state.online = false;
  }
  if (mine !== attempt) return;
  document.getElementById('note').hidden = state.online;
  if (map) {
    map.setStyle(style, { diff: false });
  } else {
    map = window.atlas = new maplibregl.Map({
      container: 'map', style, bounds: HOLY_LAND, minZoom: 2.5, maxZoom: 15, attributionControl: { compact: true }, dragRotate: false, pitchWithRotate: false,
    });
    map.touchZoomRotate.disableRotation();
    map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-right');
    map.addControl(new maplibregl.ScaleControl({ maxWidth: 120, unit: navigator.language === 'en-US' ? 'imperial' : 'metric' }), 'bottom-right');
    wire();
  }
  map.once('styledata', () => { addLayers(); draw(); });
  map.once('idle', () => send({ type: 'drawn', online: state.online }));
}

// ---------------------------------------------------------------- Places and journeys

const empty = { type: 'FeatureCollection', features: [] };
const collection = features => ({ type: 'FeatureCollection', features });
const point = (lon, lat, properties) => ({ type: 'Feature', geometry: { type: 'Point', coordinates: [lon, lat] }, properties });
const path = coordinates => ({ type: 'Feature', geometry: { type: 'LineString', coordinates }, properties: {} });

function addLayers() {
  if (map.getSource('places')) return;
  const font = state.online ? ['Noto Sans Bold'] : ['Segoe UI Semibold', 'Segoe UI', 'sans-serif'];
  const plain = state.online ? ['Noto Sans Regular'] : ['Segoe UI', 'sans-serif'];
  const [ink, halo, pin] = state.dark ? ['#ffffff', '#16191b', '#f0b45a'] : ['#2b2118', '#ffffff', '#a4480f'];
  for (const id of ['places', 'route', 'done', 'stops', 'selected']) map.addSource(id, { type: 'geojson', data: empty });
  map.addLayer({
    id: 'place-dots', type: 'circle', source: 'places',
    paint: {
      'circle-color': pin, 'circle-stroke-color': halo, 'circle-stroke-width': 1.2,
      'circle-radius': ['interpolate', ['linear'], ['zoom'], 5, ['case', ['get', 'few'], 5, 2.5], 10, 6],
    },
  });
  map.addLayer({
    id: 'place-names', type: 'symbol', source: 'places',
    layout: {
      'text-field': ['get', 'name'], 'text-font': plain, 'text-size': ['interpolate', ['linear'], ['zoom'], 6, 12, 11, 15],
      'text-variable-anchor': ['left', 'right', 'top', 'bottom'], 'text-radial-offset': 0.7, 'text-justify': 'auto', 'symbol-sort-key': ['get', 'rank'],
    },
    paint: { 'text-color': ink, 'text-halo-color': halo, 'text-halo-width': 1.6 },
  });
  const line = { 'line-cap': 'round', 'line-join': 'round' };
  const color = state.journey?.color ?? pin;
  map.addLayer({ id: 'route', type: 'line', source: 'route', layout: line, paint: { 'line-color': color, 'line-width': 3, 'line-opacity': 0.45, 'line-dasharray': [1, 2] } });
  map.addLayer({ id: 'done', type: 'line', source: 'done', layout: line, paint: { 'line-color': color, 'line-width': 4 } });
  map.addLayer({
    id: 'stop-dots', type: 'circle', source: 'stops',
    paint: { 'circle-color': color, 'circle-stroke-color': '#ffffff', 'circle-stroke-width': ['case', ['get', 'here'], 3, 1.5], 'circle-radius': ['case', ['get', 'here'], 15, 11] },
  });
  map.addLayer({
    id: 'stop-numbers', type: 'symbol', source: 'stops',
    layout: { 'text-field': ['get', 'first'], 'text-font': font, 'text-size': 12, 'text-allow-overlap': true, 'text-ignore-placement': true },
    paint: { 'text-color': '#ffffff' },
  });
  map.addLayer({
    id: 'stop-names', type: 'symbol', source: 'stops',
    layout: {
      'text-field': ['get', 'label'], 'text-font': font, 'text-size': 13, 'text-variable-anchor': ['left', 'right', 'top', 'bottom'], 'text-radial-offset': 1.4,
      'text-justify': 'auto', 'symbol-sort-key': ['get', 'order'],
    },
    paint: { 'text-color': ink, 'text-halo-color': halo, 'text-halo-width': 1.8 },
  });
  map.addLayer({
    id: 'selected-dot', type: 'circle', source: 'selected',
    paint: { 'circle-color': pin, 'circle-radius': 9, 'circle-stroke-color': '#ffffff', 'circle-stroke-width': 3 },
  });
  map.addLayer({
    id: 'selected-name', type: 'symbol', source: 'selected',
    layout: { 'text-field': ['get', 'name'], 'text-font': font, 'text-size': 16, 'text-anchor': 'top', 'text-offset': [0, 0.9], 'text-allow-overlap': true },
    paint: { 'text-color': ink, 'text-halo-color': halo, 'text-halo-width': 2 },
  });
}

function draw() {
  if (!map?.getSource('places')) return;
  const { journey, places, shown, selected } = state;
  const few = shown !== null && shown.size < 60;
  map.getSource('places').setData(journey ? empty : collection(places.filter(p => (!shown || shown.has(p.id)) && p.id !== selected)
    .map(p => point(p.lon, p.lat, { id: p.id, name: p.name, few, rank: -p.verses }))));
  const chosen = places.find(p => p.id === selected);
  map.getSource('selected').setData(chosen && !journey ? collection([point(chosen.lon, chosen.lat, chosen)]) : empty);
  if (!journey) {
    for (const id of ['route', 'done', 'stops']) map.getSource(id).setData(empty);
    return;
  }
  for (const [layer, property] of [['route', 'line-color'], ['done', 'line-color'], ['stop-dots', 'circle-color']]) map.setPaintProperty(layer, property, journey.color);
  const at = journey.stops.map(s => [s.lon, s.lat]);
  map.getSource('route').setData(at.length > 1 ? path(at) : empty);
  travelled(state.stop);
  // A town visited more than once gets one marker with every number on it.
  const towns = new Map();
  journey.stops.forEach((s, i) => {
    const key = `${s.lon.toFixed(2)},${s.lat.toFixed(2)}`;
    if (!towns.has(key)) towns.set(key, { ...s, numbers: [] });
    towns.get(key).numbers.push(i);
  });
  map.getSource('stops').setData(collection([...towns.values()].map(t => point(t.lon, t.lat, {
    index: t.numbers[0], here: t.numbers.includes(state.stop), order: t.numbers.includes(state.stop) ? -1 : t.numbers[0],
    first: `${(t.numbers.includes(state.stop) ? state.stop : t.numbers[0]) + 1}`,
    label: t.numbers.length > 1 ? `${t.name} (${t.numbers.map(n => n + 1).join(', ')})` : t.name,
  }))));
}

function travelled(upTo) {
  const at = state.journey.stops.map(s => [s.lon, s.lat]);
  const whole = Math.max(0, Math.floor(upTo));
  const line = at.slice(0, whole + 1);
  if (upTo > whole && at[whole + 1]) line.push(at[whole].map((v, k) => v + (at[whole + 1][k] - v) * (upTo - whole)));
  map.getSource('done').setData(upTo > 0 && line.length > 1 ? path(line) : empty);
}

function fit(points, maxZoom = 9) {
  if (points.length === 0) return;
  const bounds = new maplibregl.LngLatBounds(points[0], points[0]);
  points.forEach(p => bounds.extend(p));
  map.fitBounds(bounds, { padding: 70, maxZoom, duration: STILL ? 0 : 900 });
}

function wire() {
  for (const layer of ['place-dots', 'place-names', 'stop-dots', 'stop-names']) {
    map.on('click', layer, e => {
      const p = e.features[0].properties;
      if (e.defaultPrevented) return;
      e.preventDefault();
      send(layer.startsWith('place') ? { type: 'place', id: p.id } : { type: 'stop', index: p.index });
    });
    map.on('mouseenter', layer, () => { map.getCanvas().style.cursor = 'pointer'; });
    map.on('mouseleave', layer, () => { map.getCanvas().style.cursor = ''; });
  }
}

/** Moves to a stop, drawing the road from the last one on the way. */
function goToStop(index, animate) {
  cancelAnimationFrame(frame);
  const from = state.stop, { stops } = state.journey;
  state.stop = index;
  draw();
  const s = stops[index];
  if (!s) return fit(stops.map(t => [t.lon, t.lat]));
  map.easeTo({ center: [s.lon, s.lat], zoom: Math.max(map.getZoom(), 6), duration: STILL ? 0 : 1400 });
  if (STILL || !animate || index !== from + 1) return;
  const began = performance.now();
  const step = now => {
    const t = Math.min(1, (now - began) / 1400);
    travelled(from + t);
    if (t < 1 && state.stop === index) frame = requestAnimationFrame(step);
  };
  step(began);
}

const handlers = {
  start({ dark, places }) {
    Object.assign(state, { dark, places });
    document.body.classList.toggle('dark', dark);
    return loadBase();
  },
  theme({ dark }) {
    if (dark === state.dark) return;
    state.dark = dark;
    document.body.classList.toggle('dark', dark);
    return loadBase();
  },
  // Which places to show (null for all), and the one that is picked.
  places({ ids, selected, move }) {
    Object.assign(state, { shown: ids ? new Set(ids) : null, selected, journey: null, stop: -1 });
    draw();
    if (!move) return;
    const chosen = state.places.find(p => p.id === selected);
    if (chosen) map.flyTo({ center: [chosen.lon, chosen.lat], zoom: Math.max(map.getZoom(), 8), duration: STILL ? 0 : 1200 });
    else if (ids) fit(state.places.filter(p => state.shown.has(p.id)).map(p => [p.lon, p.lat]));
    else map.fitBounds(HOLY_LAND, { duration: STILL ? 0 : 900 });
  },
  journey({ journey }) {
    cancelAnimationFrame(frame);
    Object.assign(state, { journey, stop: -1, selected: 0 });
    draw();
    fit(journey.stops.map(s => [s.lon, s.lat]));
  },
  stop({ index, animate }) { if (state.journey) goToStop(index, animate); },
};

let queue = Promise.resolve();
const receive = message => { queue = queue.then(() => handlers[message.type]?.(message)).catch(e => send({ type: 'error', text: String(e?.stack ?? e) })); };
window.receive = receive;
window.chrome?.webview?.addEventListener('message', e => receive(e.data));
window.addEventListener('error', e => send({ type: 'error', text: `${e.message}` }));
window.addEventListener('online', () => { if (map && !state.online) loadBase(); });
send({ type: 'ready' });
