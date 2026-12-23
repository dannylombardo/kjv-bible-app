/**
 * The reader's book: a chapter flows into page-sized columns, and leaves turn in 3D around the spine.
 * Wide screens show two facing pages; narrow ones show a single page.
 */
import { book, chapters, verseOf } from "./data";

export interface BookHost {
  /** The finished markup for a chapter, by its place in the Bible. */
  html(index: number): Promise<string>;
  /** Restores highlight and selection colors on freshly drawn pages. */
  decorate(root: HTMLElement): void;
  onChapter(index: number): void;
  animate(): boolean;
}
interface Spot { index: number; spread: number }
interface Made { html: string; pages: number }

const el = (cls: string, parent?: HTMLElement) => { const d = document.createElement("div"); d.className = cls; parent?.append(d); return d; };
const ease = (t: number) => (t < 0.5 ? 2 * t * t : 1 - (-2 * t + 2) ** 2 / 2);

export class BookEngine {
  private book: HTMLElement;
  private left: HTMLElement; private right: HTMLElement;
  private leaf: HTMLElement; private front: HTMLElement; private backside: HTMLElement;
  private measure: HTMLElement;
  private made = new Map<number, Promise<Made>>();
  private at: Spot = { index: 0, spread: 0 };
  private double = true;
  private w = 0; private h = 0;
  private turning = false;
  private frame = 0;
  private epoch = 0;
  private alive = true;
  private resize: ResizeObserver;
  private cleanup: (() => void)[] = [];

  constructor(private stage: HTMLElement, private host: BookHost) {
    this.book = el("book", stage);
    el("cover", this.book);
    el("block block-l", this.book); el("block block-r", this.book);
    this.left = this.page("left"); this.right = this.page("right");
    this.leaf = el("leaf", this.book);
    this.front = this.page("right face", this.leaf); this.backside = this.page("left face back", this.leaf);
    this.leaf.hidden = true;
    this.leaf.setAttribute("aria-hidden", "true");
    this.measure = el("measure page-text", stage);
    this.measure.setAttribute("aria-hidden", "true");
    this.gestures();
    let first = true;
    this.resize = new ResizeObserver(() => { if (first) { first = false; return; } this.relayout(); });
    this.layout();
    this.resize.observe(stage);
  }

  private page(cls: string, parent = this.book) {
    const p = el("page " + cls, parent);
    el("clip", p); el("foot", p); el("shade", p);
    return p;
  }

  destroy() {
    this.alive = false;
    cancelAnimationFrame(this.frame);
    this.resize.disconnect();
    this.cleanup.forEach((f) => f());
    this.stage.replaceChildren();
  }

  private layout() {
    const r = this.stage.getBoundingClientRect();
    this.double = r.width >= 820 && r.width > r.height * 0.95;
    const gutter = this.double ? 44 : 14;
    const pageH = Math.max(260, Math.min(r.height - (this.double ? 40 : 18), 1000));
    const pageW = Math.floor(this.double ? Math.min((r.width - gutter * 2) / 2, pageH * 0.86, 640) : Math.min(r.width - gutter * 2, 640));
    const margin = parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--margin")) || 20;
    this.w = Math.round(pageW - margin * 2 - (this.double ? 24 : 8));
    this.h = Math.round(pageH - (this.double ? 92 : 70));
    this.book.classList.toggle("single", !this.double);
    for (const [k, v] of Object.entries({ "--pw": pageW, "--ph": pageH, "--tw": this.w, "--th": this.h })) this.stage.style.setProperty(k, v + "px");
  }

  private get step() { return this.w + 60; } // column plus the 60px gap set in CSS
  private get per() { return this.double ? 2 : 1; }

  private chapter(index: number): Promise<Made> {
    let m = this.made.get(index);
    if (!m) {
      const epoch = this.epoch;
      m = this.host.html(index).then((html) => {
        if (!this.alive || epoch !== this.epoch) return { html, pages: 1 };
        this.measure.innerHTML = html;
        const pages = Math.max(1, Math.round((this.measure.scrollWidth + 60) / this.step));
        return { html, pages };
      });
      m.catch(() => this.made.delete(index));
      this.made.set(index, m);
    }
    return m;
  }
  private spreads(m: Made) { return Math.ceil(m.pages / this.per); }

