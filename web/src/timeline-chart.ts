/**
 * The 3D timeline: rows of raised blocks on a long table, with time running left to right.
 * It does its own perspective on a plain canvas, which stays sharp and quick on any phone. With 3D off the table lies flat.
 */
import { ETERNITY, FUTURE, spanLabel, type TimelineItem } from "./data";
import { mix, type Scheme } from "./theme";

const FIRST_YEAR = -4010;
export const HISTORY_END = 105;
// The church age (AD 100 to the Lord's coming, length unknown) is squeezed into a short gap,
// followed by the prophesied future in years after his coming.
const GAP_START = 100, GAP = 220, FUTURE_X = GAP_START + GAP;
const toD = (y: number) => (y <= GAP_START ? y : y < FUTURE ? GAP_START + ((y - GAP_START) / (FUTURE - GAP_START)) * GAP : FUTURE_X + (y - FUTURE));
const fromD = (d: number) => (d <= GAP_START ? d : d < FUTURE_X ? FUTURE : FUTURE + (d - FUTURE_X));
const LAST_YEAR = toD(ETERNITY) + 5;
export const RIGHT = "#2e7d32", EVIL = "#c62828";

interface Block { item: TimelineItem; row: number; a: number; b: number }
interface Lane { title: string; kind: "bar" | "event" | "thin" | "book"; rowH: number; rows: number; tall: number; blocks: Block[]; top: number }
interface Point { x: number; y: number; s: number }
interface Hit { x1: number; y1: number; x2: number; y2: number; item: TimelineItem }
const clampN = (v: number, lo: number, hi: number) => Math.min(hi, Math.max(lo, v));

/** Packs blocks into rows so they don't overlap. */
function pack(items: TimelineItem[], gap: number, extent: (t: TimelineItem) => [number, number]): Block[] {
  const ends: number[] = [];
  return items.map((item) => ({ item, e: extent(item) })).sort((x, y) => x.e[0] - y.e[0]).map(({ item, e }) => {
    let row = ends.findIndex((end) => end + gap <= e[0]);
    if (row < 0) row = ends.length;
    ends[row] = e[1];
    return { item, row, a: e[0], b: e[1] };
  });
}

export class TimelineChart {
  private g: CanvasRenderingContext2D;
  private canvas = document.createElement("canvas");
  private w = 0; private h = 0;
  private lanes: Lane[];
  private depth = 0;
  private viewStart = FIRST_YEAR; private ppy = 0;
  private scroll = 0;
  private tilt = 0;
  private hits: Hit[] = [];
  private focus = 0;
  private raf = 0;
  private motion: ((dt: number) => boolean) | null = null;
  private last = 0;
  private ro: ResizeObserver;
  private eras: TimelineItem[];
  private widths = new Map<string, number>();
  onPick: (t: TimelineItem) => void = () => {};
  onView: (label: string, era: number) => void = () => {};

  constructor(private host: HTMLElement, all: TimelineItem[], private c: Scheme, private dark: boolean, private deep: boolean, private still: boolean) {
    this.g = this.canvas.getContext("2d")!;
    host.append(this.canvas);
    const of = (...k: string[]) => all.filter((t) => k.includes(t.kind));
    const one = (t: TimelineItem): Block => ({ item: t, row: 0, a: t.start, b: t.end });
    this.eras = of("era");
    const k = deep ? 1 : 0.74; // a tilted table needs deeper rows to look the same height
    const lane = (title: string, kind: Lane["kind"], rowH: number, tall: number, blocks: Block[], rows = Math.max(1, ...blocks.map((b) => b.row + 1))): Lane => ({ title, kind, rowH: rowH * k, tall, blocks, rows, top: 0 });
    this.lanes = [
      lane("Eras", "bar", 46, 16, this.eras.map(one)),
      lane("Dispensations", "bar", 42, 12, of("dispensation").map(one)),
      lane("Patriarchs", "bar", 34, 9, pack(of("person"), 2, (t) => [t.start, t.end])),
      lane("Events", "event", 28, 0, of("event").map(one), 5),
      lane("Kings of Judah", "bar", 42, 15, of("united", "judah").map(one)),
      lane("Kings of Israel", "bar", 42, 15, of("israel").map(one)),
      lane("Prophets", "thin", 30, 7, pack(of("prophet"), 8, (t) => [t.start, Math.max(t.end, t.start + 18)])),
      lane("Books of the Bible: when written, and the time they tell of", "book", 30, 11, pack(of("book"), 6, (t) => [Math.min(t.start, t.writtenStart), Math.max(t.end, t.writtenEnd) + 25])),
    ];
    let z = 6;
    for (const l of this.lanes) { z += 48 * k; l.top = z; z += l.rows * l.rowH; }
    this.depth = z + 26;
    this.tilt = still || !deep ? this.flatTilt() : 0;
    this.ro = new ResizeObserver(() => this.size());
    this.ro.observe(host);
    this.gestures();
  }
  destroy() { cancelAnimationFrame(this.raf); this.raf = -1; this.ro.disconnect(); this.canvas.remove(); }

