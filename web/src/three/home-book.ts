/** The open Bible on the home page: curved pages set with the chapter you're reading. */
import type { Scheme } from "../theme";
import { damp, Stage, THREE } from "./stage";

export interface PageText { book: string; chapter: number; verses: string[]; font: string }
const W = 2.1, D = 3, SEG = 40; // page width, page height, curve steps
/** Height of the paper across a page: up out of the spine, then easing down to the edge. */
const curve = (x: number) => 0.05 + 0.34 * Math.sin(Math.min(1, x / 0.55) * Math.PI * 0.5) - 0.16 * Math.max(0, x - 0.55) ** 1.3;

/** A page's upper surface; side is -1 for left, 1 for right. */
function surface(side: number, w = W, d = D, lift = 0) {
  const g = new THREE.PlaneGeometry(w, d, SEG, 1), p = g.attributes.position;
  for (let i = 0; i < p.count; i++) {
    const u = p.getX(i) / w + 0.5, x = side > 0 ? u : 1 - u;
    p.setXYZ(i, side * x * w, curve(x) + lift, -p.getY(i));
  }
  g.computeVertexNormals();
  return g;
}
/** The stack of pages under it. */
function block(side: number) {
  const s = new THREE.Shape();
  s.moveTo(0, 0);
  for (let i = 0; i <= SEG; i++) s.lineTo(side * (i / SEG) * W, curve(i / SEG) - 0.004);
  s.lineTo(side * W, 0);
  s.closePath();
  const g = new THREE.ExtrudeGeometry(s, { depth: D, bevelEnabled: false });
  g.translate(0, 0, -D / 2);
  return g;
}