  private async near(spot: Spot, by: 1 | -1): Promise<Spot | null> {
    const m = await this.chapter(spot.index);
    if (by > 0) {
      if (spot.spread + 1 < this.spreads(m)) return { index: spot.index, spread: spot.spread + 1 };
      return spot.index + 1 < chapters.length ? { index: spot.index + 1, spread: 0 } : null;
    }
    if (spot.spread > 0) return { index: spot.index, spread: spot.spread - 1 };
    if (spot.index === 0) return null;
    return { index: spot.index - 1, spread: this.spreads(await this.chapter(spot.index - 1)) - 1 };
  }

  private async paint(page: HTMLElement, spot: Spot, side: 0 | 1) {
    const m = await this.chapter(spot.index);
    const n = spot.spread * this.per + side;
    const [clip, foot] = page.children as unknown as HTMLElement[];
    const ref = chapters[spot.index];
    page.classList.toggle("blank", n >= m.pages);
    if (n >= m.pages) {
      const next = chapters[spot.index + 1];
      clip.innerHTML = next
        ? `<div class="page-end"><i></i><button type="button" class="btn tonal" data-turn="1">Next: ${book(next.book)!.name} ${next.chapter}</button></div>`
        : `<div class="page-end"><i></i><p>The end</p></div>`;
      foot.textContent = "";
      return;
    }
    const flow = el("page-text");
    flow.innerHTML = m.html;
    flow.style.transform = n ? `translateX(${-n * this.step}px)` : "";
    this.host.decorate(flow);
    clip.replaceChildren(flow);
    foot.textContent = `${book(ref.book)!.name} ${ref.chapter}${m.pages > 1 ? `  ·  ${n + 1} of ${m.pages}` : ""}`;
  }

  private async show(spot: Spot) {
    this.at = spot;
    const jobs = [this.paint(this.double ? this.left : this.right, spot, 0)];
    if (this.double) jobs.push(this.paint(this.right, spot, 1));
    await Promise.all(jobs);
    this.left.removeAttribute("aria-hidden");
    this.right.toggleAttribute("inert", false);
    if (this.double) this.right.setAttribute("aria-hidden", "true"); else this.right.removeAttribute("aria-hidden");
    this.thickness(spot.index);
    // Get the neighbours ready so the next turn is instant.
    for (const i of [spot.index + 1, spot.index - 1]) if (chapters[i]) this.chapter(i).catch(() => {});
  }

  /** The stacks of pages at each side grow and shrink as you move through the Bible. */
  private thickness(index: number) {
    const t = index / (chapters.length - 1);
    this.stage.style.setProperty("--left-stack", (4 + 16 * t).toFixed(1) + "px");
    this.stage.style.setProperty("--right-stack", (4 + 16 * (1 - t)).toFixed(1) + "px");
  }

  /** Opens a chapter, at a verse if given. */
  async open(index: number, verse = 0): Promise<void> {
    const epoch = this.epoch;
    const m = await this.chapter(index);
    if (!this.alive) return;
    if (epoch !== this.epoch) return this.open(index, verse); // the page size or style changed meanwhile
    let page = 0;
    if (verse > 1) {
      this.measure.innerHTML = m.html;
      const v = [...this.measure.querySelectorAll<HTMLElement>("[data-v]")].find((e) => verseOf(+e.dataset.v!) === verse);
      const r = v?.getClientRects()[0];
      if (r) page = Math.min(m.pages - 1, Math.floor((r.left - this.measure.getBoundingClientRect().left + 5) / this.step));
    }
    const target = { index, spread: Math.floor(page / this.per) };
    const near = Math.abs(index - this.at.index) === 1 && this.book.dataset.ready;
    if (near && !this.turning && this.host.animate()) await this.turnTo(target, index > this.at.index ? 1 : -1);
    else await this.show(target);
    if (this.alive && epoch !== this.epoch) return this.open(index, verse);
    this.book.dataset.ready = "1";
    this.host.onChapter(index);
    if (verse > 0) this.flash(verse);
  }
  private flash(verse: number) {
    for (const e of this.stage.querySelectorAll<HTMLElement>(".book [data-v]")) {
      if (verseOf(+e.dataset.v!) !== verse) continue;
      e.classList.remove("flash");
      void e.offsetWidth;
      e.classList.add("flash");
      e.addEventListener("animationend", () => e.classList.remove("flash"), { once: true });
    }
  }