  private flatTilt() { return this.deep ? 0.8 : 0; }
  private size() {
    const w = this.host.clientWidth, h = this.host.clientHeight;
    if (!w || !h) return;
    const first = !this.w, mid = this.ppy ? this.viewStart + this.w / this.ppy / 2 : 0;
    this.w = w; this.h = h;
    const dpr = Math.min(devicePixelRatio, 2);
    this.canvas.width = w * dpr; this.canvas.height = h * dpr;
    this.g.setTransform(dpr, 0, 0, dpr, 0, 0);
    if (first) {
      this.ppy = this.minPpy();
      this.scroll = -1e9;
      this.clamp();
      // The whole Bible at once is too dense to read, so open on the first era.
      if (!this.focus) { const e = this.eras[0]; this.zoomTo(toD(e.start), toD(e.end)); }
    } else this.viewStart = mid - w / this.ppy / 2;
    this.clamp();
    this.draw();
  }
  private minPpy() { return this.w / (LAST_YEAR - FIRST_YEAR); }
  private clamp() {
    this.ppy = clampN(this.ppy, this.minPpy(), this.w / 4);
    this.viewStart = clampN(this.viewStart, FIRST_YEAR, Math.max(FIRST_YEAR, LAST_YEAR - this.w / this.ppy));
    // Stop where the first and last rows meet the edges of the window.
    const lo = -this.groundZ(34), hi = this.depth - this.groundZ(this.h - 8);
    this.scroll = lo > hi ? lo : clampN(this.scroll, lo, hi);
  }

  // ---------------------------------------------------------------- camera

  private get lens() { return this.deep ? Math.max(1300, this.h * 2.3) : 1e7; }
  private project(x: number, y: number, z: number): Point {
    const zz = z - this.scroll, s = this.lens / (this.lens - (zz * Math.sin(this.tilt) + y * Math.cos(this.tilt)));
    return { x: this.w / 2 + x * s, y: this.h / 2 + (zz * Math.cos(this.tilt) - y * Math.sin(this.tilt)) * s, s };
  }
  /** How far along the table (from the middle) the ground at a height on screen is. */
  private groundZ(py: number) { const a = py - this.h / 2; return (a * this.lens) / (this.lens * Math.cos(this.tilt) + a * Math.sin(this.tilt)); }
  private x(year: number) { return (toD(year) - this.viewStart) * this.ppy - this.w / 2; }