function pageTexture(text: PageText, side: number, c: Scheme) {
  const cv = document.createElement("canvas");
  cv.width = 1024; cv.height = Math.round((1024 * D) / W);
  const g = cv.getContext("2d")!, H = cv.height;
  g.fillStyle = c.page;
  g.fillRect(0, 0, 1024, H);
  const inner = side > 0 ? 130 : 100, outer = side > 0 ? 100 : 130, w = 1024 - inner - outer;
  const font = (px: number, weight = 400) => `${weight} ${px}px ${text.font}`;
  let y = 130, n = 0;
  if (side < 0) {
    g.textAlign = "center";
    g.fillStyle = c.primary; g.font = `600 64px Lora, serif`;
    g.fillText(text.book, inner + w / 2, 190, w);
    g.fillStyle = c.fg; g.font = `400 300px Lora, serif`;
    g.fillText(String(text.chapter), inner + w / 2, 500);
    g.fillStyle = c.primary; g.fillRect(inner + w / 2 - 60, 560, 120, 6);
    g.textAlign = "left";
    y = 690;
  }
  // Text runs from the left page onto the right.
  const flow: string[][] = text.verses.map((v, i) => [String(i + 1), ...v.split(" ")]);
  const size = 38, line = 60;
  const lines: { n?: string; words: string[]; last: boolean }[] = [];
  g.font = font(size);
  for (const [num, ...ws] of flow) {
    let row: string[] = [], width = 44, start = true;
    for (const word of ws) {
      const add = g.measureText(word + " ").width;
      if (width + add > w && row.length) { lines.push({ n: start ? num : undefined, words: row, last: false }); start = false; row = []; width = 0; }
      row.push(word); width += add;
    }
    lines.push({ n: start ? num : undefined, words: row, last: true });
  }
  const leftRows = Math.floor((H - 100 - 690) / line);
  for (const l of side < 0 ? lines.slice(0, leftRows) : lines.slice(leftRows)) {
    if (y > H - 110) break;
    let x = inner, room = w;
    if (l.n) { g.fillStyle = c.primary; g.font = font(24, 700); g.fillText(l.n, x, y - 12); x += 44; room -= 44; }
    g.fillStyle = c.fg; g.font = font(size);
    const widths = l.words.map((t) => g.measureText(t).width);
    const gap = l.last || l.words.length < 2 ? g.measureText(" ").width : (room - widths.reduce((a, b) => a + b, 0)) / (l.words.length - 1);
    l.words.forEach((t, i) => { g.fillText(t, x, y); x += widths[i] + gap; });
    y += line; n++;
  }
  // Shade falling into the spine.
  const shade = g.createLinearGradient(side > 0 ? 0 : 1024, 0, side > 0 ? 260 : 764, 0);
  shade.addColorStop(0, "rgba(30,15,0,.42)"); shade.addColorStop(1, "rgba(30,15,0,0)");
  g.fillStyle = shade; g.fillRect(0, 0, 1024, H);
  const t = new THREE.CanvasTexture(cv);
  t.colorSpace = THREE.SRGBColorSpace;
  t.anisotropy = 8;
  return t;
}
/** Fine lines for the cut edges of the pages. */
function edgeTexture(c: Scheme) {
  const cv = document.createElement("canvas");
  cv.width = 8; cv.height = 128;
  const g = cv.getContext("2d")!;
  g.fillStyle = c.page; g.fillRect(0, 0, 8, 128);
  g.fillStyle = c.pageEdge;
  for (let i = 0; i < 128; i += 4) g.fillRect(0, i, 8, 1.5);
  const t = new THREE.CanvasTexture(cv);
  t.wrapS = t.wrapT = THREE.RepeatWrapping;
  t.repeat.set(1, 4);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

export function homeBook(host: HTMLElement, opts: { text: PageText; colors: Scheme; dark: boolean; still: boolean; onOpen: () => void }) {
  const st = new Stage(host, { fov: 28, shadows: true });
  const { scene, camera } = st, c = opts.colors;
  scene.add(new THREE.HemisphereLight(0xffffff, c.leather, opts.dark ? 1.3 : 1.9));
  const key = new THREE.DirectionalLight(0xffe2b8, opts.dark ? 1.9 : 1.75);
  key.position.set(-4.5, 7, 3);
  key.castShadow = true;
  key.shadow.mapSize.set(1024, 1024);
  Object.assign(key.shadow.camera, { left: -4, right: 4, top: 4, bottom: -4 });
  key.shadow.radius = 6; key.shadow.bias = -0.002;
  scene.add(key);
  // A soft shadow on the desk.
  const cv = document.createElement("canvas");
  cv.width = cv.height = 128;
  const g2 = cv.getContext("2d")!;
  g2.filter = "blur(9px)";
  g2.fillRect(26, 26, 76, 76);
  const floor = new THREE.Mesh(new THREE.PlaneGeometry(W * 3.5, D * 1.9), new THREE.MeshBasicMaterial({ map: new THREE.CanvasTexture(cv), transparent: true, opacity: opts.dark ? 0.7 : 0.42, depthWrite: false }));
  floor.rotation.x = -Math.PI / 2; floor.position.set(0.16, -0.1, 0.08);
  scene.add(floor);

  const bible = new THREE.Group();
  scene.add(bible);
  const leather = new THREE.MeshStandardMaterial({ color: c.leather, roughness: 0.62 });
  const edge = new THREE.MeshStandardMaterial({ map: edgeTexture(c), roughness: 0.9 });
  const halves = [-1, 1].map((side) => {
    const half = new THREE.Group();
    const cover = new THREE.Mesh(new THREE.BoxGeometry(W + 0.14, 0.07, D + 0.2), leather);
    cover.position.set((side * (W + 0.14)) / 2, -0.04, 0);
    const pages = new THREE.Mesh(block(side), edge);
    const top = new THREE.Mesh(surface(side), new THREE.MeshStandardMaterial({ map: pageTexture(opts.text, side, c), roughness: 0.95, side: THREE.DoubleSide }));
    for (const m of [cover, pages, top]) { m.castShadow = m.receiveShadow = true; half.add(m); }
    top.castShadow = false;
    bible.add(half);
    return half;
  });
  // Ribbon: down the right page near the spine and over the bottom edge.
  const rib = new THREE.PlaneGeometry(0.085, D + 0.75, 1, 30), rp = rib.attributes.position;
  for (let i = 0; i < rp.count; i++) {
    const z = -rp.getY(i) + 0.35, over = Math.max(0, z - D / 2);
    const x = 0.13 + rp.getX(i) + 0.05 * Math.sin(z * 1.3);
    rp.setXYZ(i, x, Math.max(-0.07, curve(x / W) + 0.012 - over * over * 9), Math.min(z, D / 2 + 0.02 + over * 0.75));
  }
  rib.computeVertexNormals();
  const ribbon = new THREE.Mesh(rib, new THREE.MeshStandardMaterial({ color: c.primary, roughness: 0.5, side: THREE.DoubleSide }));
  ribbon.castShadow = true;
  bible.add(ribbon);

  let t = opts.still ? 1 : 0, px = 0, py = 0, gx = 0, gy = 0, flying = 0, dist = 9;
  st.onSize = (w, h) => { const a = w / h; dist = a > 1.45 ? 8.1 : 11.8 / a; };
  st.onSize(st.width, st.height);
  st.update = (dt) => {
    t = Math.min(1, t + dt / 1.5);
    const open = 1 - (1 - t) ** 3;
    halves[0].rotation.z = -Math.PI * 0.94 * (1 - open);
    ribbon.visible = open > 0.6;
    px = damp(px, gx, 5, dt); py = damp(py, gy, 5, dt);
    if (flying) flying = Math.min(1, flying + dt / 0.55);
    const f = flying * flying;
    const r = dist * (1 - f * 0.62), up = 0.98 + py * 0.1 + f * 0.45, turn = -0.28 + px * 0.3 + (1 - open) * 0.7;
    const a = turn * (1 - f);
    camera.position.set(Math.sin(a) * Math.cos(up) * r, Math.sin(up) * r, Math.cos(a) * Math.cos(up) * r);
    camera.lookAt(0, 0.1, 0.05);
    if (flying === 1) { opts.onOpen(); return false; }
    return t < 1 || flying > 0 || Math.abs(px - gx) + Math.abs(py - gy) > 0.002;
  };
  const move = (e: PointerEvent) => {
    if (opts.still || e.pointerType === "touch") return;
    gx = (e.clientX / innerWidth - 0.5) * 2; gy = (e.clientY / innerHeight - 0.5) * 2;
    st.draw();
  };
  addEventListener("pointermove", move);
  st.draw();
  return {
    /** Flies into the pages, then opens the reader. */
    enter() { if (opts.still) opts.onOpen(); else if (!flying) { flying = 0.001; st.draw(); } },
    destroy() { removeEventListener("pointermove", move); st.destroy(); },
  };
}
