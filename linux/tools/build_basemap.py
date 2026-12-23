#!/usr/bin/env python3
"""Builds linux/data/basemap.db: a small offline map of the Bible lands (coast, seas, lakes, rivers).

Natural Earth (public domain) is cut into vector tiles that use the same layer names as OpenFreeMap, so one
map style draws both. The atlas always has this map; the detailed online tiles are drawn over it when there is
a connection.

    pip install shapely mapbox-vector-tile
    python3 linux/tools/build_basemap.py /tmp/ne      # folder with the ne_10m_*.geojson files
"""
import gzip
import json
import math
import sqlite3
import sys
from pathlib import Path

import mapbox_vector_tile
from shapely import STRtree
from shapely.geometry import box, shape
from shapely.ops import transform
from shapely.validation import make_valid

EXTENT = 4096
WORLD = 20037508.342789244
# Spain to Persia, Germany to Ethiopia: everywhere the Bible's places and journeys go.
REGION = (-12.0, 8.0, 66.0, 50.0)
MAX_ZOOM = 7


def merc(x, y, z=None):
    y = max(-85.0511, min(85.0511, y))
    return x * WORLD / 180, math.log(math.tan((90 + y) * math.pi / 360)) * WORLD / math.pi


def project(geom):
    return transform(lambda xs, ys: tuple(zip(*(merc(x, y) for x, y in zip(xs, ys)))), geom)


def load(folder, name):
    data = json.loads((folder / f"{name}.geojson").read_text(encoding="utf-8"))
    for f in data["features"]:
        if f.get("geometry"):
            yield shape(f["geometry"]), {k.lower(): v for k, v in f["properties"].items()}


def tile_range(z):
    n = 2 ** z
    (x0, y1), (x1, y0) = merc(REGION[0], REGION[1]), merc(REGION[2], REGION[3])
    f = lambda v: (v + WORLD) / (2 * WORLD) * n
    return range(max(0, int(f(x0))), min(n - 1, int(f(x1))) + 1), range(max(0, int(n - f(y0))), min(n - 1, int(n - f(y1))) + 1)


def main():
    src = Path(sys.argv[1])
    out = Path(__file__).resolve().parent.parent / "data" / "basemap.db"
    out.unlink(missing_ok=True)
    region = box(REGION[0] - 20, max(-60, REGION[1] - 20), REGION[2] + 20, REGION[3] + 20)
    water, rivers = [], []
    for geom, p in load(src, "ne_10m_ocean"):
        g = make_valid(geom).intersection(region)
        # Cut into a grid so each tile only clips a small piece.
        for i in range(-40, 90, 5):
            for j in range(-15, 75, 5):
                part = g.intersection(box(i, j, i + 5, j + 5))
                if not part.is_empty:
                    water.append((project(part), {"class": "ocean"}, 0))
    for name in ("ne_10m_lakes", "ne_10m_lakes_europe"):
        for geom, p in load(src, name):
            g = make_valid(geom).intersection(region)
            if not g.is_empty:
                water.append((project(g), {"class": "lake", "name:en": p.get("name_en") or p.get("name") or ""}, p.get("scalerank") or 0))
    for name in ("ne_10m_rivers_lake_centerlines", "ne_10m_rivers_europe"):
        for geom, p in load(src, name):
            g = geom.intersection(region)
            if not g.is_empty:
                rivers.append((project(g), {"class": "river", "name:en": p.get("name_en") or p.get("name") or ""}, p.get("scalerank") or 0))
    layers = {"water": (water, STRtree([g for g, _, _ in water])), "waterway": (rivers, STRtree([g for g, _, _ in rivers]))}

    db = sqlite3.connect(out)
    db.execute("CREATE TABLE tiles(z INTEGER, x INTEGER, y INTEGER, data BLOB, PRIMARY KEY(z, x, y)) WITHOUT ROWID")
    count = 0
    for z in range(0, MAX_ZOOM + 1):
        xs, ys = tile_range(z) if z > 2 else (range(2 ** z), range(2 ** z))
        size = 2 * WORLD / 2 ** z
        for x in xs:
            for y in ys:
                left, top = -WORLD + x * size, WORLD - y * size
                clip = box(left - size / 32, top - size - size / 32, left + size + size / 32, top + size / 32)
                tile = []
                for name, (feats, tree) in layers.items():
                    found = []
                    for i in tree.query(clip):
                        geom, props, rank = feats[i]
                        if rank > z + 3:
                            continue
                        g = geom.simplify(size / EXTENT * 6).intersection(clip)
                        if g.is_empty:
                            continue
                        found.append({"geometry": g, "properties": {k: v for k, v in props.items() if v}})
                    if found:
                        tile.append({"name": name, "features": found})
                data = mapbox_vector_tile.encode(tile, default_options={
                    "quantize_bounds": (left, top - size, left + size, top), "extents": EXTENT}) if tile else b""
                db.execute("INSERT INTO tiles VALUES(?,?,?,?)", (z, x, y, gzip.compress(data, 9, mtime=0)))
                count += 1
    db.commit()
    db.execute("VACUUM")
    print(count, "tiles,", out.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