  zoomTo(from: number, to: number) {
    if (!this.w) return;
    const pad = (to - from) * (this.deep ? 0.13 : 0.08) + 1;
    const ppy = clampN(this.w / (to - from + 2 * pad), this.minPpy(), this.w / 4), start = (from + to) / 2 - this.w / ppy / 2;
    const p0 = this.ppy, s0 = this.viewStart;
    let t = this.still ? 1 : 0;
    this.motion = (dt) => {
      t = Math.min(1, t + dt / 0.7);
      const e = t < 0.5 ? 2 * t * t : 1 - (-2 * t + 2) ** 2 / 2;
      this.ppy = Math.exp(Math.log(p0) + (Math.log(ppy) - Math.log(p0)) * e);
      // Follow the middle of the screen so the zoom feels even.
      const c0 = s0 + this.w / p0 / 2, c1 = start + this.w / ppy / 2;
      const k = Math.abs(ppy - p0) / p0 < 0.01 ? e : (1 / p0 - 1 / this.ppy) / (1 / p0 - 1 / ppy);
      this.viewStart = c0 + (c1 - c0) * k - this.w / this.ppy / 2;
      this.clamp();
      return t < 1;
    };
    this.draw();
  }
  showEra(id: number) { const e = this.eras.find((x) => x.id === id); if (e) this.zoomTo(toD(e.start), toD(e.end)); }
  showAll(history: boolean) { this.zoomTo(FIRST_YEAR + 6, history ? HISTORY_END : LAST_YEAR - 5); }
  zoomBy(f: number, at = this.w / 2) {
    const y = this.viewStart + at / this.ppy, span = this.w / this.ppy / f, k = at / this.w;
    this.zoomTo(y - span * k + span * 0.07, y + span * (1 - k) - span * 0.07);
  }
  setFocus(t: TimelineItem | null) {
    this.focus = t?.id ?? 0;
    if (!t) return this.draw();
    const go = () => {
      this.zoomTo(toD(t.start) - 30, Math.max(toD(t.end), toD(t.start) + 1) + 30);
      const l = this.lanes.find((x) => x.blocks.some((b) => b.item.id === t.id));
      if (l) { this.scroll = l.top + (l.blocks.find((b) => b.item.id === t.id)!.row + 0.5) * l.rowH; this.clamp(); }
    };
    if (this.w) go(); else requestAnimationFrame(() => this.w && go());
  }

  // ---------------------------------------------------------------- drawing

  draw() { if (!this.raf) { this.last = performance.now(); this.raf = requestAnimationFrame(this.tick); } }
  private tick = (now: number) => {
    this.raf = 0;
    if (!this.w) return; // drawn once it has a size
    const dt = Math.min(0.05, (now - this.last) / 1000 || 0.016);
    this.last = now;
    let more = false;
    if (this.tilt < this.flatTilt()) { this.tilt = Math.min(this.flatTilt(), this.tilt + dt * 1.1); this.scroll = -1e9; this.clamp(); more = true; }
    if (this.motion) { if (this.motion(dt)) more = true; else this.motion = null; }
    this.paint();
    if (more && !this.raf) this.raf = requestAnimationFrame(this.tick);
  };
  private poly(fill: string, ...p: Point[]) {
    const g = this.g;
    g.fillStyle = fill;
    g.beginPath();
    p.forEach((q, i) => (i ? g.lineTo(q.x, q.y) : g.moveTo(q.x, q.y)));
    g.fill();
  }
  private textWidth(t: string) {
    let w = this.widths.get(t);
    if (w === undefined) { w = this.g.measureText(t).width; if (document.fonts.check('600 13px "Inter"')) this.widths.set(t, w); }
    return w;
  }
  private fit(t: string, room: number): string {
    if (this.textWidth(t) <= room) return t;
    let n = t.length;
    while (n > 1 && this.textWidth(t.slice(0, n)) + 9 > room) n--;
    return n > 1 ? t.slice(0, n).trimEnd() + "…" : "";
  }
  /** Writes on a point of the table, sized by its distance. */
  private write(t: string, p: Point, color: string, room = 1e9, weight = 600, size = 13) {
    const g = this.g;
    g.save();
    g.translate(p.x, p.y);
    g.scale((p.s * size) / 13, (p.s * size) / 13);
    g.font = `${weight} 13px "Inter", sans-serif`;
    g.fillStyle = color;
    const fit = this.fit(t, (room / p.s) * (13 / size));
    if (fit) g.fillText(fit, 0, 0);
    g.restore();
    return fit ? this.textWidth(fit) * p.s * (size / 13) : 0;
  }
  /** A raised block. Returns the corners of its top. */
  private box(x1: number, x2: number, z1: number, z2: number, tall: number, fill: string, focused: boolean) {
    const edge = this.w * 1.6;
    x1 = Math.max(x1, -edge); x2 = Math.min(x2, edge);
    const P = (x: number, y: number, z: number) => this.project(x, y, z);
    const shade = mix(fill, "#000000", this.dark ? 0.4 : 0.26), side = mix(fill, "#000000", this.dark ? 0.52 : 0.4);
    if (this.deep) {
      this.poly(this.dark ? "rgba(0,0,0,.4)" : "rgba(50,30,10,.17)", P(x1 + tall * 0.7, 0, z1 + 2), P(x2 + tall * 0.7, 0, z1 + 2), P(x2 + tall * 0.7, 0, z2 + tall * 0.55), P(x1 + tall * 0.7, 0, z2 + tall * 0.55));
      if (x2 < 0) this.poly(side, P(x2, tall, z1), P(x2, tall, z2), P(x2, 0, z2), P(x2, 0, z1));
      if (x1 > 0) this.poly(side, P(x1, tall, z1), P(x1, tall, z2), P(x1, 0, z2), P(x1, 0, z1));
      this.poly(shade, P(x1, tall, z2), P(x2, tall, z2), P(x2, 0, z2), P(x1, 0, z2));
    }
    const a = P(x1, tall, z1), b = P(x2, tall, z1), c = P(x2, tall, z2), d = P(x1, tall, z2);
    this.poly(fill, a, b, c, d);
    const g = this.g;
    g.strokeStyle = focused ? this.c.fg : "rgba(255,255,255,.28)";
    g.lineWidth = focused ? 3 : 1;
    g.beginPath(); g.moveTo(a.x, a.y); g.lineTo(b.x, b.y);
    if (focused) { g.lineTo(c.x, c.y); g.lineTo(d.x, d.y); g.closePath(); }
    g.stroke();
    return { a, b, c, d };
  }
  private hit(item: TimelineItem, x1: number, y1: number, x2: number, y2: number) { this.hits.push({ x1, y1, x2, y2, item }); }
  private block(item: TimelineItem, x1: number, x2: number, z1: number, z2: number, tall: number, fill: string, ink: string) {
    x2 = Math.max(x2, x1 + 3);
    const near = this.project(0, tall, (z1 + z2) / 2), reach = this.w / 2 / this.project(0, 0, z1).s;
    if (x2 < -reach || x1 > reach) return;
    const { a, c, d } = this.box(x1, x2, z1, z2, tall, fill, item.id === this.focus);
    const left = Math.max(x1 * near.s + this.w / 2, 0) + 8, right = Math.min(x2 * near.s + this.w / 2, this.w) - 6;
    if (right - left > 26) this.write(item.title, { x: left, y: near.y + 4.5 * near.s, s: near.s }, ink, right - left);
    this.hit(item, Math.min(a.x, d.x), a.y, Math.max(c.x, a.x + 6), c.y + (this.deep ? tall * 0.7 : 0));
  }

