/** Saving the whole Bible for reading without a connection. The service worker (public/sw.js) serves what is saved here. */
import { dataManifest } from "./data";

const at = (path: string) => new URL(path, document.baseURI).href;
export const canSave = () => "caches" in globalThis && "serviceWorker" in navigator;
async function wanted() {
  const m = await dataManifest();
  const built = (await fetch("./built.json").then((r) => (r.ok ? r.json() : [])).catch(() => [])) as string[];
  return { cache: `data-${m.version}`, data: m.files.map((f) => at(`./data/${f}.json?v=${m.version}`)), app: [...built.map((f) => at("./" + f)), at("./"), at("./built.json"), at("./data/manifest.json"), at("./coast.json"), at("./icon.png"), at("./site.webmanifest")], bytes: m.bytes };
}
/** How much is saved: 1 when everything is. */
export async function savedShare(): Promise<number> {
  if (!canSave()) return 0;
  const w = await wanted(), have = new Set((await (await caches.open(w.cache)).keys()).map((r) => r.url));
  return w.data.filter((u) => have.has(u)).length / w.data.length;
}
export const totalSize = async () => (await dataManifest()).bytes;
export async function saveAll(progress: (share: number) => void, signal: AbortSignal) {
  const w = await wanted();
  void navigator.storage?.persist?.();
  const jobs: [string, string[]][] = [["app", w.app], [w.cache, w.data]];
  let done = 0;
  const total = w.app.length + w.data.length;
  for (const [name, urls] of jobs) {
    const cache = await caches.open(name), have = new Set((await cache.keys()).map((r) => r.url)), queue = [...urls];
    const next = async (): Promise<void> => {
      for (let u = queue.pop(); u; u = queue.pop()) {
        signal.throwIfAborted();
        if (!have.has(u)) {
          const r = await fetch(u, { signal });
          if (!r.ok) throw new Error(`Could not save everything (${r.status}). What was saved is kept.`);
          await cache.put(u, r);
        }
        progress(++done / total);
      }
    };
    await Promise.all(Array.from({ length: 8 }, next));
  }
}
export async function removeSaved() {
  for (const k of await caches.keys()) if (k.startsWith("data-") || k === "tiles") await caches.delete(k);
}
