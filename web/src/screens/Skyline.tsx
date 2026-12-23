import { useEffect, useRef, useState } from "preact/hooks";
import { book } from "../data";
import { colors, hasWebGL, reducedMotion, threeD } from "../theme";

export interface Link3D { from: number; to: number; strength: number }
type Chart = Awaited<ReturnType<typeof make>>;
const make = async (...a: Parameters<(typeof import("../three/skyline"))["skyline"]>) => (await import("../three/skyline")).skyline(...a);

/** A 3D picture of where in the Bible something is found. The lists beside it say the same in words. */
export function Skyline({ counts, links, selected = null, onPick, unit = "verse" }: { counts: [number, number][]; links?: Link3D[]; selected?: number | null; onPick: (b: number) => void; unit?: string }) {
  const host = useRef<HTMLDivElement>(null), chart = useRef<Chart | null>(null);
  const [tip, setTip] = useState<{ b: number; x: number; y: number } | null>(null);
  const pick = useRef(onPick);
  pick.current = onPick;
  const show = threeD.value && hasWebGL(), scheme = colors.value, still = reducedMotion.value;
  const latest = useRef({ counts, links, selected });
  latest.current = { counts, links, selected };
  useEffect(() => {
    if (!show) return;
    let live = true;
    make(host.current!, { colors: scheme, still, onPick: (b) => pick.current(b), onHover: (b, x, y) => setTip(b ? { b, x, y } : null) }).then((c) => {
      if (!live) return c.destroy();
      chart.current = c;
      const l = latest.current;
      c.show(l.counts, l.links); c.select(l.selected);
    }, () => {});
    return () => { live = false; chart.current?.destroy(); chart.current = null; };
  }, [show, scheme, still]);
  useEffect(() => { chart.current?.show(counts, links); }, [counts, links]);
  useEffect(() => { chart.current?.select(selected); }, [selected]);
  if (!show) return null;
  const n = tip && (counts.find((c) => c[0] === tip.b)?.[1] ?? 0);
  return (
    <div class="skyline">
      <div ref={host} role="img" aria-label={`Found in ${counts.length} of the 66 books`} />
      <p aria-hidden="true"><span>Genesis</span><span>Malachi · Matthew</span><span>Revelation</span></p>
      {tip && <b class="tip" style={{ left: `${tip.x}px`, top: `${tip.y}px` }}>{book(tip.b)!.name} · {n} {unit}{n === 1 ? "" : "s"}</b>}
    </div>
  );
}