  private paint() {
    const { g, c, w, h } = this;
    this.hits = [];
    g.clearRect(0, 0, w, h);
    g.textBaseline = "alphabetic";
    g.font = '600 13px "Inter", sans-serif';
    const P = (x: number, y: number, z: number) => this.project(x, y, z);
    const zTop = this.scroll + this.groundZ(0), zEnd = this.scroll + this.groundZ(h);
    const wide = (z: number) => w / 2 / P(0, 0, z).s + 4;

    // The church age is shaded, since its length is not revealed.
    const g1 = (GAP_START - this.viewStart) * this.ppy - w / 2, g2 = (FUTURE_X - this.viewStart) * this.ppy - w / 2;
    if (g2 > -w && g1 < w) this.poly(mix(c.bg, c.primary, 0.09), P(g1, 0, zTop), P(g2, 0, zTop), P(g2, 0, zEnd), P(g1, 0, zEnd));
    this.axis(zTop, zEnd, false);

    const fills = [mix(c.bg, c.primary, 0.42), mix(c.bg, c.secondary, 0.42), mix(c.bg, c.tertiary, 0.42)], ink = c.fg;
    const deepFills = [c.tertiary, c.secondary, c.primary].map((x) => mix(x, this.dark ? c.bg : "#000000", this.dark ? 0.45 : 0.1));
    for (const l of this.lanes) {
      const end = l.top + l.rows * l.rowH;
      if (end + 40 < zTop || l.top - 40 > zEnd) continue;
      // The strip each group of blocks stands on.
      const r1 = wide(l.top - 6), r2 = wide(end + 4);
      this.poly(mix(c.bg, c.secondary, this.dark ? 0.16 : 0.07), P(-r1, 0, l.top - 6), P(r1, 0, l.top - 6), P(r2, 0, end + 4), P(-r2, 0, end + 4));
      const title = P(0, 0, l.top - 21);
      this.write(l.title, { x: 14, y: title.y, s: Math.max(0.85, title.s) }, c.primary, w - 28, 700, 13);
      if (l.kind === "event") { this.events(l, wide(l.top)); continue; }
      const gap = this.deep ? 7 : 4;
      l.blocks.slice().sort((a, b) => a.row - b.row).forEach((b) => {
        const t = b.item, z1 = l.top + b.row * l.rowH, z2 = z1 + l.rowH - gap;
        const x1 = this.x(t.start), x2 = this.x(t.end);
        if (l.kind === "bar") {
          const i = l.blocks.indexOf(b) % 3;
          if (t.kind === "era") this.block(t, x1, x2, z1, z2, l.tall, fills[i], ink);
          else if (t.kind === "dispensation") this.block(t, x1, x2, z1, z2, l.tall, deepFills[i], "#ffffff");
          else if (t.kind === "person") this.block(t, x1, x2, z1, z2, l.tall, mix(c.bg, c.secondary, 0.3), ink);
          else this.block(t, x1, x2, z1, z2, l.tall, mix(t.tag === "right" ? RIGHT : t.tag === "evil" ? EVIL : c.outline, c.bg, this.dark ? 0.35 : 0.08), "#ffffff");
          return;
        }
        const reach = wide(z1), zm = (z1 + z2) / 2;
        const from = l.kind === "book" ? Math.min(x1, this.x(t.writtenStart)) : x1;
        if (from > reach || this.x(b.b) + 160 < -reach) return;
        let tip = Math.max(x2, x1 + 6);
        const focused = t.id === this.focus;
        if (l.kind === "book") {
          this.box(x1, Math.max(x2, x1 + 3), zm - 3, zm + 3, 2, mix(c.bg, c.tertiary, 0.4), false);
          const w1 = this.x(t.writtenStart), w2 = Math.max(this.x(t.writtenEnd), w1 + 8);
          this.box(w1, w2, zm - 8, zm + 8, l.tall, mix(c.tertiary, c.bg, this.dark ? 0.2 : 0), focused);
          tip = Math.max(tip, w2);
        } else this.box(x1, tip, zm - 6, zm + 6, l.tall, mix(c.primary, c.bg, 0.15), focused);
        const p = P(tip, 0, zm);
        const tw = p.x < w ? this.write(t.title, { x: p.x + 6, y: p.y + 4.5 * p.s, s: p.s }, ink, 1e9, 500) : 0;
        const q = P(from, 0, zm);
        this.hit(t, q.x - 4, p.y - 13, p.x + tw + 8, p.y + 11);
      });
    }
    this.axis(zTop, zEnd, true);
    const mid = this.viewStart + w / this.ppy / 2, year = fromD(mid);
    const era = this.eras.filter((e) => e.start <= year + 1e-6).at(-1);
    this.onView(spanLabel(fromD(this.viewStart), fromD(this.viewStart + w / this.ppy)), era?.id ?? 0);
  }

