# KJV Bible website

The website version of the app: the same Bible text, study tools, plans, notes, timeline, atlas and journeys, with a 3D look. It is a static site, so GitHub Pages can host it with no server.

The live copy is https://dannylombardo.github.io/kjv-bible/, served from the public repository `dannylombardo/kjv-bible`. That repository holds only the built site. The source stays here.

## Build and test

```
cd web
npm ci
npm run data     # makes public/data and public/fonts from the Android app's Bible file and fonts
npm run dev      # http://localhost:5173
npm run build    # writes dist/
npm test         # browser tests on the built site
```

`npm run data` needs Python 3 with `fonttools` and `brotli`. If Playwright has no browser yet, run `npx playwright install chromium`.

## Publish

Replace everything in `dannylombardo/kjv-bible` (except `.git` and its README) with the contents of `dist/`, plus an empty `.nojekyll` file, and push to `main`.

## How it fits together

- `tools/export_data.py` splits `bible.dat` into small JSON files, so each page downloads only what it shows.
- `src/data.ts` reads them, `src/store.ts` keeps bookmarks, highlights, notes, plans and settings in the browser.
- `src/book-engine.ts` is the turning book, `src/three/` the 3D scenes, `src/timeline-chart.ts` the timeline, `src/map.ts` the globe.
- `src/assistant.ts` looks up verses, then runs a Qwen model in the browser with WebLLM. The model downloads from Hugging Face only when a visitor chooses one.
- `public/sw.js` keeps the site working offline.

If the Android app's Bible file, defense texts or reading plans change, run `npm run data` again and update `src/defense.ts` and `src/plans.ts` to match.
