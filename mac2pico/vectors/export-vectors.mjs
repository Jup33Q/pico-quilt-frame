// export-vectors.mjs — golden vectors export for the M1 Kotlin port.
//
// Single source of truth: the M0 JS core (m0-web-demo quilt.js / parallax.js).
// This script calls the REAL JS functions and records input → expected output
// into vectors.json; the Kotlin unit tests replay them bit-for-bit (with the
// documented tolerances) to prove the Kotlin port is 1:1 with M0.1 semantics.
//
// Run:  node export-vectors.mjs          (from mac2pico/vectors/)
// Output: vectors.json next to this script.

import { writeFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";

const here = path.dirname(fileURLToPath(import.meta.url));
const repoRoot = path.resolve(here, "../..");
const jsDir = path.join(repoRoot, "m0-web-demo/quilt_frame/priv/static/assets/js");
const testFile = path.join(repoRoot, "m0-web-demo/quilt_frame/test/js/core.test.mjs");

const { parseQuiltFilename, validateQuilt, cellRect, clamp, aspectWarning } = await import(
  path.join(jsDir, "quilt.js")
);
const {
  nMax,
  viewNumberToRaster,
  rasterCellViewNumber,
  centerViewNumber,
  poseToViewNumber,
  rollFromPose,
  blendAt,
  nearestAt,
  sampleAt,
  crosshairAt,
} = await import(path.join(jsDir, "parallax.js"));

const NO = { x: false, y: false };
const FX = { x: true, y: false };
const FY = { x: false, y: true };
const BOTH = { x: true, y: true };
const FLIP_SETS = [
  ["NO", NO],
  ["FX", FX],
  ["FY", FY],
  ["BOTH", BOTH],
];
const GRIDS = [
  [7, 8],
  [5, 6],
  [3, 2],
  [1, 1],
];

// ── meta: assertion budget from the JS test suite ───────────────────────────
// Run the real JS suite and parse the total; the quilt.js section of the test
// file contains no loops, so its assertion count can be computed statically.
const jsOut = execFileSync(process.execPath, [testFile], {
  cwd: path.dirname(testFile),
  encoding: "utf8",
});
const m = jsOut.match(/(\d+) passed, (\d+) failed/);
if (!m) throw new Error(`could not parse JS test output:\n${jsOut}`);
const jsTotalPassed = Number(m[1]);
if (Number(m[2]) !== 0) throw new Error("JS core test has failures; refusing to export vectors");

const testSrc = readFileSync(testFile, "utf8");
const quiltStart = testSrc.indexOf("// ── quilt.js");
const parallaxStart = testSrc.indexOf("// ── parallax.js");
if (quiltStart < 0 || parallaxStart < 0 || parallaxStart <= quiltStart) {
  throw new Error("could not locate quilt/parallax section markers in core.test.mjs");
}
const quiltSection = testSrc.slice(quiltStart, parallaxStart);
const countCalls = (src) => (src.match(/\b(eq|ok|near)\(/g) || []).length;
const jsQuiltAssertions = countCalls(quiltSection);
const jsParallaxAssertions = jsTotalPassed - jsQuiltAssertions;

const doc = {
  meta: {
    source: "m0-web-demo quilt.js + parallax.js (M0.1 semantics) — read-only truth source",
    exportedAt: new Date().toISOString(),
    exporter: "mac2pico/vectors/export-vectors.mjs",
    jsTotalPassed,
    jsQuiltAssertions,
    jsParallaxAssertions,
    note: "Kotlin replay must assert at least jsParallaxAssertions checks (M1.0 acceptance).",
  },
  grids: GRIDS.map(([cols, rows]) => ({ cols, rows, nMax: nMax(cols, rows) })),
  flips: Object.fromEntries(FLIP_SETS.map(([name, f]) => [name, f])),

  quilt: {
    clamp: [
      { v: 5, lo: 0, hi: 10 },
      { v: -3, lo: 0, hi: 10 },
      { v: 42, lo: 0, hi: 10 },
      { v: 0, lo: 0, hi: 0 },
      { v: 2.5, lo: 2.5, hi: 10 },
      // NaN pass-through is covered by the Kotlin mirror test (JSON has no NaN).
    ].map((c) => ({ ...c, expected: clamp(c.v, c.lo, c.hi) })),
    parseQuiltFilename: [
      "style-contract_qs7x8a0.56.jpg",
      "FOO_QS3X4A1.5.PNG",
      "到末帧之间-s221918974_qs7x8a0.56.jpg",
      "single-continuous-shot-same-s1057302219_qs7x8a0.56.jpg",
      "no-suffix.jpg",
      "_qs7x8.jpg",
      "_qs0x8a0.56.jpg",
      "_qs7x8a0.jpg",
      "_qs7x8a.56.jpg",
      "  style-contract_qs7x8a0.56.jpg  ",
      "path/ignored_dir_qs7x8a0.56.jpeg",
      "_qs7x8a0.56",
      "_qs7x8a3.jpg",
      "_qs7x8a0.56.tar.gz",
    ].map((name) => ({ name, expected: parseQuiltFilename(name) })),
    validateQuilt: [
      [4032, 8192, 7, 8],
      [6720, 13656, 7, 8],
      [4030, 8190, 7, 8],
      [4032, 8191, 7, 8],
      [100, 100, 7, 8],
      [576, 1024, 1, 1],
      [10, 10, 3, 2],
      [11, 10, 3, 2],
    ].map(([width, height, cols, rows]) => ({
      width,
      height,
      cols,
      rows,
      expected: validateQuilt(width, height, cols, rows),
    })),
    cellRect: [
      { col: 2, row: 3, tileWidth: 576, tileHeight: 1024 },
      { col: 0, row: 0, tileWidth: 960, tileHeight: 1707 },
      { col: 6, row: 7, tileWidth: 576, tileHeight: 1024 },
    ].map((c) => ({ ...c, expected: cellRect(c.col, c.row, c.tileWidth, c.tileHeight) })),
    aspectWarning: [
      { filenameAspect: 0.56, tileWidth: 576, tileHeight: 1024 },
      { filenameAspect: 0.56, tileWidth: 960, tileHeight: 1707 },
      { filenameAspect: 0.56, tileWidth: 576, tileHeight: 768 },
      { filenameAspect: 1.5, tileWidth: 960, tileHeight: 640 },
      { filenameAspect: 0, tileWidth: 576, tileHeight: 1024 },
      { filenameAspect: 0.56, tileWidth: 0, tileHeight: 1024 },
    ].map((c) => ({ ...c, expected: aspectWarning(c.filenameAspect, c.tileWidth, c.tileHeight) })),
  },

  parallax: {
    nMax: GRIDS.map(([cols, rows]) => ({ cols, rows, expected: nMax(cols, rows) })),

    centerViewNumber: [
      [7, 8],
      [7, 7],
      [5, 6],
      [3, 2],
      [1, 1],
    ].map(([cols, rows]) => ({ cols, rows, expected: centerViewNumber(cols, rows) })),

    // viewNumberToRaster: every n of every grid under every flip, plus
    // out-of-range and fractional inputs (round-then-clamp semantics).
    viewNumberToRaster: [
      ...GRIDS.flatMap(([cols, rows]) =>
        FLIP_SETS.flatMap(([flipsName, flips]) =>
          Array.from({ length: cols * rows }, (_, n) => ({
            n,
            cols,
            rows,
            flips: flipsName,
            expected: viewNumberToRaster(n, cols, rows, flips),
          }))
        )
      ),
      // edge inputs on 7x8 (round-then-clamp; JS Math.round ties → +∞)
      ...[
        [-3, "NO"],
        [99, "NO"],
        [27.5, "NO"],
        [27.4, "NO"],
        [27.6, "NO"],
        [-0.4, "NO"],
        [-0.6, "NO"],
        [0.5, "NO"],
        [55.4, "NO"],
        [55.5, "NO"],
        [0, "BOTH"],
        [55, "BOTH"],
        [27.5, "FX"],
        [27.5, "FY"],
      ].map(([n, flipsName]) => ({
        n,
        cols: 7,
        rows: 8,
        flips: flipsName,
        expected: viewNumberToRaster(n, 7, 8, FLIP_SETS.find(([x]) => x === flipsName)[1]),
      })),
    ],

    // rasterCellViewNumber: corners + variants per flip set (full grids are
    // covered by the roundtrip section below).
    rasterCellViewNumber: [
      ...FLIP_SETS.flatMap(([flipsName, flips]) => {
        const C = 7, R = 8;
        const cases = [];
        for (let rc = 0; rc < C; rc++) {
          for (let rr = 0; rr < R; rr++) {
            cases.push({ rc, rr, cols: C, rows: R, flips: flipsName });
          }
        }
        return cases.map((c) => ({ ...c, expected: rasterCellViewNumber(c.rc, c.rr, C, R, flips) }));
      }),
      // dynamic grids, canonical corners
      { rc: 0, rr: 5, cols: 5, rows: 6, flips: "NO" },
      { rc: 4, rr: 0, cols: 5, rows: 6, flips: "NO" },
      { rc: 0, rr: 0, cols: 1, rows: 1, flips: "NO" },
    ].map((c) => {
      const flips = FLIP_SETS.find(([x]) => x === c.flips)[1];
      return { ...c, expected: rasterCellViewNumber(c.rc, c.rr, c.cols, c.rows, flips) };
    }),

    // round-trip spec: viewNumberToRaster then rasterCellViewNumber recovers n.
    // The Kotlin test replays the full 4-flip × every-grid sweep.
    roundtrip: FLIP_SETS.flatMap(([flipsName, flips]) =>
      GRIDS.flatMap(([cols, rows]) =>
        Array.from({ length: cols * rows }, (_, n) => {
          const { rc, rr } = viewNumberToRaster(n, cols, rows, flips);
          return { n, cols, rows, flips: flipsName, rc, rr };
        })
      )
    ),

    // poseToViewNumber: explicit cases (mirroring the JS test) + a sweep.
    poseToViewNumber: [
      ...[
        { dxRight: 0, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 },
        { dxRight: 500, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 },
        { dxRight: -500, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 },
        { dxRight: 500, canvasWidth: 1000, strength: 0, cols: 7, rows: 8 },
        { dxRight: 250, canvasWidth: 1000, strength: 2, cols: 7, rows: 8 },
        { dxRight: 5000, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 },
        { dxRight: -5000, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 },
        { dxRight: 500, canvasWidth: 1000, strength: 1, cols: 5, rows: 6 },
        { dxRight: -500, canvasWidth: 1000, strength: 1, cols: 5, rows: 6 },
        { dxRight: 0, canvasWidth: 0, strength: 1, cols: 7, rows: 8 }, // Math.max(1, canvasWidth)
        { dxRight: 10, canvasWidth: 1, strength: 1, cols: 7, rows: 8 },
        { dxRight: 3, canvasWidth: 100, strength: 0.5, cols: 3, rows: 2 },
        { dxRight: -3, canvasWidth: 100, strength: 0.5, cols: 3, rows: 2 },
      ].map((o) => ({ input: o, expected: poseToViewNumber(o) })),
      // sweep: 7x8, canvasWidth 1000, strength 1, dx −600..600 step 25
      ...Array.from({ length: 49 }, (_, k) => {
        const dx = -600 + k * 25;
        const o = { dxRight: dx, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 };
        return { input: o, expected: poseToViewNumber(o) };
      }),
      // vertical-input invariance pairs: adding dyUp/canvasHeight changes nothing
      ...[123, -456, 0, 500, -500].map((dx) => ({
        input: { dxRight: dx, canvasWidth: 1000, strength: 1, cols: 7, rows: 8, dyUp: 999, canvasHeight: 800 },
        expected: poseToViewNumber({ dxRight: dx, canvasWidth: 1000, strength: 1, cols: 7, rows: 8 }),
      })),
    ],

    // rollFromPose: explicit cases + sweep.
    rollFromPose: [
      ...[
        { dyUp: 0, canvasHeight: 600, maxRollDeg: 3 },
        { dyUp: 300, canvasHeight: 600, maxRollDeg: 3 },
        { dyUp: -300, canvasHeight: 600, maxRollDeg: 3 },
        { dyUp: 9999, canvasHeight: 600, maxRollDeg: 3 },
        { dyUp: -9999, canvasHeight: 600, maxRollDeg: 3 },
        { dyUp: 150, canvasHeight: 600, maxRollDeg: 4 },
        { dyUp: 150, canvasHeight: 600, maxRollDeg: 2 },
        { dyUp: 150, canvasHeight: 0, maxRollDeg: 3 }, // Math.max(1, canvasHeight/2)
        { dyUp: -1, canvasHeight: 0, maxRollDeg: 3 },
        { dyUp: 75, canvasHeight: 1000, maxRollDeg: 3 },
      ].map((o) => ({ input: o, expected: rollFromPose(o) })),
      ...Array.from({ length: 17 }, (_, k) => {
        const dy = -400 + k * 50;
        const o = { dyUp: dy, canvasHeight: 600, maxRollDeg: 3 };
        return { input: o, expected: rollFromPose(o) };
      }),
    ],

    // blendAt: explicit cases across grids/flips/edges.
    blendAt: [
      ...[
        [0, 7, 8, "NO"],
        [0.25, 7, 8, "NO"],
        [1, 7, 8, "NO"],
        [3.25, 7, 8, "NO"],
        [6.999, 7, 8, "NO"],
        [7, 7, 8, "NO"],
        [27.5, 7, 8, "NO"],
        [28, 7, 8, "NO"],
        [54.5, 7, 8, "NO"],
        [55, 7, 8, "NO"],
        [-1, 7, 8, "NO"],
        [99, 7, 8, "NO"],
        [0, 7, 8, "BOTH"],
        [27.5, 7, 8, "BOTH"],
        [55, 7, 8, "FX"],
        [27.5, 7, 8, "FY"],
        [0, 5, 6, "NO"],
        [2.5, 5, 6, "NO"],
        [29, 5, 6, "NO"],
        [30, 5, 6, "NO"],
        [0, 1, 1, "NO"],
        [0.5, 1, 1, "NO"],
        [-1, 1, 1, "NO"],
        [5, 1, 1, "NO"],
      ].map(([n, cols, rows, flipsName]) => {
        const flips = FLIP_SETS.find(([x]) => x === flipsName)[1];
        return { n, cols, rows, flips: flipsName, expected: blendAt(n, cols, rows, flips) };
      }),
    ],

    // weight-sum invariant scan (same loop as the JS test: n += 0.37).
    weightSumScan: (() => {
      const ns = [];
      for (let n = 0; n <= 55; n += 0.37) ns.push(n);
      return { cols: 7, rows: 8, flips: "NO", ns };
    })(),

    // dominant invariant scan (same loop as the JS test: n += 0.53).
    dominantScan: (() => {
      const ns = [];
      for (let n = 0; n <= 55; n += 0.53) ns.push(n);
      return { cols: 7, rows: 8, flips: "NO", ns };
    })(),

    // nearestAt: explicit cases + dynamic grids.
    nearestAt: [
      ...[
        [0, 7, 8, "NO"],
        [0.4, 7, 8, "NO"],
        [0.5, 7, 8, "NO"], // tie → +∞ → 1
        [0.6, 7, 8, "NO"],
        [27.4, 7, 8, "NO"],
        [27.6, 7, 8, "NO"],
        [54.8, 7, 8, "NO"],
        [-5, 7, 8, "NO"],
        [99, 7, 8, "NO"],
        [0, 7, 8, "BOTH"],
        [55, 7, 8, "BOTH"],
        [3, 5, 6, "NO"],
        [29.4, 5, 6, "NO"],
        [0, 1, 1, "NO"],
        [0.5, 1, 1, "NO"],
        [2, 1, 1, "NO"],
      ].map(([n, cols, rows, flipsName]) => {
        const flips = FLIP_SETS.find(([x]) => x === flipsName)[1];
        return { n, cols, rows, flips: flipsName, expected: nearestAt(n, cols, rows, flips) };
      }),
    ],

    // sampleAt: both modes.
    sampleAt: [
      ...[
        [27.5, 7, 8, "NO", "bilinear"],
        [27.5, 7, 8, "NO", "nearest"],
        [0, 7, 8, "NO", "nearest"],
        [55, 7, 8, "BOTH", "bilinear"],
        [27.5, 7, 8, "FX", "nearest"],
        [3, 5, 6, "NO", "bilinear"],
        [0, 1, 1, "NO", "nearest"],
        [1.2, 7, 8, "NO", "bogus-mode"], // falls through to blend like JS
      ].map(([n, cols, rows, flipsName, mode]) => {
        const flips = FLIP_SETS.find(([x]) => x === flipsName)[1];
        return { n, cols, rows, flips: flipsName, mode, expected: sampleAt(n, cols, rows, flips, mode) };
      }),
    ],

    // crosshairAt: explicit cases.
    crosshairAt: [
      ...[
        [0, 7, 8, "NO"],
        [55, 7, 8, "NO"],
        [27.5, 7, 8, "NO"],
        [3.25, 7, 8, "NO"],
        [0, 7, 8, "BOTH"],
        [27.5, 7, 8, "BOTH"],
        [0, 5, 6, "FX"],
        [0, 1, 1, "NO"],
      ].map(([n, cols, rows, flipsName]) => {
        const flips = FLIP_SETS.find(([x]) => x === flipsName)[1];
        return { n, cols, rows, flips: flipsName, expected: crosshairAt(n, cols, rows, flips) };
      }),
    ],
  },
};

// sanity: every `expected` must be the real JS output (guards copy/paste bugs)
const assertEq = (a, b, where) => {
  const as = JSON.stringify(a);
  const bs = JSON.stringify(b);
  if (as !== bs) throw new Error(`export sanity failure at ${where}: ${as} != ${bs}`);
};
assertEq(doc.meta.jsParallaxAssertions, jsTotalPassed - countCalls(quiltSection), "meta");

const outPath = path.join(here, "vectors.json");
writeFileSync(outPath, JSON.stringify(doc, null, 2) + "\n");
console.log(`wrote ${outPath}`);
console.log(`  jsTotalPassed=${jsTotalPassed} jsQuilt=${jsQuiltAssertions} jsParallax=${jsParallaxAssertions}`);
console.log(
  `  roundtrip=${doc.parallax.roundtrip.length} v2r=${doc.parallax.viewNumberToRaster.length} pose=${doc.parallax.poseToViewNumber.length}`
);