  /** Events stand as signposts, on as many levels as it takes to keep their names apart. */
  private events(l: Lane, reach: number) {
    const { c, g, w } = this, ends = Array<number>(l.rows).fill(-1e9);
    const zDot = this.deep ? l.top + l.rows * l.rowH - 14 : l.top + 6;
    const signs: (() => void)[] = [];
    for (const { item: t } of l.blocks) {
      const x1 = this.x(t.start), x2 = this.x(t.end);
      if (x2 < -reach - 200 || x1 > reach + 10) continue;
      const base = this.project(x1, 0, zDot);
      if (x2 - x1 > 3) this.box(x1, x2, zDot - 2, zDot + 2, 2, mix(c.bg, c.tertiary, 0.45), false);
      this.hit(t, base.x - 7, base.y - 9, base.x + 7, base.y + 9);
      const row = ends.findIndex((e) => e < base.x - 8);
      const focused = t.id === this.focus;
      if ((row >= 0 || focused) && base.x < w) {
        const level = Math.max(0, row), up = this.deep ? 20 + level * 26 : 0, along = this.deep ? 0 : 16 + level * l.rowH;
        const top = this.project(x1, up, zDot + along);
        const tw = Math.min(180, this.textWidth(t.title)) * top.s + 14;
        ends[level] = base.x + tw;
        // Taller signs stand behind shorter ones.
        signs[level * 10000 + signs.length % 10000] = () => {
          g.strokeStyle = mix(c.bg, c.tertiary, 0.6); g.lineWidth = 1.5;
          g.beginPath(); g.moveTo(base.x, base.y); g.lineTo(top.x, top.y); g.stroke();
          g.fillStyle = focused ? c.primary : mix(c.bg, c.tertiary, 0.2);
          g.beginPath(); g.roundRect(top.x - 1, top.y - 10 * top.s, tw, 20 * top.s, [2, 6, 6, 2]); g.fill();
          this.write(t.title, { x: top.x + 6, y: top.y + 4.5 * top.s, s: top.s }, focused ? c.onPrimary : c.fg, 180 * top.s, 500);
          this.hit(t, top.x, top.y - 11, top.x + tw, top.y + 11);
        };
      }
      g.fillStyle = c.tertiary;
      g.beginPath(); g.arc(base.x, base.y, (focused ? 7 : 4) * base.s, 0, 7); g.fill();
    }
    Object.values(signs).reverse().forEach((f) => f());
  }

