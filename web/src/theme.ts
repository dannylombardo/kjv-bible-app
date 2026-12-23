/** The app's palettes and color scheme, as CSS variables. */
import { computed, effect, signal } from "@preact/signals";
import { settings } from "./store";

export interface Palette { key: string; label: string; primary: string; secondary: string; tertiary: string; lightBg: string; lightFg: string; darkPrimary: string; darkBg: string; darkFg: string }
const P = (key: string, label: string, ...c: string[]): Palette => ({
  key, label, primary: "#" + c[0], secondary: "#" + c[1], tertiary: "#" + c[2], lightBg: "#" + c[3], lightFg: "#" + c[4],
  darkPrimary: "#" + c[5], darkBg: "#" + c[6], darkFg: "#" + c[7],
});
const FIXED = [
  P("parchment", "Parchment", "8A5A1F", "6F5B40", "4F6538", "FBF5EC", "2B2118", "E3B66F", "17130F", "EDE1CF"),
  P("sepia", "Sepia", "7B4B2A", "725A48", "5C6131", "F4E9D8", "3B2A1E", "E0A981", "1E1813", "E6D6C1"),
  P("paper", "Paper", "3F51B5", "5B5D72", "77536D", "FFFFFF", "1B1B1F", "B9C3FF", "121316", "E4E1E6"),
  P("ocean", "Ocean", "006A80", "4B6269", "575C7E", "F4FBFD", "151D20", "7DD3EE", "0E1517", "DDE4E6"),
  P("forest", "Forest", "2E6B3A", "526350", "39656B", "F6FBF2", "181D17", "95D69A", "101510", "DFE4DA"),
  P("royal", "Royal", "6343A8", "625B71", "7E5260", "FDF8FF", "1D1B20", "D0BCFF", "141218", "E6E0E9"),
  P("rose", "Rose", "9C4057", "75565C", "7C5635", "FFF8F7", "22191B", "FFB1C2", "191113", "F0DEE1"),
  P("gold", "Gold", "8B6B00", "695E40", "46664A", "FFF9EE", "1F1B13", "F0C14B", "16130B", "EAE1D4"),
  P("slate", "Slate", "455A64", "5A5F66", "6B5778", "F7F9FA", "191C1E", "B0C8D4", "111416", "E0E3E5"),
  P("midnight", "Midnight", "2E5AAC", "575E71", "715573", "F9F9FF", "191C20", "ADC6FF", "0B1020", "DCE2F7"),
];

type RGB = [number, number, number];
const rgb = (h: string): RGB => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16)) as RGB;
const hex = (c: number[]) => "#" + c.map((x) => Math.round(Math.min(255, Math.max(0, x))).toString(16).padStart(2, "0")).join("");
export const mix = (a: string, b: string, t: number) => { const x = rgb(a), y = rgb(b); return hex(x.map((v, i) => v + (y[i] - v) * t)); };
const luma = (h: string) => { const [r, g, b] = rgb(h); return (r * 0.299 + g * 0.587 + b * 0.114) / 255; };
const on = (h: string) => (luma(h) > 0.6 ? "#111111" : "#ffffff");

/** The website's stand-in for Android's wallpaper colors: a palette grown from any color you pick. */
function custom(seed: string): Palette {
  // Keep accents readable on a light page whatever color is picked.
  let primary = seed;
  while (luma(primary) > 0.42) primary = mix(primary, "#000000", 0.08);
  const grey = mix(primary, "#77757c", 0.6);
  const [r, g, b] = rgb(primary);
  return {
    key: "custom", label: "Your color", primary, secondary: grey, tertiary: mix(hex([b, r, g]), grey, 0.35),
    lightBg: mix("#ffffff", primary, 0.03), lightFg: mix("#17161a", primary, 0.08),
    darkPrimary: mix(primary, "#ffffff", 0.58), darkBg: mix("#101013", primary, 0.06), darkFg: "#e6e1e9",
  };
}
export const palettes = computed(() => [...FIXED, custom(settings.value.customColor)]);
export const paletteFor = (key: string) => palettes.value.find((p) => p.key === key) ?? FIXED[0];

