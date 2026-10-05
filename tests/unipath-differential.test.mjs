// The hand-ported boolean, offset and stroke operations of geom/unipath.js
// against the original's own code (geom/unipath-core.js, extracted verbatim),
// on many random paths. Both must give the same outlines. This test goes with
// unipath-core.js when that file is dropped.
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Unipath, fromPaperJSON, toPaperJSON} from '../src/js/geom/unipath.js';
import {OriginalUnipath, originalFromPaperJSON, originalToPaperJSON} from '../src/js/geom/unipath-core.js';

// A small seeded generator, so a failure can be reproduced.
function random(seed) {
  let s = seed >>> 0;
  return () => {
    s = (s + 0x6D2B79F5) >>> 0;
    let t = Math.imul(s ^ s >>> 15, 1 | s);
    t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t;
    return ((t ^ t >>> 14) >>> 0) / 4294967296;
  };
}

// A random path as paper JSON: a closed blob (straight or curved), an open
// stroke, or sometimes a polygon with a hole.
function randomJSON(rnd, kind) {
  const ring = (cx, cy, r, n, curvy) => Array.from({length: n}, (_, i) => {
    const a = i / n * Math.PI * 2 + rnd() * .3, d = r * (.4 + rnd() * .6), k = curvy ? d * (rnd() - .5) : 0;
    return [[cx + Math.cos(a) * d, cy + Math.sin(a) * d], [-Math.sin(a) * k, Math.cos(a) * k], [Math.sin(a) * k, -Math.cos(a) * k]];
  });
  const cx = rnd() * 20, cy = rnd() * 20, curvy = rnd() < .5;
  if (kind === 'open') {
    const n = 2 + Math.floor(rnd() * 6);
    return ['Path', {applyMatrix: true, segments: Array.from({length: n}, (_, i) => {
      const k = curvy ? 3 : 0;
      return [[i * 6 + rnd() * 4, cy + (rnd() - .5) * 20], [-(rnd() * k), rnd() * k], [rnd() * k, -(rnd() * k)]];
    })}];
  }
  const outer = ['Path', {applyMatrix: true, closed: true, segments: ring(cx, cy, 8 + rnd() * 8, 3 + Math.floor(rnd() * 6), curvy)}];
  if (kind === 'holed') {
    return ['CompoundPath', {applyMatrix: true, children: [outer, ['Path', {applyMatrix: true, closed: true, segments: ring(cx, cy, 3, 4, false)}]]}];
  }
  return outer;
}

const both = json => [fromPaperJSON(json), originalFromPaperJSON(json)];
const shape = (mine, theirs) => ({mine: toPaperJSON(mine, 5), theirs: originalToPaperJSON(theirs)});

// Runs `fn` on both versions of random paths and checks that they agree.
function agree(name, seed, count, kinds, fn) {
  test(name, () => {
    const rnd = random(seed);
    let failures = 0, results = 0;
    for (let i = 0; i < count; i++) {
      const a = both(randomJSON(rnd, kinds[0])), b = both(randomJSON(rnd, kinds[1] ?? kinds[0]));
      let mine, theirs, error;
      try {
        mine = fn(Unipath, a[0], b[0], rnd);
      } catch (e) { mine = e; }
      try {
        theirs = fn(OriginalUnipath, a[1], b[1], rnd);
      } catch (e) { theirs = e; }
      error = mine instanceof Error || theirs instanceof Error;
      if (error) {
        assert.equal(mine instanceof Error, theirs instanceof Error, `case ${i}: ${mine} vs ${theirs}`);
        continue;
      }
      const {mine: m, theirs: t} = shape(mine, theirs);
      mine.isEmpty() || results++;
      if (JSON.stringify(m) !== JSON.stringify(t)) {
        failures++;
        assert.deepEqual(m, t, `case ${i} (seed ${seed}) differs`);
      }
    }
    assert.equal(failures, 0);
    assert.ok(results > count / 3, `only ${results} of ${count} cases made a shape`);
  });
}

// The same random draw on both sides: derived from `rnd` before the calls.
const roundCase = (rnd) => ({distance: .5 + rnd() * 3, join: ['miter', 'round', 'bevel'][Math.floor(rnd() * 3)], cap: ['butt', 'round', 'square'][Math.floor(rnd() * 3)]});

function withDraw(fn) {
  // `fn` gets the same options on both sides by replaying the generator.
  let last;
  return (lib, a, b, rnd) => {
    if (lib === Unipath) last = roundCase(rnd);
    return fn(lib, a, b, last);
  };
}

agree('unite agrees with the original on closed blobs', 1, 120, ['closed'], (_, a, b) => a.unite(b));
agree('subtract agrees with the original on closed blobs', 2, 120, ['closed'], (_, a, b) => a.subtract(b));
agree('subtract agrees with the original on holed shapes', 3, 80, ['holed', 'closed'], (_, a, b) => a.subtract(b));
agree('unite agrees with the original on holed shapes', 4, 80, ['closed', 'holed'], (_, a, b) => a.unite(b));
agree('untraced subtract agrees on strokes cut by blobs', 5, 120, ['open', 'closed'], (_, a, b) => a.subtract(b, {trace: false}));
agree('crossings agree', 6, 120, ['open', 'closed'], (lib, a, b) => {
  const hits = a.getIntersections(b).map(x => [x.crossing, x.touching, x.overlap, x.pathOffset]);
  return lib.fromPoints(hits.map(h => ({x: Number(h[0]) + Number(h[1]) * 2 + Number(h[2]) * 4, y: h[3]})));
});
agree('offset agrees on closed blobs', 7, 120, ['closed'], withDraw((_, a, b, o) => a.offset(o.distance, {join: o.join})));
agree('inset agrees on closed blobs', 8, 120, ['closed'], withDraw((_, a, b, o) => a.offset(-o.distance, {join: o.join})));
agree('offset agrees on open strokes', 9, 120, ['open'], withDraw((_, a, b, o) => a.offset(o.distance, {join: o.join})));
agree('expandStroke agrees on open strokes', 10, 120, ['open'], withDraw((_, a, b, o) => a.expandStroke(o.distance, {join: o.join, cap: o.cap})));
agree('expandStroke agrees on closed blobs', 11, 80, ['closed'], withDraw((_, a, b, o) => a.expandStroke(o.distance, {join: o.join, cap: o.cap})));

test('rounded rectangles and capsule erasers agree', () => {
  const rnd = random(12);
  for (let i = 0; i < 60; i++) {
    const rect = {x: rnd() * 20, y: rnd() * 20, width: 1 + rnd() * 20, height: 1 + rnd() * 20}, radius = rnd() * 8;
    const mine = Unipath.rectangle(rect, radius), theirs = OriginalUnipath.rectangle(rect, radius);
    // The original draws each rounded corner as two arcs (with empty edges
    // between), this as one cubic: the same circle to a part in 10^4.
    assert.ok(Math.abs(mine.area - theirs.area) < 1e-4 * theirs.area, `area ${mine.area} vs ${theirs.area}`);
    for (const key of ['x', 'y', 'width', 'height']) assert.ok(Math.abs(mine.bounds[key] - theirs.bounds[key]) < 1e-3, key);
    const a = {x: rnd() * 20, y: rnd() * 20}, b = {x: rnd() * 20, y: rnd() * 20}, r = .5 + rnd() * 5;
    const mineCap = Unipath.line(a, b).expandStroke(r, {cap: 'round'}), theirsCap = OriginalUnipath.line(a, b).expandStroke(r, {cap: 'round'});
    assert.ok(Math.abs(mineCap.area - theirsCap.area) < 1e-6);
  }
});
