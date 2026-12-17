#!/usr/bin/env python3
"""Detect per-quilt view-order variant against the drift-viewer forward order.

User decision (2026-12-16): the quilt stitch order is standardised by the
drift-viewer tool's FORWARD-order result (= source-frame numbering 0..55 in
~/Desktop/images/NN); some images were stitched with reverse order enabled.

Method (same family as RESEARCH.md §3.1 template matching): every quilt grid
cell is matched against every source frame (grayscale + gradient cosine on a
24x24 downscale); the cell→frame permutation of the best assignment is then
tested against four candidate mappings:

  H1 canonical      k = (R-1-rr)*C + rc        (M0.1 bottom-first row-major)
  H2 top-first      k = rr*C + rc
  H3 canonical+colF k = (R-1-rr)*C + (C-1-rc)  (= flipX variant)
  H4 180deg         k = rr*C + (C-1-rc)        (= flipX+flipY / reversed stitch)

Output: mac2pico/quilt-variants.json  {name: canonical|topfirst|colflip|reversed180}
where the value names the APP flips needed so playback n follows frame n:
  canonical→none, topfirst→flipY, colflip→flipX, reversed180→flipX+flipY.

Usage: python3 detect-variant.py [images-root] [out-json]
"""
import json
import os
import re
import sys

import numpy as np
from PIL import Image

IMAGES = os.path.expanduser(sys.argv[1] if len(sys.argv) > 1 else "~/Desktop/images")
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(
    os.path.dirname(os.path.abspath(__file__)), "..", "quilt-variants.json")

COLS, ROWS = 7, 8
DOWNSCALE = (24, 24)


def feats(img):
    """Grayscale cosine feature + gradient-magnitude feature, 24x24, normalised."""
    g = np.asarray(img.convert("L").resize(DOWNSCALE, Image.BILINEAR), dtype=np.float64)
    gray = g - g.mean()
    gn = np.linalg.norm(gray)
    gray = gray / gn if gn > 1e-9 else gray
    gy, gx = np.gradient(g)
    mag = np.hypot(gx, gy)
    mag = mag - mag.mean()
    mn = np.linalg.norm(mag)
    mag = mag / mn if mn > 1e-9 else mag
    return gray, mag


def sim(a, b):
    return 0.5 * (float((a[0] * b[0]).sum()) + float((a[1] * b[1]).sum()))


def quilt_cells(path):
    im = Image.open(path)
    W, H = im.size
    assert W % COLS == 0 and H % ROWS == 0, f"{path}: not divisible"
    tw, th = W // COLS, H // ROWS
    # cells[rr][rc] top-origin raster crops
    return [[im.crop((rc * tw, rr * th, (rc + 1) * tw, (rr + 1) * th)) for rc in range(COLS)]
            for rr in range(ROWS)]


def frame_feats(dirpath):
    paths = [
        os.path.join(dirpath, name) for name in sorted(os.listdir(dirpath))
        if name.lower().endswith(".png") and name.split("_", 1)[0].isdigit()
    ]
    return frame_feats_from_paths(paths)


def frame_feats_from_paths(paths):
    entries = sorted((int(os.path.basename(p).split("_", 1)[0]), p) for p in paths)
    return [feats(Image.open(p)) for _, p in entries]


def classify(cells, ffr):
    """cell→frame best-match matrix, then hypothesis scores."""
    n = len(ffr)
    assert n == COLS * ROWS, f"frame count {n} != {COLS * ROWS}"
    best = {}
    for rr in range(ROWS):
        for rc in range(COLS):
            f = feats(cells[rr][rc])
            sims = [sim(f, g) for g in ffr]
            k = int(np.argmax(sims))
            best[(rr, rc)] = (k, sims[k], sorted(sims)[-2])
    scores = {}
    for hname, mk in (
        ("canonical", lambda rr, rc: (ROWS - 1 - rr) * COLS + rc),
        ("topfirst", lambda rr, rc: rr * COLS + rc),
        ("colflip", lambda rr, rc: (ROWS - 1 - rr) * COLS + (COLS - 1 - rc)),
        ("reversed180", lambda rr, rc: rr * COLS + (COLS - 1 - rc)),
    ):
        # score = mean similarity of cells whose best frame equals hypothesis k,
        # minus a penalty per cell the hypothesis fails to explain exactly
        ks = [mk(rr, rc) for rr in range(ROWS) for rc in range(COLS)]
        if sorted(ks) != list(range(n)):
            scores[hname] = -2.0
            continue
        mean_sim = float(np.mean([best[(rr, rc)][1] for rr in range(ROWS) for rc in range(COLS)
                                  if best[(rr, rc)][0] == mk(rr, rc)] or [0.0]))
        exact = sum(1 for rr in range(ROWS) for rc in range(COLS)
                    if best[(rr, rc)][0] == mk(rr, rc))
        scores[hname] = mean_sim - 0.01 * (n - exact)  # penalty per mismatched cell
    order = sorted(scores.items(), key=lambda kv: -kv[1])
    return order, best


def main():
    quilts = []
    for root, _dirs, files in os.walk(IMAGES):
        for f in files:
            if "_qs" in f.lower() and f.lower().endswith((".jpg", ".jpeg", ".png")):
                quilts.append(os.path.join(root, f))
    quilts.sort()
    dirs = {}
    for d in sorted(os.listdir(IMAGES)):
        p = os.path.join(IMAGES, d)
        if os.path.isdir(p):
            frames = [
                os.path.join(p, name) for name in sorted(os.listdir(p))
                if name.lower().endswith(".png") and name.split("_", 1)[0].isdigit()
            ]
            if len(frames) == COLS * ROWS:
                dirs[d] = frames

    out = {}
    for q in quilts:
        name = os.path.basename(q)
        # Content-based dir selection: the true source dir yields a hypothesis
        # that explains all 56 cells exactly (frames are pixel-equal to tiles);
        # name-based matching is ambiguous (prompts repeat across seeds).
        cells = quilt_cells(q)
        best_dir, best_win, best_score, best_exact, best_margin = None, None, -2.0, 0, 0.0
        for d, fframes in dirs.items():
            ffr = frame_feats_from_paths(fframes)
            order, best = classify(cells, ffr)
            win, win_s = order[0]
            run_s = order[1][1]
            exact = sum(1 for v in best.values() if v[1] > 0.99)
            if win_s > best_score:
                best_dir, best_win, best_score = d, win, win_s
                best_exact, best_margin = exact, win_s - run_s
        if best_dir is None:
            print(f"[skip] {name}: no 56-frame source dir")
            continue
        out[name] = best_win
        print(f"[ok] {name}: dir={best_dir} winner={best_win} "
              f"score={best_score:.4f} margin={best_margin:.4f} exact={best_exact}/56")
        if best_exact < 56 or best_margin < 0.05:
            print(f"  WARNING: weak match for {name} — inspect manually")

    with open(OUT, "w") as fh:
        json.dump(out, fh, ensure_ascii=False, indent=2, sort_keys=True)
    print(f"wrote {os.path.normpath(OUT)}")


if __name__ == "__main__":
    main()
