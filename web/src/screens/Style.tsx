import { DEFAULTS, set, settings, type Settings } from "../store";
import { dark, FONTS, fontCss, hasWebGL, palettes, scheme, weightName } from "../theme";
import { cx, go, IconButton, Segmented, Slider, Toggle, TopBar } from "../ui";
import { Icon } from "../icons";

export function PalettePicker() {
  const s = settings.value;
  return (
    <div class="strip" role="radiogroup" aria-label="Colors">
      {palettes.value.map((p) => {
        const c = scheme(p, dark.value, s.pureBlack), on = s.palette === p.key;
        return (
          <div class="swatch-col">
            <button type="button" role="radio" aria-checked={on} aria-label={p.label} class={cx("palette tilt", on && "on")} style={{ background: `linear-gradient(${c.bg}, ${c.high})`, color: c.fg }} onClick={() => set({ palette: p.key })}>
              <b>Aa</b><i style={{ background: c.fg }} /><i style={{ background: c.fg, width: "70%" }} />
              <span><u style={{ background: c.primary }} /><u style={{ background: c.tertiary }} /></span>
              {on && <Icon name="check" size={16} class="tick" />}
            </button>
            {p.key === "custom"
              ? <label class="pick-color">{p.label}<input type="color" value={s.customColor} aria-label="Pick your color" onInput={(e) => set({ palette: "custom", customColor: e.currentTarget.value })} /></label>
              : <small>{p.label}</small>}
          </div>
        );
      })}
    </div>
  );
}
export function FontPicker() {
  return (
    <div class="strip" role="radiogroup" aria-label="Font">
      {FONTS.map((f) => (
        <button type="button" role="radio" aria-checked={settings.value.font === f.key} class={cx("font-card", settings.value.font === f.key && "on")} onClick={() => set({ font: f.key })}>
          <span style={{ fontFamily: fontCss(f.key) }}>In the beginning</span><b>{f.label}</b><small>{f.about}</small>
        </button>
      ))}
    </div>
  );
}
export const ThemePicker = () => (
  <Segmented label="Light or dark" value={settings.value.themeMode} onChange={(themeMode) => set({ themeMode })}
    options={[{ value: "light", label: "Light", icon: "light" }, { value: "system", label: "Auto", icon: "auto" }, { value: "dark", label: "Dark", icon: "dark" }]} />
);

