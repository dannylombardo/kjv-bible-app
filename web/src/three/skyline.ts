/** The 66 books as a row of towers: how often something appears in each, and arcs for cross references. */
import { book, books } from "../data";
import type { Scheme } from "../theme";
import { damp, Stage, THREE } from "./stage";

const GAP = 0.36;
const place = (id: number) => (id - 33.5) * GAP + (id > 39 ? 0.35 : -0.35);

export function skyline(host: HTMLElement, opts: { colors: Scheme; still: boolean; onPick: (book: number) => void; onHover: (book: number | null, x: number, y: number) => void }) {
  const st = new Stage(host, { fov: 26 });
  const { scene, camera } = st, c = opts.colors;
  scene.add(new THREE.HemisphereLight(0xffffff, c.pageEdge, 2.1));
  const sun = new THREE.DirectionalLight(0xfff0d8, 2.2);
  sun.position.set(-5, 8, 6);
  scene.add(sun);
  const floor = new THREE.Mesh(new THREE.BoxGeometry(66 * GAP + 1.6, 0.12, 1.5), new THREE.MeshStandardMaterial({ color: c.pageEdge, roughness: 1 }));
  floor.position.y = -0.07;
  scene.add(floor);

  // Towers rise from the floor, so the shape is moved up to stand on its base.
  const box = new THREE.BoxGeometry(GAP * 0.74, 1, 0.62);
  box.translate(0, 0.5, 0);
  const bars = new THREE.InstancedMesh(box, new THREE.MeshStandardMaterial({ roughness: 0.55 }), 66);
  scene.add(bars);
  const now = new Float32Array(66), goal = new Float32Array(66);
  const arcs = new THREE.Group();
  scene.add(arcs);
  const m = new THREE.Matrix4(), color = new THREE.Color();
  let selected: number | null = null, hover: number | null = null, turn = 0, wantTurn = 0, count = new Map<number, number>();

  const paint = () => {
    for (let i = 0; i < 66; i++) {
      const id = i + 1, dim = selected !== null && selected !== id;
      color.set(!count.get(id) ? c.outlineVariant : id === hover ? c.fg : book(id)!.old ? c.primary : c.tertiary);
      if (dim) color.lerp(new THREE.Color(c.bg), 0.62);
      bars.setColorAt(i, color);
    }
    bars.instanceColor!.needsUpdate = true;
  };
  const pose = () => {
    for (let i = 0; i < 66; i++) bars.setMatrixAt(i, m.makeScale(1, Math.max(0.03, now[i]), 1).setPosition(place(i + 1), 0, 0));
    bars.instanceMatrix.needsUpdate = true;
    bars.computeBoundingSphere();
  };
  // A long lens keeps the towers upright. On narrow screens they are stretched to fill the height.
  const HALF = Math.tan((18 * Math.PI) / 180), DIST = (66 * GAP * 0.54) / HALF;
  let seen = 6;
  st.onSize = (w, h) => {
    seen = (2 * DIST * HALF * h) / w;
    camera.fov = (2 * Math.atan((HALF * h) / w) * 180) / Math.PI;
    camera.updateProjectionMatrix();
    scene.scale.y = Math.min(2.4, Math.max(1, seen / 6));
  };
  st.onSize(st.width, st.height);
  st.update = (dt) => {
    let moving = false;
    for (let i = 0; i < 66; i++) {
      if (Math.abs(goal[i] - now[i]) < 0.002) { now[i] = goal[i]; continue; }
      now[i] = opts.still ? goal[i] : damp(now[i], goal[i], 5 - i * 0.03, dt);
      moving = true;
    }
    if (moving || !count.size) pose();
    turn = damp(turn, wantTurn, 6, dt);
    camera.position.set(Math.sin(turn) * DIST, 9 + 0.36 * seen, Math.cos(turn) * DIST);
    camera.lookAt(0, 0.36 * seen, 0);
    return moving || Math.abs(turn - wantTurn) > 0.001;
  };

  const el = st.renderer.domElement;
  const bookAt = (e: MouseEvent) => { const h = st.pick(e, [bars]); return h ? h.instanceId! + 1 : null; };
  el.addEventListener("pointermove", (e) => {
    const r = el.getBoundingClientRect();
    wantTurn = opts.still ? 0 : -((e.clientX - r.left) / r.width - 0.5) * 0.35;
    const b = bookAt(e);
    if (b !== hover) { hover = b; paint(); el.style.cursor = b && count.get(b) ? "pointer" : ""; }
    opts.onHover(b, e.clientX - r.left, e.clientY - r.top);
    st.draw();
  });
  el.addEventListener("pointerleave", () => { hover = null; wantTurn = 0; paint(); opts.onHover(null, 0, 0); st.draw(); });
  el.addEventListener("click", (e) => { const b = bookAt(e); if (b && count.get(b)) opts.onPick(b); });

  return {
    /** Tower heights by book, and optional arcs from one book to others with a strength from 0 to 1. */
    show(counts: [number, number][], links: { from: number; to: number; strength: number }[] = []) {
      count = new Map(counts);
      const top = Math.max(1, ...counts.map((x) => x[1]));
      // A gentle curve keeps books with only a few visible beside the giants.
      for (const b of books) goal[b.id - 1] = count.get(b.id) ? 0.12 + 2.9 * (count.get(b.id)! / top) ** 0.7 * (links.length ? 0.4 : 1) : 0;
      for (const a of [...arcs.children] as THREE.Mesh[]) { a.geometry.dispose(); (a.material as THREE.Material).dispose(); arcs.remove(a); }
      for (const l of links.slice(0, 80)) {
        const a = place(l.from), b = place(l.to), y = 0.05, span = Math.abs(b - a);
        const h = 0.6 + Math.min(3.1, span * 0.34);
        const curve = new THREE.CubicBezierCurve3(new THREE.Vector3(a, y, 0.36), new THREE.Vector3(a, h * 1.3, 0.5), new THREE.Vector3(b, h * 1.3, 0.5), new THREE.Vector3(b, y, 0.36));
        const tube = new THREE.Mesh(new THREE.TubeGeometry(curve, 28, 0.012 + 0.03 * l.strength, 5), new THREE.MeshBasicMaterial({ color: book(l.to)!.old ? c.primary : c.tertiary, transparent: true, opacity: 0.35 + 0.6 * l.strength }));
        arcs.add(tube);
      }
      paint(); pose(); st.draw();
    },
    select(b: number | null) { selected = b; paint(); st.draw(); },
    destroy() { st.destroy(); },
  };
}