export function scheme(p: Palette, dark: boolean, black: boolean) {
  const W = "#ffffff", K = "#000000";
  if (!dark) {
    const bg = p.lightBg, fg = p.lightFg, pr = p.primary;
    return {
      primary: pr, onPrimary: on(pr), primaryContainer: mix(bg, pr, 0.18), onPrimaryContainer: mix(pr, K, 0.45),
      secondary: p.secondary, secondaryContainer: mix(bg, p.secondary, 0.16), onSecondaryContainer: mix(p.secondary, K, 0.5),
      tertiary: p.tertiary, onTertiary: on(p.tertiary), tertiaryContainer: mix(bg, p.tertiary, 0.18), onTertiaryContainer: mix(p.tertiary, K, 0.5),
      error: "#b3261e", errorContainer: "#f9dedc", red: "#b3261e",
      bg, fg, fgVariant: mix(fg, bg, 0.3), outline: mix(fg, bg, 0.45), outlineVariant: mix(fg, bg, 0.82),
      lowest: mix(bg, W, 0.6), low: mix(bg, pr, 0.035), container: mix(bg, pr, 0.06), high: mix(bg, pr, 0.085), highest: mix(bg, pr, 0.11),
      page: mix(bg, W, 0.55), pageEdge: mix(bg, p.secondary, 0.28), desk: mix(bg, p.secondary, 0.17), leather: mix(pr, K, 0.42),
    };
  }
  const bg = black ? K : p.darkBg, fg = p.darkFg, pr = p.darkPrimary;
  return {
    primary: pr, onPrimary: mix(pr, K, 0.7), primaryContainer: mix(bg, pr, 0.28), onPrimaryContainer: mix(pr, W, 0.6),
    secondary: mix(p.secondary, W, 0.55), secondaryContainer: mix(bg, p.secondary, 0.45), onSecondaryContainer: mix(p.secondary, W, 0.8),
    tertiary: mix(p.tertiary, W, 0.5), onTertiary: mix(p.tertiary, K, 0.6), tertiaryContainer: mix(bg, p.tertiary, 0.45), onTertiaryContainer: mix(p.tertiary, W, 0.8),
    error: "#f2b8b5", errorContainer: "#5c2320", red: "#ff8a80",
    bg, fg, fgVariant: mix(fg, bg, 0.25), outline: mix(fg, bg, 0.42), outlineVariant: mix(fg, bg, 0.78),
    lowest: black ? K : mix(bg, K, 0.4), low: mix(bg, pr, 0.04), container: mix(bg, pr, 0.07), high: mix(bg, pr, 0.1), highest: mix(bg, pr, 0.13),
    page: mix(bg, pr, black ? 0.03 : 0.05), pageEdge: mix(bg, p.secondary, 0.5), desk: black ? K : mix(bg, K, 0.35), leather: mix(p.primary, K, 0.5),
  };
}
export type Scheme = ReturnType<typeof scheme>;

const media = matchMedia("(prefers-color-scheme: dark)");
const systemDark = signal(media.matches);
media.addEventListener("change", (e) => (systemDark.value = e.matches));
export const dark = computed(() => (settings.value.themeMode === "system" ? systemDark.value : settings.value.themeMode === "dark"));
export const colors = computed(() => scheme(paletteFor(settings.value.palette), dark.value, settings.value.pureBlack));

export const HIGHLIGHTS = ["#FFE066", "#9BE59B", "#8EC9FF", "#FFA8C5", "#FFC078", "#C9B3FF"];
export const HIGHLIGHT_NAMES = ["yellow", "green", "blue", "pink", "orange", "purple"];