const SAMPLE = [
  "In the beginning God created the heaven and the earth.",
  "And the earth was without form, and void; and darkness was upon the face of the deep. And the Spirit of God moved upon the face of the waters.",
  "And God said, Let there be light: and there was light.",
];
function Preview({ s }: { s: Settings }) {
  const verse = (t: string, i: number) => {
    const drop = i === 0 && s.dropCap;
    return <>{drop ? <span class="drop">{t[0]}</span> : s.showVerseNumbers && <><sup class="n">{i + 1}</sup>&#8239;</>}{drop ? t.slice(1) : t} </>;
  };
  return (
    <div class="preview">
      <div class="page-text"><b class="accent">Genesis 1</b>{s.layout === "verse" ? SAMPLE.map((t, i) => <p class="v">{verse(t, i)}</p>) : <p class="para">{SAMPLE.map(verse)}</p>}</div>
    </div>
  );
}

export function Style() {
  const s = settings.value;
  const font = FONTS.find((f) => f.key === s.font);
  return (
    <div class="page-narrow">
      <header class="big-title"><h1 class="grow">Reading style</h1>
        <IconButton icon="reset" label="Reset to defaults" onClick={() => set(DEFAULTS)} />
        <IconButton icon="info" label="About" onClick={() => go("about")} />
      </header>
      <div class="pinned"><Preview s={s} /></div>
      <h2 class="section">Colors and theme</h2>
      <PalettePicker />
      <ThemePicker />
      <Toggle title="Pure black in dark mode" sub="Saves battery on OLED screens" on={s.pureBlack} onChange={(pureBlack) => set({ pureBlack })} />

      <h2 class="section">3D</h2>
      <Toggle title="3D scenes and motion" sub={hasWebGL() ? "Turn off for a flat, still site" : "Your browser can't draw 3D scenes, so parts of the site show flat versions"} on={s.threeD} onChange={(threeD) => set({ threeD })} />
      <Toggle title="Turning book" sub="Read from a book with pages that turn. Off shows each chapter as one scrolling page" on={s.bookView} onChange={(bookView) => set({ bookView })} />

      <h2 class="section">Text</h2>
      <button type="button" class="list-row wide-hit" onClick={() => go("fonts")}>
        <span class="aa" style={{ fontFamily: fontCss(s.font) }}>Aa</span>
        <span class="grow"><b>Font</b><small>{font?.label} · {Math.round(s.fontSize)} px · {weightName(s.fontWeight)}</small></span><Icon name="right" />
      </button>
      <Toggle title="Italic supplied words" sub="KJV words added by the translators, as printed" on={s.showItalics} onChange={(showItalics) => set({ showItalics })} />
      <Toggle title="Words of Christ in red" sub="Red-letter edition: Jesus' words in red" on={s.redLetters} onChange={(redLetters) => set({ redLetters })} />
      <Toggle title="Strong's numbers" sub="Show the Hebrew or Greek number by each word; tap a word to study it" on={s.showStrongs} onChange={(showStrongs) => set({ showStrongs })} />

      <h2 class="section">Layout</h2>
      <Segmented label="Verses" value={s.layout} onChange={(layout) => set({ layout })} options={[{ value: "verse", label: "Verse by verse", icon: "lines" }, { value: "paragraph", label: "Paragraph", icon: "paragraph" }]} />
      <Segmented label="Alignment" value={s.justify ? 1 : 0} onChange={(j) => set({ justify: j === 1 })} options={[{ value: 0, label: "Left", icon: "align_left" }, { value: 1, label: "Justified", icon: "align_justify" }]} />
      <Slider label="Page margins" value={s.margin} show={`${s.margin} px`} min={8} max={48} step={1} onChange={(margin) => set({ margin })} />
      <Slider label="Space between verses" value={s.verseSpacing} show={`${s.verseSpacing} px`} min={0} max={24} step={1} onChange={(verseSpacing) => set({ verseSpacing })} />
      <Toggle title="Verse numbers" on={s.showVerseNumbers} onChange={(showVerseNumbers) => set({ showVerseNumbers })} />
      <Toggle title="Large first letter" sub="Decorative drop cap at the start of each chapter" on={s.dropCap} onChange={(dropCap) => set({ dropCap })} />

      <h2 class="section">Hebrew and Greek</h2>
      <Slider label="Original text size" value={s.originalScale} show={`${Math.round(s.originalScale * 100)}%`} min={0.8} max={2} step={0.05} onChange={(originalScale) => set({ originalScale })} />
      <Toggle title="Show pronunciation" sub="Transliteration under each word" on={s.showTranslit} onChange={(showTranslit) => set({ showTranslit })} />
    </div>
  );
}

/** A full page for choosing the typeface, with the sample always in view. */
export function Fonts() {
  const s = settings.value, d = DEFAULTS;
  return (
    <div class="page-narrow">
      <TopBar title="Font" actions={<IconButton icon="reset" label="Reset font settings" onClick={() => set({ font: d.font, fontSize: d.fontSize, fontWeight: d.fontWeight, lineHeight: d.lineHeight, letterSpacing: d.letterSpacing })} />} />
      <div class="pinned under-bar">
        <div class="preview"><div class="page-text">
          <b class="accent">John 1 · {FONTS.find((f) => f.key === s.font)?.label} · {Math.round(s.fontSize)} px</b>
          <p class="para"><sup class="n">1</sup> In the beginning was the Word, and the Word was with God, and the Word was God. <sup class="n">2</sup> The same was in the beginning with God. <sup class="n">3</sup> All things were made by him; and without him was not any thing made that <span class="it">was</span> made.</p>
        </div></div>
      </div>
      <h2 class="section">Size and spacing</h2>
      <Slider label="Text size" value={s.fontSize} show={`${Math.round(s.fontSize)} px`} min={12} max={40} step={1} onChange={(fontSize) => set({ fontSize })} />
      <Slider label="Weight" value={s.fontWeight} show={weightName(s.fontWeight)} min={300} max={700} step={100} onChange={(fontWeight) => set({ fontWeight })} />
      <Slider label="Line spacing" value={s.lineHeight} show={`${s.lineHeight.toFixed(2)}×`} min={1.1} max={2.4} step={0.05} onChange={(lineHeight) => set({ lineHeight })} />
      <Slider label="Letter spacing" value={s.letterSpacing} show={(s.letterSpacing >= 0 ? "+" : "") + s.letterSpacing.toFixed(2)} min={-0.03} max={0.12} step={0.01} onChange={(letterSpacing) => set({ letterSpacing })} />
      <h2 class="section">Typeface</h2>
      <div role="radiogroup" aria-label="Typeface" class="stack">
        {FONTS.map((f) => (
          <button type="button" role="radio" aria-checked={s.font === f.key} class={cx("card font-row", s.font === f.key && "on")} onClick={() => set({ font: f.key })}>
            <span class="grow" style={{ fontFamily: fontCss(f.key) }}><b>{f.label}</b><span>And God said, Let there be light: and there was light.</span></span>
            <small>{f.about}</small>{s.font === f.key && <Icon name="done" class="accent" />}
          </button>
        ))}
      </div>
    </div>
  );
}