  /** Year lines run the length of the table, with their labels along the far edge. */
  private axis(zTop: number, zEnd: number, labels: boolean) {
    const { g, c, w } = this, H = 30;
    if (labels) { g.fillStyle = c.bg; g.globalAlpha = 0.94; g.fillRect(0, 0, w, H); g.globalAlpha = 1; g.fillStyle = c.outlineVariant; g.fillRect(0, H, w, 1); }
    const far = this.project(0, 0, this.scroll + this.groundZ(H)).s, span = w / this.ppy / far;
    const step = [1, 2, 5, 10, 20, 25, 50, 100, 200, 250, 500, 1000].find((s) => s * this.ppy * far >= 78) ?? 1000;
    const start = this.viewStart + w / this.ppy / 2 - span / 2, end = start + span;
    g.strokeStyle = c.outlineVariant; g.lineWidth = 1;
    g.textAlign = "center";
    const zFar = this.scroll + this.groundZ(H);
    const tick = (d: number, label: string) => {
      const x = (d - this.viewStart) * this.ppy - w / 2, a = this.project(x, 0, zFar);
      if (labels) { g.font = '600 12px "Inter", sans-serif'; g.fillStyle = c.fgVariant; g.fillText(label, a.x, 19); g.beginPath(); g.moveTo(a.x, 25); g.lineTo(a.x, H); g.stroke(); return; }
      const b = this.project(x, 0, zEnd);
      g.beginPath(); g.moveTo(a.x, a.y); g.lineTo(b.x, b.y); g.stroke();
    };
    // BC marks on round BC years, AD marks on round AD years.
    for (let bc = Math.floor(Math.floor(1 - start) / step) * step; bc >= Math.max(1, Math.ceil(1 - Math.min(end, 0))); bc -= step) tick(1 - bc, `${bc} BC`);
    for (let ad = Math.max(step, Math.ceil(Math.max(start, 1) / step) * step); ad <= Math.min(end, GAP_START); ad += step) tick(ad, `AD ${ad}`);
    if (end > FUTURE_X) {
      tick(FUTURE_X, "His coming");
      for (let n = Math.max(step, Math.ceil(Math.max(start - FUTURE_X, 1) / step) * step); FUTURE_X + n <= end && n <= 1010; n += step) tick(FUTURE_X + n, `+${n} yrs`);
    }
    const a = this.project((GAP_START - this.viewStart) * this.ppy - w / 2, 0, zFar).x, b = this.project((FUTURE_X - this.viewStart) * this.ppy - w / 2, 0, zFar).x;
    if (labels && b - a > 170) { g.font = '700 12px "Inter", sans-serif'; g.fillStyle = c.primary; g.fillText("Church age · today", clampN((a + b) / 2, a + 60, b - 60), 19); }
    g.textAlign = "start";
  }

  // ---------------------------------------------------------------- touch, mouse and keys

