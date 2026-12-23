import preact from "@preact/preset-vite";
import { readdirSync } from "node:fs";
import { defineConfig, type Plugin } from "vite";

/** Lists the built files in built.json, so the service worker can keep them for offline use. */
const listFiles = (): Plugin => ({
  name: "list-files",
  generateBundle(_, bundle) {
    this.emitFile({ type: "asset", fileName: "built.json", source: JSON.stringify([...Object.keys(bundle).filter((f) => f !== "index.html"), ...readdirSync("public/fonts").map((f) => "fonts/" + f)]) });
  },
});

// "./" keeps every address relative, so the site works at any GitHub Pages path.
export default defineConfig({
  base: "./",
  plugins: [preact(), listFiles()],
  worker: { format: "es" },
  build: { target: "es2022", chunkSizeWarningLimit: 7000 },
});