  /** Draws again after the text, style or window changed, keeping the reader's place. */
  async relayout() {
    if (!this.alive) return;
    const first = this.firstVerse();
    this.epoch++;
    this.made.clear();
    this.turning = false;
    this.leaf.hidden = true;
    this.layout();
    if (!this.book.dataset.ready) return; // still opening, which starts over by itself
    const { index } = this.at;
    const m = await this.chapter(index);
    if (!this.alive) return;
    let page = 0;
    this.measure.innerHTML = m.html;
    const v = first && this.measure.querySelector<HTMLElement>(`[data-v="${first}"]`);
    const r = v && v.getClientRects()[0];
    if (r && verseOf(first!) > 1) page = Math.min(m.pages - 1, Math.floor((r.left - this.measure.getBoundingClientRect().left + 5) / this.step));
    await this.show({ index, spread: Math.min(Math.floor(page / this.per), this.spreads(m) - 1) });
  }
  /** The first verse that starts on the visible spread. */
  firstVerse(): number | null {
    const clip = (this.double ? this.left : this.right).firstElementChild!;
    const box = clip.getBoundingClientRect();
    for (const e of clip.querySelectorAll<HTMLElement>("[data-v]")) {
      const r = e.getClientRects()[0];
      if (r && r.left >= box.left - 4) return +e.dataset.v!;
    }
    return null;
  }
  redecorate() { for (const c of this.stage.querySelectorAll<HTMLElement>(".book .page-text")) this.host.decorate(c); }

  // ---------------------------------------------------------------- turning

  private async prepare(to: Spot, dir: 1 | -1) {
    // Forward: the leaf carries the current right page away and shows the next left page on its back.
    const from = this.at;
    const d = this.double;
    if (dir > 0) {
      await Promise.all([this.paint(this.front, from, d ? 1 : 0), d && this.paint(this.backside, to, 0)]);
      this.pose(0); this.leaf.hidden = false;
      await this.paint(this.right, to, d ? 1 : 0);
    } else {
      await Promise.all([this.paint(this.front, to, d ? 1 : 0), d && this.paint(this.backside, from, 0)]);
      this.pose(1); this.leaf.hidden = false;
      if (d) await this.paint(this.left, to, 0);
    }
    if (!d) this.backside.firstElementChild!.replaceChildren();
  }
  /** 0 is flat on the right, 1 is flat on the left. */
  private pose(t: number) {
    const lift = Math.sin(Math.PI * t);
    this.leaf.style.transform = `translateZ(${1 + lift * 6}px) rotateY(${-180 * t}deg) skewY(${(-1.6 * lift).toFixed(2)}deg)`;
    this.book.style.setProperty("--lift", lift.toFixed(3));
    this.book.style.setProperty("--turn", t.toFixed(3));
  }
  private run(from: number, to: number, ms: number): Promise<void> {
    cancelAnimationFrame(this.frame);
    return new Promise((done) => {
      const t0 = performance.now();
      const tick = (now: number) => {
        const k = Math.min(1, Math.max(0, (now - t0) / ms));
        this.pose(from + (to - from) * ease(k));
        if (k < 1 && this.alive) this.frame = requestAnimationFrame(tick); else done();
      };
      this.frame = requestAnimationFrame(tick);
    });
  }
  private async settle(spot: Spot) {
    const changed = spot.index !== this.at.index;
    await this.show(spot);
    this.leaf.hidden = true;
    this.pose(0);
    this.turning = false;
    if (changed) this.host.onChapter(spot.index);
  }
  private async turnTo(to: Spot, dir: 1 | -1) {
    this.turning = true;
    const epoch = this.epoch;
    await this.prepare(to, dir);
    await this.run(dir > 0 ? 0 : 1, dir > 0 ? 1 : 0, 680);
    if (epoch === this.epoch) await this.settle(to);
  }
  async turn(dir: 1 | -1) {
    if (this.turning) return;
    this.turning = true;
    try {
      const to = await this.near(this.at, dir);
      if (!to) { this.turning = false; return; }
      if (this.host.animate()) await this.turnTo(to, dir); else await this.settle(to);
    } catch { this.turning = false; this.leaf.hidden = true; }
  }