  private find(e: MouseEvent, slop = 0) {
    const r = this.canvas.getBoundingClientRect(), x = e.clientX - r.left, y = e.clientY - r.top;
    if (y < 30) return undefined;
    const near = (k: number) => this.hits.findLast((h) => x >= h.x1 - k && x <= h.x2 + k && y >= h.y1 - k && y <= h.y2 + k)?.item;
    return near(0) ?? near(slop);
  }
  private gestures() {
    const el = this.canvas, down = new Map<number, { x: number; y: number }>();
    let moved = 0, vx = 0, vy = 0, at = 0, pinch = 0;
    const slide = (dx: number, dy: number) => { this.viewStart -= dx / this.ppy; this.scroll -= dy / Math.max(0.3, Math.cos(this.tilt)); this.clamp(); this.draw(); };
    el.addEventListener("pointerdown", (e) => {
      if (e.button) return;
      el.setPointerCapture(e.pointerId);
      down.set(e.pointerId, { x: e.clientX, y: e.clientY });
      this.motion = null; vx = vy = 0; pinch = 0; at = performance.now();
      if (down.size === 1) moved = 0;
    });
    el.addEventListener("pointermove", (e) => {
      const p = down.get(e.pointerId);
      if (!p) { if (e.pointerType === "mouse") { const t = this.find(e); el.style.cursor = t ? "pointer" : "grab"; el.title = t && !this.still ? t.title : ""; } return; }
      const dx = e.clientX - p.x, dy = e.clientY - p.y;
      p.x = e.clientX; p.y = e.clientY;
      moved += Math.abs(dx) + Math.abs(dy);
      if (down.size === 2) {
        const [a, b] = [...down.values()], gap = Math.hypot(a.x - b.x, a.y - b.y), cx = (a.x + b.x) / 2 - el.getBoundingClientRect().left;
        if (pinch) { const y = this.viewStart + cx / this.ppy; this.ppy *= gap / pinch; this.clamp(); this.viewStart = y - cx / this.ppy; }
        pinch = gap; vx = vy = 0;
        slide(dx / 2, dy / 2);
      } else if (moved > 5) {
        el.style.cursor = "grabbing"; el.title = "";
        const now = performance.now(), dt = Math.max(1, now - at) / 1000; at = now;
        vx = vx * 0.6 + (dx / dt) * 0.4; vy = vy * 0.6 + (dy / dt) * 0.4;
        slide(dx, dy);
      }
    });
    const up = (e: PointerEvent) => {
      if (!down.delete(e.pointerId) || down.size) { pinch = 0; return; }
      el.style.cursor = "grab";
      if (moved <= 5 || performance.now() - at > 90 || this.still || Math.hypot(vx, vy) < 120) return;
      // Glide to a stop.
      this.motion = (dt) => { slide(vx * dt, vy * dt); const k = Math.exp(-3.2 * dt); vx *= k; vy *= k; return Math.hypot(vx, vy) > 14; };
      this.draw();
    };
    el.addEventListener("pointerup", up);
    el.addEventListener("pointercancel", up);
    let click = 0;
    el.addEventListener("click", (e) => { if (moved > 5) return; const t = this.find(e, 10); clearTimeout(click); if (t) click = window.setTimeout(() => this.onPick(t), 210); });
    el.addEventListener("dblclick", (e) => { clearTimeout(click); this.zoomBy(2.5, e.clientX - el.getBoundingClientRect().left); });
    el.addEventListener("wheel", (e) => {
      e.preventDefault();
      this.motion = null;
      if (Math.abs(e.deltaX) > Math.abs(e.deltaY) || e.shiftKey) return slide(-(e.deltaX || e.deltaY), 0);
      const cx = e.clientX - el.getBoundingClientRect().left, y = this.viewStart + cx / this.ppy;
      this.ppy *= Math.exp(-clampN(e.deltaY, -120, 120) * (e.ctrlKey ? 0.01 : 0.0022));
      this.clamp();
      this.viewStart = y - cx / this.ppy;
      this.clamp(); this.draw();
    }, { passive: false });
    el.tabIndex = 0;
    el.setAttribute("role", "application");
    el.setAttribute("aria-label", "Timeline chart. Arrow keys move, plus and minus zoom. The other tabs list the same people, events and books as text.");
    el.addEventListener("keydown", (e) => {
      const by = this.w * 0.2;
      const f = ({ ArrowLeft: () => slide(by, 0), ArrowRight: () => slide(-by, 0), ArrowUp: () => slide(0, 70), ArrowDown: () => slide(0, -70), "+": () => this.zoomBy(1.8), "=": () => this.zoomBy(1.8), "-": () => this.zoomBy(1 / 1.8) } as Record<string, () => void>)[e.key];
      if (f) { e.preventDefault(); f(); }
    });
  }
}