const kebab = (s: string) => s.replace(/[A-Z]/g, (c) => "-" + c.toLowerCase());
effect(() => {
  const root = document.documentElement, c = colors.value;
  for (const [k, v] of Object.entries(c)) root.style.setProperty("--" + kebab(k), v);
  HIGHLIGHTS.forEach((h, i) => { root.style.setProperty(`--hl-${i}`, h + (dark.value ? "47" : "73")); root.style.setProperty(`--hl-solid-${i}`, h); });
  root.style.colorScheme = dark.value ? "dark" : "light";
  root.dataset.theme = dark.value ? "dark" : "light";
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", c.bg);
});

// ------------------------------------------------------------------ typefaces

export const FONTS = [
  { key: "fell", label: "IM Fell English", about: "Old English printing, 1600s", css: '"Fell"' },
  { key: "texturina", label: "Texturina", about: "Blackletter, like the 1611 KJV", css: '"Texturina"' },
  { key: "literata", label: "Literata", about: "Designed for long reading", css: '"Literata"' },
  { key: "lora", label: "Lora", about: "Warm, calligraphic serif", css: '"Lora"' },
  { key: "garamond", label: "EB Garamond", about: "Classic book typeface", css: '"EB Garamond"' },
  { key: "crimson", label: "Crimson Pro", about: "Elegant old-style serif", css: '"Crimson Pro"' },
  { key: "serif", label: "Noto Serif", about: "Clear, sturdy serif", css: '"Noto Serif Variable"' },
  { key: "inter", label: "Inter", about: "Clean modern sans", css: '"Inter"' },
  { key: "nunito", label: "Nunito", about: "Soft, rounded sans", css: '"Nunito"' },
  { key: "atkinson", label: "Atkinson Hyperlegible", about: "Maximum legibility", css: '"Atkinson"' },
  { key: "sans", label: "Roboto", about: "Android's familiar sans", css: '"Roboto Variable"' },
  { key: "mono", label: "Monospace", about: "Typewriter style", css: "ui-monospace, Menlo, Consolas, monospace" },
  { key: "cursive", label: "Cursive", about: "Handwritten feel", css: '"Dancing Script Variable", cursive' },
];
export const fontCss = (key: string) => `${(FONTS.find((f) => f.key === key) ?? FONTS[2]).css}, Georgia, serif`;
export const weightName = (w: number) => ({ 300: "Light", 400: "Regular", 500: "Medium", 600: "Semibold" })[w] ?? "Bold";

effect(() => {
  const s = settings.value, st = document.documentElement.style;
  st.setProperty("--read-font", fontCss(s.font));
  st.setProperty("--read-size", s.fontSize + "px");
  st.setProperty("--read-line", String(s.lineHeight));
  st.setProperty("--read-spacing", s.letterSpacing + "em");
  st.setProperty("--read-weight", String(s.fontWeight));
  st.setProperty("--read-align", s.justify ? "justify" : "start");
  st.setProperty("--verse-gap", s.verseSpacing + "px");
  st.setProperty("--margin", s.margin + "px");
  st.setProperty("--original-scale", String(s.originalScale));
});

// ------------------------------------------------------------------ 3D

const reduced = matchMedia("(prefers-reduced-motion: reduce)");
export const reducedMotion = signal(reduced.matches);
reduced.addEventListener("change", (e) => (reducedMotion.value = e.matches));
let webgl: boolean | undefined, software = false;
export function hasWebGL(): boolean {
  if (webgl === undefined) {
    try {
      const gl = document.createElement("canvas").getContext("webgl2");
      webgl = !!gl;
      const info = gl?.getExtension("WEBGL_debug_renderer_info");
      software = !!info && /swiftshader|llvmpipe|softpipe|basic render/i.test(String(gl!.getParameter(info.UNMASKED_RENDERER_WEBGL)));
      gl?.getExtension("WEBGL_lose_context")?.loseContext();
    } catch { webgl = false; }
  }
  return webgl;
}
/** Without a graphics card every frame is drawn by the processor: fine for a book, too slow for a globe with mountains. */
export const slowGraphics = () => hasWebGL() && software;
/** Whether to show 3D depth and motion at all (Style > 3D). */
export const threeD = computed(() => settings.value.threeD);
effect(() => { document.documentElement.classList.toggle("flat", !threeD.value); });
