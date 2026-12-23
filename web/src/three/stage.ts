/** One small three.js scene on a canvas: sizing, drawing only when something changed, and cleaning up. */
import * as THREE from "three";

export class Stage {
  readonly scene = new THREE.Scene();
  readonly camera: THREE.PerspectiveCamera;
  readonly renderer: THREE.WebGLRenderer;
  /** Called before each drawn frame; return true to keep drawing. */
  update: (dt: number, now: number) => boolean = () => false;
  onSize: (w: number, h: number) => void = () => {};
  width = 1; height = 1;
  private raf = 0;
  private last = 0;
  private visible = true;
  private dirty = true;
  private ro: ResizeObserver;
  private io: IntersectionObserver;

  constructor(readonly host: HTMLElement, opts: { fov?: number; shadows?: boolean } = {}) {
    this.renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: "low-power" });
    this.renderer.setPixelRatio(Math.min(devicePixelRatio, 2));
    if (opts.shadows) { this.renderer.shadowMap.enabled = true; this.renderer.shadowMap.type = THREE.PCFSoftShadowMap; }
    this.camera = new THREE.PerspectiveCamera(opts.fov ?? 30, 1, 0.1, 400);
    this.renderer.domElement.setAttribute("aria-hidden", "true");
    host.append(this.renderer.domElement);
    this.ro = new ResizeObserver(() => this.size());
    this.ro.observe(host);
    this.io = new IntersectionObserver((e) => { this.visible = e[0].isIntersecting; if (this.visible) this.draw(); });
    this.io.observe(host);
    this.size();
  }
  private size() {
    const w = this.host.clientWidth, h = this.host.clientHeight;
    if (!w || !h) return;
    this.width = w; this.height = h;
    this.renderer.setSize(w, h);
    this.camera.aspect = w / h;
    this.camera.updateProjectionMatrix();
    this.onSize(w, h);
    this.draw();
  }
  /** Asks for a new frame. */
  draw() {
    this.dirty = true;
    if (!this.raf && this.visible) { this.last = performance.now(); this.raf = requestAnimationFrame(this.tick); }
  }
  private tick = (now: number) => {
    this.raf = 0;
    const dt = Math.min(0.05, (now - this.last) / 1000);
    this.last = now;
    const more = this.update(dt, now);
    if (this.dirty || more) { this.dirty = false; this.renderer.render(this.scene, this.camera); }
    if ((more || this.dirty) && this.visible && !this.raf) this.raf = requestAnimationFrame(this.tick);
  };
  /** What the pointer is over. */
  pick(e: { clientX: number; clientY: number }, objects: THREE.Object3D[]) {
    const r = this.renderer.domElement.getBoundingClientRect();
    const p = new THREE.Vector2(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1);
    const ray = new THREE.Raycaster();
    ray.setFromCamera(p, this.camera);
    return ray.intersectObjects(objects, false)[0];
  }
  destroy() {
    cancelAnimationFrame(this.raf);
    this.raf = -1;
    this.ro.disconnect();
    this.io.disconnect();
    this.scene.traverse((o) => {
      const m = o as THREE.Mesh;
      m.geometry?.dispose();
      for (const x of m.material ? [m.material].flat() : []) { for (const v of Object.values(x)) if (v instanceof THREE.Texture) v.dispose(); x.dispose(); }
    });
    this.renderer.dispose();
    this.renderer.forceContextLoss();
    this.renderer.domElement.remove();
  }
}
/** Moves a value toward a goal smoothly, whatever the frame rate. */
export const damp = (a: number, b: number, speed: number, dt: number) => a + (b - a) * (1 - Math.exp(-speed * dt));
export { THREE };
