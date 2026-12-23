/* Keeps the site working without a connection: pages and Bible files already used, or saved from About, come from here. */
const APP = "app", TILES = "tiles", MAX_TILES = 1500;
const TILE_HOSTS = ["tiles.openfreemap.org", "s3.amazonaws.com"];
const scope = self.registration.scope;

self.addEventListener("install", (e) => {
  self.skipWaiting();
  e.waitUntil((async () => {
    const cache = await caches.open(APP);
    const built = await fetch(scope + "built.json", { cache: "no-cache" }).then((r) => (r.ok ? r.json() : []));
    // The page and what it opens with; other screens are kept as they are visited.
    await cache.addAll(["", "built.json", "data/manifest.json", "coast.json", "icon.png", "site.webmanifest", ...built.filter((f) => /assets\/index-.*\.(js|css)$|^fonts\/(inter|lora|literata)\.woff2$/.test(f))].map((f) => scope + f));
    const { version } = await (await cache.match(scope + "data/manifest.json")).json();
    await (await caches.open("data-" + version)).add(`${scope}data/core.json?v=${version}`);
  })().catch(() => {}));
});
self.addEventListener("activate", (e) => e.waitUntil(self.clients.claim()));

async function keep(name, request, response) {
  if (response.ok) { const copy = response.clone(); await (await caches.open(name)).put(request, copy).catch(() => {}); }
  return response;
}
async function savedFirst(name, request) {
  const hit = await caches.match(request.url);
  if (hit && !request.headers.has("range")) return hit;
  return keep(name, request.url, await fetch(request));
}
async function freshFirst(name, request, key = request.url) {
  try { return await keep(name, key, await fetch(request)); }
  catch (error) { const hit = await caches.match(key); if (hit) return hit; throw error; }
}
async function trimTiles() {
  const cache = await caches.open(TILES), keys = await cache.keys();
  for (const k of keys.slice(0, Math.max(0, keys.length - MAX_TILES))) await cache.delete(k);
}
/** A new edition of the Bible files replaces the old one. */
async function manifest(request) {
  const response = await freshFirst(APP, request);
  const { version } = await response.clone().json();
  for (const k of await caches.keys()) if (k.startsWith("data-") && k !== "data-" + version) await caches.delete(k);
  return response;
}
/** Files from older builds of the site, once a new build is in use. */
async function trimApp() {
  const built = new Set(((await fetch(scope + "built.json").then((r) => r.json()))).map((f) => scope + f));
  const cache = await caches.open(APP);
  for (const k of await cache.keys()) if (k.url.startsWith(scope + "assets/") && !built.has(k.url)) await cache.delete(k);
}

self.addEventListener("fetch", (e) => {
  const { request } = e, url = new URL(request.url);
  if (request.method !== "GET") return;
  if (TILE_HOSTS.includes(url.hostname)) {
    const fixed = /\.(png|pbf|jpg|webp)$/.test(url.pathname);
    e.respondWith(fixed ? savedFirst(TILES, request) : freshFirst(TILES, request));
    if (fixed && Math.random() < 0.02) e.waitUntil(trimTiles());
    return;
  }
  if (!request.url.startsWith(scope)) return;
  const path = request.url.slice(scope.length);
  if (request.mode === "navigate") {
    e.respondWith(freshFirst(APP, request, scope));
    e.waitUntil(trimApp().catch(() => {}));
  } else if (path === "data/manifest.json") e.respondWith(manifest(request));
  else if (path.startsWith("data/")) e.respondWith(savedFirst("data-" + url.searchParams.get("v"), request));
  else if (path.startsWith("assets/") || path.startsWith("fonts/")) e.respondWith(savedFirst(APP, request));
  else e.respondWith(freshFirst(APP, request));
});