  /** Drag a page across to turn it, and let go to finish or drop it back. */
  private gestures() {
    let down: { x: number; y: number; id: number } | null = null;
    interface Drag { dir: 1 | -1; to: Spot | null; ready: boolean; loaded: boolean; t: number }
    let drag: Drag | null = null;
    let dragged = false;
    const span = () => this.w * (this.double ? 2 : 1.1);
    const at = (x: number) => {
      const d = (x - down!.x) / span();
      return drag!.dir > 0 ? Math.min(1, Math.max(0, -d)) : Math.max(0, Math.min(1, 1 - d));
    };
    const onDown = (e: PointerEvent) => { dragged = false; if (e.button === 0 && !this.turning) down = { x: e.clientX, y: e.clientY, id: e.pointerId }; };
    const onMove = (e: PointerEvent) => {
      if (!down || e.pointerId !== down.id) return;
      const dx = e.clientX - down.x, dy = e.clientY - down.y;
      if (!drag) {
        if (Math.abs(dx) < 10 || Math.abs(dx) < Math.abs(dy) * 1.2 || this.turning) return;
        dragged = true;
        const dir = dx < 0 ? 1 : -1;
        const mine: Drag = (drag = { dir, to: null, ready: false, loaded: false, t: dir > 0 ? 0 : 1 });
        this.turning = true;
        this.stage.setPointerCapture(e.pointerId);
        this.near(this.at, dir).then(async (to) => {
          mine.to = to;
          if (to && this.host.animate()) { await this.prepare(to, dir); mine.ready = true; this.pose(mine.t); }
          mine.loaded = true;
          if (drag !== mine) finish(mine);
        }).catch(() => { this.turning = false; });
      }
      drag.t = at(e.clientX);
      if (drag.ready) this.pose(drag.t);
    };
    const finish = async (g: Drag) => {
      if (!g.to) { this.turning = false; return; }
      const moved = g.dir > 0 ? g.t : 1 - g.t;
      const go = moved > 0.12;
      if (!g.ready) { if (go) await this.settle(g.to); else this.turning = false; return; }
      const end = go === g.dir > 0 ? 1 : 0;
      await this.run(g.t, end, 180 + 420 * Math.abs(end - g.t));
      await this.settle(go ? g.to : this.at);
    };
    const onUp = (e: PointerEvent) => {
      if (!down || e.pointerId !== down.id) return;
      down = null;
      const g = drag;
      drag = null;
      if (g?.loaded) finish(g);
    };
    const onClick = (e: MouseEvent) => { if (dragged) { e.stopPropagation(); e.preventDefault(); dragged = false; } };
    let wheel = 0;
    const onWheel = (e: WheelEvent) => {
      if (e.ctrlKey) return;
      e.preventDefault();
      const d = Math.abs(e.deltaY) > Math.abs(e.deltaX) ? e.deltaY : e.deltaX;
      const now = performance.now();
      if (Math.abs(d) < 8 || now - wheel < 750) return;
      wheel = now;
      this.turn(d > 0 ? 1 : -1);
    };
    const s = this.stage;
    s.addEventListener("pointerdown", onDown);
    s.addEventListener("pointermove", onMove);
    s.addEventListener("pointerup", onUp);
    s.addEventListener("pointercancel", onUp);
    s.addEventListener("click", onClick, true);
    s.addEventListener("wheel", onWheel, { passive: false });
    this.cleanup.push(() => {
      s.removeEventListener("pointerdown", onDown); s.removeEventListener("pointermove", onMove); s.removeEventListener("pointerup", onUp);
      s.removeEventListener("pointercancel", onUp); s.removeEventListener("click", onClick, true); s.removeEventListener("wheel", onWheel);
    });
  }
}
