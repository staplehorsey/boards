// Unipath: the immutable vector path library the original bundles in place of
// paper.js (its `kUm` export: Unipath, PointValue, PathLocationValue,
// toPaperJSON; main.js:188472-191030 and 425961-427174). Ported here is the
// part connectors use: building paths from points, smoothing, rounding
// corners, lengths, locations at offsets, nearest locations, intersections,
// containment, slicing, bounds and SVG path data. The arithmetic follows the
// original step for step so that paths come out with the same numbers.
//
// A path is a list of contours; a contour holds its segments as a flat
// Float64Array of [x, y, handleIn.x, handleIn.y, handleOut.x, handleOut.y]
// per segment, and whether it is closed.

// ---------------------------------------------------------------------------
// Points and locations

export class Point {
  constructor(x = 0, y = 0) {
    this.x = finite(x, 'x');
    this.y = finite(y, 'y');
    Object.freeze(this);
  }
  add(p) { return new Point(this.x + p.x, this.y + p.y); }
  subtract(p) { return new Point(this.x - p.x, this.y - p.y); }
  multiply(n) { return new Point(this.x * n, this.y * n); }
  divide(n) { return new Point(this.x / n, this.y / n); }
  normalize(length = 1) {
    const l = this.length;
    return l === 0 ? new Point() : this.multiply(length / l);
  }
  rotate(degrees) {
    const r = degrees * Math.PI / 180, c = Math.cos(r), s = Math.sin(r);
    return new Point(this.x * c - this.y * s, this.x * s + this.y * c);
  }
  get angle() { return Math.atan2(this.y, this.x) * 180 / Math.PI; }
  get length() { return Math.hypot(this.x, this.y); }
  getDistance(p) { return Math.hypot(this.x - p.x, this.y - p.y); }
  equals(p) { return this.x === p.x && this.y === p.y; }
}

function finite(n, what) {
  if (!Number.isFinite(n)) throw new TypeError(`${what} must be finite`);
  return n;
}

export class Location {
  constructor(o) {
    this.subpathIndex = o.subpathIndex;
    this.curveIndex = o.curveIndex;
    this.time = o.time;
    this.point = new Point(o.point.x, o.point.y);
    this.curveOffset = o.curveOffset;
    this.contourOffset = o.contourOffset;
    this.pathOffset = o.pathOffset;
    this.distance = o.distance ?? 0;
    this.overlap = o.overlap ?? false;
    this.crossing = o.crossing ?? false;
    this.touching = o.touching ?? false;
    if (o.intersection) this.intersection = o.intersection;
    Object.freeze(this);
  }
}

export class Segment {
  constructor(point, handleIn = {x: 0, y: 0}, handleOut = {x: 0, y: 0}) {
    this.point = new Point(point.x, point.y);
    this.handleIn = new Point(handleIn.x, handleIn.y);
    this.handleOut = new Point(handleOut.x, handleOut.y);
    Object.freeze(this);
  }
}

const ZERO = new Point();

// ---------------------------------------------------------------------------
// Cubic curves, as [x0, y0, cx1, cy1, cx2, cy2, x1, y1]. Original: bv, Llb,
// Plb, Rlb, Ulb and their helpers.

function pointAtTime(v, t) {
  const u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
  return new Point(a * v[0] + b * v[2] + c * v[4] + d * v[6], a * v[1] + b * v[3] + c * v[5] + d * v[7]);
}

function derivativeAtTime(v, t) {
  const u = 1 - t;
  return new Point(3 * u * u * (v[2] - v[0]) + 6 * u * t * (v[4] - v[2]) + 3 * t * t * (v[6] - v[4]),
                   3 * u * u * (v[3] - v[1]) + 6 * u * t * (v[5] - v[3]) + 3 * t * t * (v[7] - v[5]));
}

const isStraight = v => v[0] === v[2] && v[1] === v[3] && v[4] === v[6] && v[5] === v[7];

function coord(a, b, c, d, t) {
  const u = 1 - t;
  return u * u * u * a + 3 * u * u * t * b + 3 * u * t * t * c + t * t * t * d;
}

function coordDerivative(a, b, c, d, t) {
  const u = 1 - t;
  return 3 * u * u * (b - a) + 6 * u * t * (c - b) + 3 * t * t * (d - c);
}

// Gauss-Legendre abscissas and weights (8 and 16 points).
const GL8_X = [.1834346424956498, .525532409916329, .7966664774136267, .9602898564975363];
const GL8_W = [.362683783378362, .3137066458778873, .2223810344533745, .1012285362903763];
const GL16_X = [.09501250983763744, .2816035507792589, .4580167776572274, .6178762444026438, .755404408355003,
  .8656312023878318, .9445750230732326, .9894009349916499];
const GL16_W = [.1894506104550685, .1826034150449236, .16915651939500254, .14959598881657674, .12462897125553388,
  .09515851168249279, .06225352393864789, .027152459411754096];

function gauss(f, a, b, xs, ws) {
  const m = (a + b) / 2, h = (b - a) / 2;
  let sum = 0;
  for (let i = 0; i < xs.length; i++) {
    const r = h * xs[i];
    sum += ws[i] * (f(m - r) + f(m + r));
  }
  return h * sum;
}

function integrate(f, a, b, depth) {
  const coarse = gauss(f, a, b, GL8_X, GL8_W), fine = gauss(f, a, b, GL16_X, GL16_W);
  const tolerance = Math.max(1e-11, Math.abs(fine) * 1e-10);
  if (depth >= 10 || Math.abs(fine - coarse) <= tolerance) return fine;
  const m = (a + b) / 2;
  return integrate(f, a, m, depth + 1) + integrate(f, m, b, depth + 1);
}

// Time on a straight run whose length goes as 3t² - 2t³.
function straightTime(s) {
  let lo = 0, hi = 1, t = s;
  for (let i = 0; i < 10; i++) {
    const e = t * t * (3 - 2 * t) - s;
    if (Math.abs(e) <= 1e-14) break;
    e < 0 ? lo = t : hi = t;
    const d = 6 * t * (1 - t);
    t = d > 1e-12 ? t - e / d : NaN;
    t = Number.isFinite(t) && t > lo && t < hi ? t : (lo + hi) / 2;
  }
  return t;
}

export function curveLength(v, a = 0, b = 1) {
  if (a === b) return 0;
  if (isStraight(v)) return Math.hypot(v[6] - v[0], v[7] - v[1]) * Math.abs(b * b * (3 - 2 * b) - a * a * (3 - 2 * a));
  return integrate(t => Math.hypot(coordDerivative(v[0], v[2], v[4], v[6], t), coordDerivative(v[1], v[3], v[5], v[7], t)), a, b, 0);
}

function timeAtLength(v, length, total = curveLength(v)) {
  if (length <= 0 || total === 0) return 0;
  if (length >= total) return 1;
  if (isStraight(v)) return straightTime(length / total);
  let lo = 0, hi = 1, t = length / total;
  const tolerance = Math.max(1e-10, total * 1e-10);
  for (let i = 0; i < 16; i++) {
    const e = curveLength(v, 0, t) - length;
    if (Math.abs(e) <= tolerance) break;
    e < 0 ? lo = t : hi = t;
    const d = Math.hypot(coordDerivative(v[0], v[2], v[4], v[6], t), coordDerivative(v[1], v[3], v[5], v[7], t));
    t = d > 1e-12 ? t - e / d : NaN;
    t = Number.isFinite(t) && t > lo && t < hi ? t : (lo + hi) / 2;
  }
  return t;
}

const sqDistance = (x, y, px, py) => { x -= px; y -= py; return x * x + y * y; };

// The time of the point on `v` nearest `p`. Original: Ulb.
function nearestTime(v, p) {
  if (isStraight(v)) {
    const x0 = v[0], y0 = v[1], dx = v[6] - x0, dy = v[7] - y0, l = dx * dx + dy * dy;
    return straightTime(l === 0 ? 0 : Math.max(0, Math.min(1, ((p.x - x0) * dx + (p.y - y0) * dy) / l)));
  }
  const samples = new Float64Array(33);
  for (let i = 0; i <= 32; i++) {
    const t = i / 32;
    samples[i] = sqDistance(coord(v[0], v[2], v[4], v[6], t), coord(v[1], v[3], v[5], v[7], t), p.x, p.y);
  }
  let best = 0, bestD = samples[0] ?? Infinity;
  const refine = t => {
    for (let i = 0; i < 12; i++) {
      let x = coord(v[0], v[2], v[4], v[6], t), y = coord(v[1], v[3], v[5], v[7], t);
      const dx = coordDerivative(v[0], v[2], v[4], v[6], t), dy = coordDerivative(v[1], v[3], v[5], v[7], t);
      const ddx = 6 * ((1 - t) * (v[4] - 2 * v[2] + v[0]) + t * (v[6] - 2 * v[4] + v[2]));
      x -= p.x;
      y -= p.y;
      const d2 = dx * dx + dy * dy + x * ddx + 6 * ((1 - t) * (v[5] - 2 * v[3] + v[1]) + t * (v[7] - 2 * v[5] + v[3])) * y;
      if (Math.abs(d2) < 1e-14) break;
      const next = Math.max(0, Math.min(1, t - (x * dx + y * dy) / d2));
      if (Math.abs(next - t) < 1e-12) { t = next; break; }
      t = next;
    }
    const d = sqDistance(coord(v[0], v[2], v[4], v[6], t), coord(v[1], v[3], v[5], v[7], t), p.x, p.y);
    if (d < bestD) { bestD = d; best = t; }
  };
  refine(0);
  refine(1);
  for (let i = 1; i < 32; i++) {
    const d = samples[i] ?? Infinity;
    if (d <= (samples[i - 1] ?? Infinity) && d <= (samples[i + 1] ?? Infinity)) refine(i / 32);
  }
  return best;
}

// Times in (0, 1) where the derivative of a coordinate (given relative to
// its start) is zero. Original: Wlb.
function extremaTimes(b, c, d) {
  const a2 = 3 * b - 3 * c + d, a1 = 2 * (-(2 * b) + c), a0 = b - 0;
  const inside = t => t > 0 && t < 1;
  if (Math.abs(a2) < 1e-12) return Math.abs(a1) < 1e-12 ? [] : [-a0 / a1].filter(inside);
  let disc = a1 * a1 - 4 * a2 * a0;
  if (disc < 0) return [];
  disc = Math.sqrt(disc);
  return [(-a1 + disc) / (2 * a2), (-a1 - disc) / (2 * a2)].filter(inside);
}

const lerp = (a, b, t) => a + (b - a) * t;

function splitCurve(v, t) {
  const ax = lerp(v[0], v[2], t), ay = lerp(v[1], v[3], t), bx = lerp(v[2], v[4], t), by = lerp(v[3], v[5], t),
    cx = lerp(v[4], v[6], t), cy = lerp(v[5], v[7], t), dx = lerp(ax, bx, t), dy = lerp(ay, by, t),
    ex = lerp(bx, cx, t), ey = lerp(by, cy, t), fx = lerp(dx, ex, t), fy = lerp(dy, ey, t);
  return [[v[0], v[1], ax, ay, dx, dy, fx, fy], [fx, fy, ex, ey, cx, cy, v[6], v[7]]];
}

// The unit tangent at time t. Original: cpb.
function tangentAtTime(v, t) {
  let d = derivativeAtTime(v, t);
  if (d.length === 0) {
    t = t < .5 ? Math.min(1, t + 1e-7) : Math.max(0, t - 1e-7);
    d = derivativeAtTime(v, t);
  }
  if (d.length === 0) d = new Point(v[6] - v[0], v[7] - v[1]);
  return d.normalize();
}

// ---------------------------------------------------------------------------
// Curve-curve intersections. Original: vmb with qmb (subdivision), zmb
// (line-line), nmb (overlaps) and Newton refinement.

const clamp01 = t => Math.max(0, Math.min(1, t));
const snapEnd = t => { t = clamp01(t); return t <= 1e-5 ? 0 : t >= .99999 ? 1 : t; };
const endCount = x => Number(x.t1 === 0 || x.t1 === 1) + Number(x.t2 === 0 || x.t2 === 1);

const at = (v, t) => {
  const u = 1 - t, a = u * u * u, b = 3 * u * u * t, c = 3 * u * t * t, d = t * t * t;
  return {x: a * v[0] + b * v[2] + c * v[4] + d * v[6], y: a * v[1] + b * v[3] + c * v[5] + d * v[7]};
};

const derivative = (v, t) => {
  const u = 1 - t;
  return {x: 3 * u * u * (v[2] - v[0]) + 6 * u * t * (v[4] - v[2]) + 3 * t * t * (v[6] - v[4]),
          y: 3 * u * u * (v[3] - v[1]) + 6 * u * t * (v[5] - v[3]) + 3 * t * t * (v[7] - v[5])};
};

const box = v => ({minX: Math.min(v[0], v[2], v[4], v[6]), minY: Math.min(v[1], v[3], v[5], v[7]),
                   maxX: Math.max(v[0], v[2], v[4], v[6]), maxY: Math.max(v[1], v[3], v[5], v[7])});
const boxSize = b => Math.max(b.maxX - b.minX, b.maxY - b.minY);
const shifted = (v, x, y) => [v[0] - x, v[1] - y, v[2] - x, v[3] - y, v[4] - x, v[5] - y, v[6] - x, v[7] - y];
const reversedValues = v => [v[6], v[7], v[4], v[5], v[2], v[3], v[0], v[1]];
const sameValues = (a, b, e) => a.every((n, i) => Math.abs(n - (b[i] ?? 0)) <= e);

// How far the handles stray from the chord.
function flatness(v) {
  const dx = v[6] - v[0], dy = v[7] - v[1], l = Math.hypot(dx, dy);
  return l === 0
    ? Math.max(Math.hypot(v[2] - v[0], v[3] - v[1]), Math.hypot(v[4] - v[0], v[5] - v[1]))
    : Math.max(Math.abs((v[2] - v[0]) * dy - (v[3] - v[1]) * dx) / l, Math.abs((v[4] - v[0]) * dy - (v[5] - v[1]) * dx) / l);
}

function endMatches(a, b, e) {
  const out = [];
  for (const i of [0, 1]) {
    const p = at(a, i);
    for (const j of [0, 1]) {
      const q = at(b, j);
      if (Math.hypot(p.x - q.x, p.y - q.y) <= e) out.push({t1: i, t2: j, overlap: false});
    }
  }
  return out;
}

const unit = (x, y) => { const l = Math.hypot(x, y); return l > 1e-14 ? {x: x / l, y: y / l} : undefined; };

function direction(v, t) {
  let d = derivative(v, t);
  if ((d = unit(d.x, d.y))) return d;
  const p = at(v, t);
  for (const e of [1e-7, 1e-5, .001, .1]) {
    let s = Math.min(1, t + e);
    if (s !== t && (d = at(v, s), d = unit(d.x - p.x, d.y - p.y))) return d;
    s = Math.max(0, t - e);
    if (s !== t && (d = at(v, s), d = unit(p.x - d.x, p.y - d.y))) return d;
  }
}

function tangentEnds(a, b, e) {
  for (const i of [0, 1]) {
    const p = at(a, i);
    for (const j of [0, 1]) {
      const q = at(b, j);
      if (Math.hypot(p.x - q.x, p.y - q.y) > e) continue;
      const da = direction(a, i), db = direction(b, j);
      if (da && db && Math.abs(da.x * db.y - da.y * db.x) <= 1e-7) return {t1: i, t2: j, overlap: false};
    }
  }
}

function segmentPart(v, from, to) {
  const flip = from > to;
  if (flip) [from, to] = [to, from];
  if (from > 0) v = splitCurve(v, from)[1];
  if (to < 1) v = splitCurve(v, (to - from) / (1 - from))[0];
  return flip ? reversedValues(v) : v;
}

function nearestOnCurve(v, x, y, e) {
  const t = nearestTime(v, {x, y}), p = at(v, t);
  return Math.hypot(p.x - x, p.y - y) <= e ? clamp01(t) : undefined;
}

function addOverlapEnd(out, t1, t2) {
  if (t1 !== undefined && t2 !== undefined
      && !out.some(o => Math.abs(o.t1 - t1) <= 1e-8 || Math.abs(o.t2 - t2) <= 1e-8)) out.push({t1, t2, overlap: true});
}

function overlaps(a, b, e) {
  if (flatness(a) <= e || flatness(b) <= e) return;
  const out = [];
  addOverlapEnd(out, nearestOnCurve(a, b[0], b[1], e), 0);
  addOverlapEnd(out, 0, nearestOnCurve(b, a[0], a[1], e));
  addOverlapEnd(out, nearestOnCurve(a, b[6], b[7], e), 1);
  addOverlapEnd(out, 1, nearestOnCurve(b, a[6], a[7], e));
  if (out.length === 2
      && sameValues(segmentPart(a, out[0]?.t1 ?? 0, out[1]?.t1 ?? 1), segmentPart(b, out[0]?.t2 ?? 0, out[1]?.t2 ?? 1), e * 4)) {
    out.sort((p, q) => p.t1 - q.t1 || p.t2 - q.t2);
    return out;
  }
}

function lineIntersections(ax, ay, bx, by, cx, cy, dx, dy, e) {
  const ux = bx - ax, uy = by - ay, vx = dx - cx, vy = dy - cy, cross = ux * vy - uy * vx, wx = cx - ax, wy = cy - ay;
  const scale = Math.max(1, Math.hypot(ux, uy), Math.hypot(vx, vy)), tolerance = e * scale;
  if (Math.abs(cross) <= tolerance) {
    if (Math.abs(wx * uy - wy * ux) > tolerance) return [];
    const lu = ux * ux + uy * uy, lv = vx * vx + vy * vy;
    if (lu <= e * e && lv <= e * e) return Math.hypot(ax - cx, ay - cy) <= e ? [{t1: 0, t2: 0, overlap: false}] : [];
    if (lu <= e * e) {
      const t = lv === 0 ? 0 : ((ax - cx) * vx + (ay - cy) * vy) / lv;
      return t >= 0 && t <= 1 ? [{t1: 0, t2: t, overlap: false}] : [];
    }
    const s0 = lu === 0 ? 0 : ((cx - ax) * ux + (cy - ay) * uy) / lu, s1 = lu === 0 ? 0 : ((dx - ax) * ux + (dy - ay) * uy) / lu;
    const lo = Math.max(0, Math.min(s0, s1)), hi = Math.min(1, Math.max(s0, s1));
    if (hi < lo - 1e-12) return [];
    const overlap = Math.abs(hi - lo) > 1e-12;
    return (Math.abs(hi - lo) <= 1e-12 ? [lo] : [lo, hi]).map(t => ({
      t1: t, t2: lv === 0 ? 0 : ((ax + t * ux - cx) * vx + (ay + t * uy - cy) * vy) / lv, overlap
    }));
  }
  const s = (wx * vy - wy * vx) / cross, t = (wx * uy - wy * ux) / cross, slack = e / scale;
  return s >= -slack && s <= 1 + slack && t >= -slack && t <= 1 + slack ? [{t1: clamp01(s), t2: clamp01(t), overlap: false}] : [];
}

// The time on `v` (near `t`) of point `p` on its chord: exact for curves whose
// handles lie along the chord. Original: Amb.
function chordTime(v, p, t) {
  const dx = v[6] - v[0], dy = v[7] - v[1], l = dx * dx + dy * dy;
  if (l === 0) return nearestTime(v, p);
  const k = [0, ((v[2] - v[0]) * dx + (v[3] - v[1]) * dy) / l, ((v[4] - v[0]) * dx + (v[5] - v[1]) * dy) / l, 1];
  if ((k[1] ?? 0) < 0 || (k[2] ?? 0) < (k[1] ?? 0) || (k[2] ?? 0) > 1) return nearestTime(v, p);
  const s = Math.max(0, Math.min(1, t));
  if (s === 0 || s === 1) return s;
  let lo = 0, hi = 1;
  for (let i = 0; i < 48; i++) {
    const m = (lo + hi) / 2, u = 1 - m, x = 3 * u * u * m * (k[1] ?? 0) + 3 * u * m * m * (k[2] ?? 0) + m * m * m;
    if (Math.abs(x - s) <= 1e-15) return m;
    x < s ? lo = m : hi = m;
  }
  return (lo + hi) / 2;
}

function subdivide(a, a0, a1, b, b0, b1, e, depth, out) {
  const ba = box(a), bb = box(b);
  if (ba.maxX < bb.minX - e || ba.minX > bb.maxX + e || ba.maxY < bb.minY - e || ba.minY > bb.maxY + e) return;
  const flatA = flatness(a) <= e, flatB = flatness(b) <= e;
  if ((flatA && flatB) || depth >= 30) {
    const hits = lineIntersections(a[0], a[1], a[6], a[7], b[0], b[1], b[6], b[7], e);
    if (hits.length > 0) {
      for (const h of hits) {
        const p = {x: lerp(a[0], a[6], h.t1), y: lerp(a[1], a[7], h.t1)};
        const ta = chordTime(a, p, h.t1), tb = chordTime(b, p, h.t2);
        out.push({t1: lerp(a0, a1, ta), t2: lerp(b0, b1, tb), overlap: h.overlap && depth === 0});
      }
    } else {
      const p = at(a, .5), q = at(b, .5);
      if (Math.hypot(p.x - q.x, p.y - q.y) <= e * 2) out.push({t1: (a0 + a1) / 2, t2: (b0 + b1) / 2, overlap: false});
    }
  } else if (!flatA && (flatB || boxSize(ba) >= boxSize(bb))) {
    const [l, r] = splitCurve(a, .5), m = (a0 + a1) / 2;
    subdivide(l, a0, m, b, b0, b1, e, depth + 1, out);
    subdivide(r, m, a1, b, b0, b1, e, depth + 1, out);
  } else {
    const [l, r] = splitCurve(b, .5), m = (b0 + b1) / 2;
    subdivide(a, a0, a1, l, b0, m, e, depth + 1, out);
    subdivide(a, a0, a1, r, m, b1, e, depth + 1, out);
  }
}

function newton(a, b, hit, e) {
  let s = hit.t1, t = hit.t2;
  const tolerance = Math.max(Number.EPSILON * 32, e * 1e-6);
  for (let i = 0; i < 16; i++) {
    const p = at(a, s), q = at(b, t), dx = p.x - q.x, dy = p.y - q.y;
    if (Math.hypot(dx, dy) <= tolerance) return {t1: snapEnd(s), t2: snapEnd(t), overlap: false};
    const da = derivative(a, s), db = derivative(b, t), cross = da.x * db.y - da.y * db.x;
    if (Math.abs(cross) <= Math.hypot(da.x, da.y) * Math.hypot(db.x, db.y) * 1e-14) break;
    const s2 = clamp01(s + -(dx * db.y - dy * db.x) / cross), t2 = clamp01(t + -(dx * da.y - dy * da.x) / cross);
    if (s2 === s && t2 === t) break;
    s = s2;
    t = t2;
  }
  const p = at(a, s), q = at(b, t);
  return Math.hypot(p.x - q.x, p.y - q.y) <= tolerance ? {t1: snapEnd(s), t2: snapEnd(t), overlap: false} : undefined;
}

function curveIntersections(v1, v2) {
  const ox = v1[0], oy = v1[1], a = shifted(v1, ox, oy), b = shifted(v2, ox, oy);
  const size = Math.max(1, boxSize(box(a)), boxSize(box(b))), e = size * 1e-9;
  const hits = endMatches(a, b, e);
  if (sameValues(a, b, e)) return [{t1: 0, t2: 0, overlap: true}, {t1: 1, t2: 1, overlap: true}];
  if (sameValues(a, reversedValues(b), e)) return [{t1: 0, t2: 1, overlap: true}, {t1: 1, t2: 0, overlap: true}];
  const over = overlaps(a, b, e);
  if (over) return over;
  const ba = box(a), bb = box(b), h = Math.min(ba.maxY, bb.maxY) - Math.max(ba.minY, bb.minY);
  if ((Math.min(ba.maxX, bb.maxX) - Math.max(ba.minX, bb.minX) <= e || h <= e) && (flatness(a) > e || flatness(b) > e)) {
    const touch = tangentEnds(a, b, e);
    if (touch) return [touch];
  }
  subdivide(a, 0, 1, b, 0, 1, size * 1e-7, 0, hits);
  const refined = hits.flatMap(x => {
    if (x.overlap) return [x];
    const r = newton(a, b, x, e);
    return r ? [r] : [];
  });
  refined.sort((p, q) => p.t1 - q.t1 || p.t2 - q.t2);
  const out = [];
  for (const r of refined) {
    let c = {t1: clamp01(r.t1), t2: clamp01(r.t2), overlap: r.overlap};
    const near = [];
    for (let i = 0; i < out.length; i++) {
      const o = out[i], tol = endCount(o) > 0 || endCount(c) > 0 ? 1e-6 : 1e-7;
      if (Math.abs(o.t1 - r.t1) <= tol && Math.abs(o.t2 - r.t2) <= tol) near.push(i);
    }
    const first = near[0];
    if (first === undefined) out.push(c);
    else {
      if (endCount(c) > endCount(out[first])) out[first] = c;
      for (let i = near.length - 1; i > 0; i--) out.splice(near[i], 1);
    }
  }
  return out;
}

// ---------------------------------------------------------------------------
// Containment: the winding of one curve around a point. Original: Imb.

function cubicRoots(a, b, c, d) {
  const k = [-a + 3 * b - 3 * c + d, 3 * a - 6 * b + 3 * c, -3 * a + 3 * b, a - 0];
  const e = Math.max(1, ...k.map(Math.abs)) * 1e-12;
  if (Math.abs(k[0] ?? 0) <= e) return quadraticRoots(k[1] ?? 0, k[2] ?? 0, k[3] ?? 0, e);
  const stops = [0, ...quadraticRoots(3 * (k[0] ?? 0), 2 * (k[1] ?? 0), k[2] ?? 0, e).filter(t => t > 0 && t < 1), 1];
  const poly = t => ((((k[0] ?? 0) * t + (k[1] ?? 0)) * t + (k[2] ?? 0)) * t + (k[3] ?? 0));
  const push = (list, t) => { const s = Math.max(0, Math.min(1, t)); list.some(x => Math.abs(x - s) <= 1e-9) || list.push(s); };
  const roots = [];
  for (const t of stops) if (Math.abs(poly(t)) <= e) push(roots, t);
  for (let i = 0; i < stops.length - 1; i++) {
    let lo = stops[i] ?? 0, hi = stops[i + 1] ?? 1, flo = poly(lo);
    const fhi = poly(hi);
    if (flo === 0 || fhi === 0 || flo * fhi > 0) continue;
    for (let j = 0; j < 64; j++) {
      const m = (lo + hi) / 2, fm = poly(m);
      if (Math.abs(fm) <= e || hi - lo <= 1e-13) { lo = hi = m; break; }
      flo * fm <= 0 ? hi = m : (lo = m, flo = fm);
    }
    push(roots, (lo + hi) / 2);
  }
  return roots.sort((p, q) => p - q);
}

function quadraticRoots(a, b, c, e) {
  if (Math.abs(a) <= e) {
    if (Math.abs(b) <= e) return [];
    const t = -c / b;
    return t >= 0 && t <= 1 ? [t] : [];
  }
  const disc = b * b - 4 * a * c;
  if (disc < -e) return [];
  if (Math.abs(disc) <= e) { const t = -b / (2 * a); return t >= 0 && t <= 1 ? [t] : []; }
  const q = -.5 * (b + Math.sign(b || 1) * Math.sqrt(Math.max(0, disc)));
  return [q / a, c / q].filter(t => t >= 0 && t <= 1).sort((p, r) => p - r);
}

const coordAt = (v, i, t) => {
  const u = 1 - t;
  return u * u * u * (v[i] ?? 0) + 3 * u * u * t * (v[i + 2] ?? 0) + 3 * u * t * t * (v[i + 4] ?? 0) + t * t * t * (v[i + 6] ?? 0);
};

function winding(v, p, e) {
  if (v[0] === v[2] && v[1] === v[3] && v[4] === v[6] && v[5] === v[7]) {
    const x0 = v[0] ?? 0, y0 = v[1] ?? 0, x1 = v[6] ?? 0, y1 = v[7] ?? 0, dx = x1 - x0, dy = y1 - y0, l = dx * dx + dy * dy;
    const t = l === 0 ? 0 : Math.max(0, Math.min(1, ((p.x - x0) * dx + (p.y - y0) * dy) / l));
    if (Math.hypot(x0 + t * dx - p.x, y0 + t * dy - p.y) <= e) return {winding: 0, on: true};
    return (y0 <= p.y && y1 > p.y || y1 <= p.y && y0 > p.y) && x0 + (p.y - y0) * dx / dy > p.x + e
      ? {winding: y1 > y0 ? 1 : -1, on: false} : {winding: 0, on: false};
  }
  const q = new Float64Array(8);
  for (let i = 0; i < 8; i += 2) { q[i] = (v[i] ?? 0) - p.x; q[i + 1] = (v[i + 1] ?? 0) - p.y; }
  const t0 = nearestTime(q, {x: 0, y: 0});
  if (Math.hypot(coordAt(q, 0, t0), coordAt(q, 1, t0)) <= e) return {winding: 0, on: true};
  const roots = cubicRoots(q[1] ?? 0, q[3] ?? 0, q[5] ?? 0, q[7] ?? 0);
  let w = 0;
  for (let i = 0; i < roots.length; i++) {
    const t = roots[i] ?? 0;
    if (t >= 1 - 1e-10) continue;
    if (coordAt(q, 0, t) <= e) continue;
    const after = coordAt(q, 1, (t + (roots[i + 1] ?? 1)) / 2);
    if (t <= 1e-10) {
      after > e ? w++ : after < -e && w--;
      continue;
    }
    const before = coordAt(q, 1, ((roots[i - 1] ?? 0) + t) / 2) > e, up = after > e;
    before !== up && (w += up ? 1 : -1);
  }
  return {winding: w, on: false};
}

// Twice the signed area under a curve. Original: Ylb.
function curveArea(v) {
  const poly = (a, b, c, d) => [a, 3 * (b - a), 3 * (a - 2 * b + c), -a + 3 * b - 3 * c + d];
  const x = poly(v[0] ?? 0, v[2] ?? 0, v[4] ?? 0, v[6] ?? 0), y = poly(v[1] ?? 0, v[3] ?? 0, v[5] ?? 0, v[7] ?? 0);
  const dx = [x[1] ?? 0, 2 * (x[2] ?? 0), 3 * (x[3] ?? 0)], dy = [y[1] ?? 0, 2 * (y[2] ?? 0), 3 * (y[3] ?? 0)];
  let sum = 0;
  for (let i = 0; i < 4; i++) for (let j = 0; j < 3; j++) sum += ((x[i] ?? 0) * (dy[j] ?? 0) - (y[i] ?? 0) * (dx[j] ?? 0)) / (i + j + 1);
  return sum / 2;
}

// ---------------------------------------------------------------------------
// Contours

const contour = (segments, closed) => Object.freeze({segments, closed});
const segmentCount = c => c.segments.length / 6;
const curveCount = c => { const n = segmentCount(c); return c.closed ? n : Math.max(0, n - 1); };

function curveValues(c, i) {
  const a = i * 6, b = (i + 1) % segmentCount(c) * 6, s = c.segments;
  const x0 = s[a] ?? 0, y0 = s[a + 1] ?? 0, x1 = s[b] ?? 0, y1 = s[b + 1] ?? 0;
  return [x0, y0, x0 + (s[a + 4] ?? 0), y0 + (s[a + 5] ?? 0), x1 + (s[b + 2] ?? 0), y1 + (s[b + 3] ?? 0), x1, y1];
}

function contourArea(c) {
  if (segmentCount(c) < 2) return 0;
  const o = {x: c.segments[0] ?? 0, y: c.segments[1] ?? 0};
  let sum = 0;
  for (let i = 0; i < curveCount(c); i++) sum += curveArea(shifted(curveValues(c, i), o.x, o.y));
  return sum;
}

// Whether an open contour bends away from the line through its ends.
function bends(c, e) {
  const x0 = c.segments[0] ?? 0, y0 = c.segments[1] ?? 0, pts = [];
  let fx = 0, fy = 0, far = 0;
  for (let i = 0; i < curveCount(c); i++) {
    const v = curveValues(c, i);
    for (const p of [{x: v[2], y: v[3]}, {x: v[4], y: v[5]}, {x: v[6], y: v[7]}]) {
      pts.push(p);
      const dx = p.x - x0, dy = p.y - y0, d = Math.hypot(dx, dy);
      if (d > far) { far = d; fx = dx; fy = dy; }
    }
  }
  if (far <= e) return false;
  const limit = e * far;
  return pts.some(p => Math.abs(fx * (p.y - y0) - fy * (p.x - x0)) > limit);
}

function contourBounds(contours) {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  const add = (x, y) => { x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y); };
  for (const c of contours) {
    if (segmentCount(c) === 1) add(c.segments[0] ?? 0, c.segments[1] ?? 0);
    for (let i = 0; i < curveCount(c); i++) {
      const v = curveValues(c, i);
      add(v[0], v[1]);
      add(v[6], v[7]);
      if (!isStraight(v)) {
        for (const t of extremaTimes(v[2] - v[0], v[4] - v[0], v[6] - v[0])) { const p = pointAtTime(v, t); add(p.x, p.y); }
        for (const t of extremaTimes(v[3] - v[1], v[5] - v[1], v[7] - v[1])) { const p = pointAtTime(v, t); add(p.x, p.y); }
      }
    }
  }
  return x0 === Infinity ? {x: 0, y: 0, width: 0, height: 0} : {x: x0, y: y0, width: x1 - x0, height: y1 - y0};
}

// The part of contour `c` between offsets `from` and `to`. Original: Bob.
function sliceContour(c, lengths, offsets, from, to) {
  const out = [], e = Math.max(1e-11, to * 1e-12);
  for (let i = 0; i < lengths.length; i++) {
    const start = offsets[i] ?? 0, length = lengths[i] ?? 0;
    if (start + length <= from + e || start >= to - e) continue;
    const a = Math.max(0, from - start), b = Math.min(length, to - start);
    if (b <= a) continue;
    const v = curveValues(c, i), ta = timeAtLength(v, a, length), tb = timeAtLength(v, b, length);
    let part = v;
    tb < 1 && (part = splitCurve(part, tb)[0]);
    ta > 0 && (part = splitCurve(part, tb === 0 ? 0 : ta / tb)[1]);
    const p = isStraight(v) ? [part[0], part[1], part[0], part[1], part[6], part[7], part[6], part[7]] : part;
    let last = out[out.length - 1];
    if (!last) { last = {x: p[0], y: p[1], ix: 0, iy: 0, ox: 0, oy: 0}; out.push(last); }
    last.ox = p[2] - last.x;
    last.oy = p[3] - last.y;
    out.push({x: p[6], y: p[7], ix: p[4] - p[6], iy: p[5] - p[7], ox: 0, oy: 0});
  }
  if (out.length < 2) return undefined;
  const s = new Float64Array(out.length * 6);
  out.forEach((p, i) => s.set([p.x, p.y, p.ix, p.iy, p.ox, p.oy], i * 6));
  return contour(s, false);
}

// Smoothing ('continuous', 'asymmetric', 'catmull-rom' or 'geometric'), as
// paper.js's Path#smooth. Original: zob. Changes `s` in place; whether
// anything changed.
function smoothSegments(s, n, closed, opts) {
  const type = opts.type ?? 'asymmetric';
  if (!['continuous', 'asymmetric', 'catmull-rom', 'geometric'].includes(type)) throw Error(`Smoothing method '${String(type)}' is not supported`);
  if (n === 0) return false;
  const index = (v, d) => v === undefined ? d : v < 0 ? Math.max(-n, v) + n : Math.min(v, n - 1);
  const loop = closed && opts.from === undefined && opts.to === undefined;
  let from = index(opts.from, 0), to = index(opts.to, n - 1);
  from > to && (closed ? from -= n : [from, to] = [to, from]);
  if (type === 'catmull-rom' || type === 'geometric') return smoothThroughPoints(s, n, closed, loop, from, to, type, opts.factor);
  const asymmetric = type === 'asymmetric', amount = to - from + 1;
  let padLeft = loop ? Math.min(amount, 4) : 1, padRight = padLeft;
  if (!closed) { padLeft = Math.min(1, from); padRight = Math.min(1, n - to - 1); }
  const m = amount - 1 + (padLeft + padRight);
  if (m <= 1) return false;
  const kx = new Float64Array(m + 1), ky = new Float64Array(m + 1);
  for (let i = 0, j = from - padLeft; i <= m; i++, j++) {
    const k = (j % n + n) % n * 6;
    kx[i] = s[k] ?? 0;
    ky[i] = s[k + 1] ?? 0;
  }
  let x = (kx[0] ?? 0) + 2 * (kx[1] ?? 0), y = (ky[0] ?? 0) + 2 * (ky[1] ?? 0), f = 2;
  const last = m - 1, rx = new Float64Array(m), ry = new Float64Array(m), rf = new Float64Array(m),
    px = new Float64Array(m + 1), py = new Float64Array(m + 1);
  rx[0] = x;
  ry[0] = y;
  rf[0] = f;
  for (let i = 1; i < m; i++) {
    const internal = i < last, u = internal ? 4 : asymmetric ? 3 : 8, v = internal ? 2 : asymmetric ? 0 : 1,
      r = (internal || asymmetric ? 1 : 2) / f;
    f = (internal ? 4 : asymmetric ? 2 : 7) - r;
    x = u * (kx[i] ?? 0) + v * (kx[i + 1] ?? 0) - r * x;
    y = u * (ky[i] ?? 0) + v * (ky[i + 1] ?? 0) - r * y;
    rf[i] = f;
    rx[i] = x;
    ry[i] = y;
  }
  px[last] = (rx[last] ?? 0) / (rf[last] ?? 1);
  py[last] = (ry[last] ?? 0) / (rf[last] ?? 1);
  for (let i = m - 2; i >= 0; i--) {
    px[i] = ((rx[i] ?? 0) - (px[i + 1] ?? 0)) / (rf[i] ?? 1);
    py[i] = ((ry[i] ?? 0) - (py[i + 1] ?? 0)) / (rf[i] ?? 1);
  }
  px[m] = (3 * (kx[m] ?? 0) - (px[last] ?? 0)) / 2;
  py[m] = (3 * (ky[m] ?? 0) - (py[last] ?? 0)) / 2;
  let changed = false;
  const set = (i, hx, hy) => {
    if (s[i] === hx && s[i + 1] === hy) return false;
    s[i] = hx;
    s[i + 1] = hy;
    return true;
  };
  for (let i = padLeft, j = from, max = m - padRight; i <= max; i++, j++) {
    const k = (j % n + n) % n * 6, hx = (px[i] ?? 0) - (s[k] ?? 0), hy = (py[i] ?? 0) - (s[k + 1] ?? 0);
    if (loop || i < max) changed = set(k + 4, hx, hy) || changed;
    if (loop || i > padLeft) changed = set(k + 2, -hx, -hy) || changed;
  }
  return changed;
}

// The handles of the segments from..to for 'catmull-rom' (centripetal for
// factor 0.5) or 'geometric' smoothing. Original: the second half of zob.
function smoothThroughPoints(s, n, closed, loop, from, to, type, factor) {
  let any = false;
  for (let i = from; i <= to; i++) {
    const j = (i % n + n) % n;
    const prev = j > 0 ? j - 1 : closed ? n - 1 : undefined, next = j + 1 < n ? j + 1 : closed ? 0 : undefined;
    const atStart = !loop && i === from, atEnd = !loop && i === to;
    const k = j * 6, kp = (prev ?? j) * 6, kn = (next ?? j) * 6;
    const px = s[kp] ?? 0, py = s[kp + 1] ?? 0, cx = s[k] ?? 0, cy = s[k + 1] ?? 0, nx = s[kn] ?? 0, ny = s[kn + 1] ?? 0;
    const d1 = Math.hypot(cx - px, cy - py), d2 = Math.hypot(nx - cx, ny - cy);
    let changed = false;
    if (type === 'catmull-rom') {
      const a = factor ?? .5, q1 = d1 ** a, q1s = q1 * q1, q2 = d2 ** a, q2s = q2 * q2;
      if (!atStart && prev !== undefined) {
        const c = 2 * q2s + 3 * q2 * q1 + q1s, w = 3 * q2 * (q2 + q1);
        s[k + 2] = w === 0 ? 0 : (q2s * px + c * cx - q1s * nx) / w - cx;
        s[k + 3] = w === 0 ? 0 : (q2s * py + c * cy - q1s * ny) / w - cy;
        changed = true;
      }
      if (!atEnd && next !== undefined) {
        const c = 2 * q1s + 3 * q1 * q2 + q2s, w = 3 * q1 * (q1 + q2);
        s[k + 4] = w === 0 ? 0 : (q1s * nx + c * cx - q2s * px) / w - cx;
        s[k + 5] = w === 0 ? 0 : (q1s * ny + c * cy - q2s * py) / w - cy;
        changed = true;
      }
    } else if (prev !== undefined && next !== undefined) {
      const f = factor ?? .4, sum = d1 + d2, r = sum === 0 ? 0 : f * d1 / sum, dx = px - nx, dy = py - ny;
      if (!atStart) { s[k + 2] = dx * r; s[k + 3] = dy * r; changed = true; }
      if (!atEnd) { s[k + 4] = dx * (r - f); s[k + 5] = dy * (r - f); changed = true; }
    }
    any = any || changed;
  }
  return any;
}

const scaleTo = (x, y, l) => { const d = Math.hypot(x, y); if (d === 0) return [0, 0]; l /= d; return [x * l, y * l]; };

// ---------------------------------------------------------------------------
// Paths

const caches = new WeakMap();
const cacheOf = p => { let c = caches.get(p); c || (c = {svg: new Map()}, caches.set(p, c)); return c; };

function measure(p) {
  const cache = cacheOf(p);
  if (cache.lengths) return cache.lengths;
  const lengths = [], offsets = [], contourLengths = new Float64Array(p.contours.length), contourOffsets = new Float64Array(p.contours.length);
  let total = 0;
  p.contours.forEach((c, i) => {
    const n = curveCount(c), ls = new Float64Array(n), os = new Float64Array(n);
    let sum = 0;
    for (let j = 0; j < n; j++) {
      os[j] = sum;
      const l = curveLength(curveValues(c, j));
      ls[j] = l;
      sum += l;
    }
    lengths.push(ls);
    offsets.push(os);
    contourOffsets[i] = total;
    contourLengths[i] = sum;
    total += sum;
  });
  return cache.lengths = {lengths, offsets, contourLengths, contourOffsets, total};
}

// Each curve's values and bounds, for intersecting. Original: Xob with Wob.
function curveEntries(p) {
  const out = [];
  p.contours.forEach((c, i) => {
    const n = curveCount(c), run = [];
    for (let j = 0; j < n; j++) {
      const v = curveValues(c, j);
      let x0 = Math.min(v[0], v[6]), y0 = Math.min(v[1], v[7]), x1 = Math.max(v[0], v[6]), y1 = Math.max(v[1], v[7]);
      if (!isStraight(v)) {
        for (const t of extremaTimes(v[2] - v[0], v[4] - v[0], v[6] - v[0])) { const x = pointAtTime(v, t).x; x0 = Math.min(x0, x); x1 = Math.max(x1, x); }
        for (const t of extremaTimes(v[3] - v[1], v[5] - v[1], v[7] - v[1])) { const y = pointAtTime(v, t).y; y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
      }
      const entry = {index: out.length, subpathIndex: i, curveIndex: j, count: n, closed: c.closed, values: v,
                     minX: x0, minY: y0, maxX: x1, maxY: y1, previous: undefined, next: undefined};
      run.push(entry);
      out.push(entry);
    }
    // The neighbours across the joints, for telling crossings from touches.
    run.forEach((entry, j) => {
      entry.previous = run[j - 1] ?? (c.closed ? run[run.length - 1] : undefined);
      entry.next = run[j + 1] ?? (c.closed ? run[0] : undefined);
    });
  });
  return out;
}

function locationOnCurve(p, i, j, t) {
  const c = p.contours[i], n = c && curveCount(c);
  if (!c || !n || j < 0 || j >= n) return undefined;
  t >= .9999999 && (c.closed || j + 1 < n) && (j = (j + 1) % n, t = 0);
  const v = curveValues(c, j), m = measure(p), curveOffset = curveLength(v, 0, t),
    contourOffset = (m.offsets[i]?.[j] ?? 0) + curveOffset;
  return new Location({subpathIndex: i, curveIndex: j, time: t, point: pointAtTime(v, t), curveOffset, contourOffset,
                       pathOffset: (m.contourOffsets[i] ?? 0) + contourOffset});
}

const boundsTouch = (a, b) => !(a.x + a.width < b.x || b.x + b.width < a.x || a.y + a.height < b.y || b.y + b.height < a.y);

const fromContours = contours => new Unipath(Object.freeze([...contours]));

export class Curve {
  constructor(path, subpathIndex, curveIndex, reversed = false) {
    this.path = path;
    this.reversedCurve = reversed;
    this.subpathIndex = subpathIndex;
    this.curveIndex = curveIndex;
    Object.freeze(this);
  }
  get values() {
    const v = curveValues(this.path.contours[this.subpathIndex], this.curveIndex);
    return this.reversedCurve ? reversedValues(v) : v;
  }
  get length() { return measure(this.path).lengths[this.subpathIndex][this.curveIndex]; }
  getPointAt(offset) { return pointAtTime(this.values, timeAtLength(this.values, offset, this.length)); }
  getTangentAt(offset) { return tangentAtTime(this.values, timeAtLength(this.values, offset, this.length)); }
  reversed() { return new Curve(this.path, this.subpathIndex, this.curveIndex, !this.reversedCurve); }
}

export class Unipath {
  constructor(contours = Object.freeze([])) {
    this.contours = contours;
    Object.freeze(this);
  }
  static fromSegments(segments, closed = false) {
    if (segments.length === 0) return new Unipath();
    const s = new Float64Array(segments.length * 6);
    segments.forEach((g, i) => {
      const hi = g.handleIn ?? ZERO, ho = g.handleOut ?? ZERO;
      s.set([g.point.x, g.point.y, hi.x, hi.y, ho.x, ho.y], i * 6);
    });
    return fromContours([contour(s, closed)]);
  }
  static fromPoints(points, closed = false) { return Unipath.fromSegments(points.map(point => ({point})), closed); }
  static line(a, b) { return Unipath.fromPoints([a, b]); }
  // A rectangle, with corners rounded by `radius` (at most half the shorter side).
  static rectangle({x, y, width, height}, radius = 0) {
    radius = Math.max(0, Math.min(radius, Math.min(Math.abs(width), Math.abs(height)) / 2));
    if (radius === 0) return Unipath.fromPoints([{x, y}, {x: x + width, y}, {x: x + width, y: y + height}, {x, y: y + height}], true);
    // Eight points, each corner's arc as one cubic between a pair of them.
    const r = radius, k = r * .5522847498307936, right = x + width, bottom = y + height;
    const seg = (px, py, ix, iy, ox, oy) => ({point: {x: px, y: py}, handleIn: {x: ix, y: iy}, handleOut: {x: ox, y: oy}});
    return Unipath.fromSegments([
      seg(x + r, y, -k, 0, 0, 0), seg(right - r, y, 0, 0, k, 0),
      seg(right, y + r, 0, -k, 0, 0), seg(right, bottom - r, 0, 0, 0, k),
      seg(right - r, bottom, k, 0, 0, 0), seg(x + r, bottom, 0, 0, -k, 0),
      seg(x, bottom - r, 0, k, 0, 0), seg(x, y + r, 0, 0, 0, -k)
    ], true);
  }
  static empty() { return new Unipath(); }
  static compound(...paths) { return fromContours(paths.flatMap(p => p.contours)); }
  get subpathCount() { return this.contours.length; }
  get segmentCount() { return this.contours.reduce((n, c) => n + segmentCount(c), 0); }
  // The signed area the contours enclose (opposite ways round cancel).
  get area() {
    const cache = cacheOf(this);
    return cache.area ?? (cache.area = this.contours.reduce((sum, c) => sum + contourArea(c), 0));
  }
  isEmpty() { return this.segmentCount === 0; }
  get closed() {
    let any = false;
    for (const c of this.contours) if (segmentCount(c) !== 0 && (any = true, !c.closed)) return false;
    return any;
  }
  get bounds() {
    const cache = cacheOf(this);
    return cache.bounds || (cache.bounds = Object.freeze(contourBounds(this.contours)));
  }
  get length() { return measure(this).total; }
  getSegments(i = 0) {
    const c = this.contours[i], out = [];
    for (let j = 0; j < segmentCount(c); j++) {
      const s = c.segments, k = j * 6;
      out.push(new Segment({x: s[k], y: s[k + 1]}, {x: s[k + 2], y: s[k + 3]}, {x: s[k + 4], y: s[k + 5]}));
    }
    return out;
  }
  subpaths() { return this.contours.map(c => fromContours([c])); }
  get firstSegment() { for (let i = 0; i < this.contours.length; i++) if (segmentCount(this.contours[i]) > 0) return this.getSegments(i)[0]; }
  get lastSegment() {
    for (let i = this.contours.length - 1; i >= 0; i--) {
      const n = segmentCount(this.contours[i]);
      if (n > 0) return this.getSegments(i)[n - 1];
    }
  }
  get firstCurve() { for (let i = 0; i < this.contours.length; i++) if (curveCount(this.contours[i]) > 0) return new Curve(this, i, 0); }
  get lastCurve() {
    for (let i = this.contours.length - 1; i >= 0; i--) {
      const n = curveCount(this.contours[i]);
      if (n > 0) return new Curve(this, i, n - 1);
    }
  }
  getLocationAt(offset) {
    const m = measure(this);
    offset = offset < 0 ? m.total + offset : offset;
    const e = Math.max(1e-10, m.total * 1e-12);
    if (offset < -e || offset > m.total + e) return undefined;
    offset = Math.max(0, Math.min(m.total, offset));
    if (m.total === 0) {
      for (let i = 0; i < this.contours.length; i++) {
        const c = this.contours[i];
        if (c && segmentCount(c) > 0) {
          return new Location({subpathIndex: i, curveIndex: 0, time: 0, point: {x: c.segments[0], y: c.segments[1]},
                               curveOffset: 0, contourOffset: 0, pathOffset: offset});
        }
      }
      return undefined;
    }
    for (let i = 0; i < this.contours.length; i++) {
      const c = this.contours[i], start = m.contourOffsets[i] ?? 0, length = m.contourLengths[i] ?? 0;
      if (curveCount(c) === 0 || offset > start + length + e) continue;
      const within = Math.max(0, Math.min(length, offset - start)), ls = m.lengths[i], os = m.offsets[i];
      for (let j = 0; j < ls.length; j++) {
        const o = os[j] ?? 0, l = ls[j] ?? 0;
        if (within > o + l + e && j < ls.length - 1) continue;
        const curveOffset = Math.max(0, Math.min(l, within - o)), v = curveValues(c, j), t = timeAtLength(v, curveOffset, l);
        return new Location({subpathIndex: i, curveIndex: j, time: t, point: pointAtTime(v, t), curveOffset,
                             contourOffset: within, pathOffset: offset});
      }
    }
  }
  getPointAt(offset) { return this.getLocationAt(offset)?.point; }
  getTangentAt(offset) {
    const l = this.getLocationAt(offset);
    return l && tangentAtTime(curveValues(this.contours[l.subpathIndex], l.curveIndex), l.time);
  }
  getNearestLocation(p) {
    const m = measure(this);
    let best = Infinity, found;
    this.contours.forEach((c, i) => {
      const start = m.contourOffsets[i] ?? 0, n = curveCount(c);
      if (n === 0 && segmentCount(c) > 0) {
        const q = new Point(c.segments[0], c.segments[1]), d = q.getDistance(p);
        if (d < best) {
          best = d;
          found = new Location({subpathIndex: i, curveIndex: 0, time: 0, point: q, curveOffset: 0, contourOffset: 0,
                                pathOffset: start, distance: d});
        }
        return;
      }
      const os = m.offsets[i];
      for (let j = 0; j < n; j++) {
        const v = curveValues(c, j), t = nearestTime(shifted(v, p.x, p.y), {x: 0, y: 0});
        let q, curveOffset;
        if (isStraight(v)) {
          const dx = v[6] - v[0], dy = v[7] - v[1], l = dx * dx + dy * dy;
          const s = l === 0 ? 0 : Math.max(0, Math.min(1, ((p.x - v[0]) * dx + (p.y - v[1]) * dy) / l));
          q = new Point(v[0] + s * dx, v[1] + s * dy);
          curveOffset = Math.sqrt(l) * s;
        } else {
          q = pointAtTime(v, t);
          curveOffset = curveLength(v, 0, t);
        }
        const d = q.getDistance(p);
        if (d >= best) continue;
        const contourOffset = (os[j] ?? 0) + curveOffset;
        best = d;
        found = new Location({subpathIndex: i, curveIndex: j, time: t, point: q, curveOffset, contourOffset,
                              pathOffset: start + contourOffset, distance: d});
      }
    });
    return found;
  }
  getOffsetOf(p) { return this.getNearestLocation(p)?.pathOffset; }
  getIntersections(other) {
    const cache = cacheOf(this);
    const known = cache.intersections?.get(other);
    if (known) return known;
    const remember = r => ((cache.intersections ??= new WeakMap()).set(other, r), r);
    if (!boundsTouch(this.bounds, other.bounds)) return remember([]);
    const mine = curveEntries(this);
    const theirs = [...(other === this ? mine : curveEntries(other))].sort((a, b) => a.minX - b.minX || a.index - b.index);
    const e = Math.max(1, this.bounds.width, this.bounds.height, other.bounds.width, other.bounds.height) * 1e-12;
    const out = [];
    for (const a of mine) {
      for (const b of theirs) {
        if (b.minX > a.maxX + e) break;
        if (b.maxX < a.minX - e || b.maxY < a.minY - e || b.minY > a.maxY + e || other === this && b.index <= a.index) continue;
        for (const hit of curveIntersections(a.values, b.values)) {
          if (other === this && !hit.overlap && adjacent(a, b, hit.t1, hit.t2)) continue;
          const la = locationOnCurve(this, a.subpathIndex, a.curveIndex, hit.t1), lb = locationOnCurve(other, b.subpathIndex, b.curveIndex, hit.t2);
          if (!la || !lb) continue;
          if (out.some(x => Math.abs(x.pathOffset - la.pathOffset) <= 1e-7 && Math.abs((x.intersection?.pathOffset ?? 0) - lb.pathOffset) <= 1e-7)) continue;
          const kind = classifyHit(a, hit.t1, b, hit.t2, hit.overlap);
          out.push(new Location({...la, overlap: hit.overlap, ...kind, intersection: new Location({...lb, overlap: hit.overlap, ...kind})}));
        }
      }
    }
    out.sort((a, b) => a.pathOffset - b.pathOffset);
    return remember(Object.freeze(out));
  }
  // The intersections where the paths properly cross. Original: getCrossings.
  getCrossings(other) { return Object.freeze(this.getIntersections(other).filter(x => x.crossing)); }
  intersects(other) { return this.getIntersections(other).length > 0; }
  // The union with another path. Original: unite (Hnb).
  unite(other) { return combine(this, other, 'unite'); }
  // This path less another. With `{trace: false}` the result keeps this
  // path's own curves, cut open where the other path covers them, instead of
  // tracing new outlines (the eraser cuts strokes this way). Original: subtract.
  subtract(other, opts = {}) {
    if (opts.trace !== false) return combine(this, other, 'subtract');
    if (!(other instanceof Unipath)) throw new TypeError('Path subtract requires a Unipath');
    const cuts = this.getIntersections(other).map(x => ({subpathIndex: x.subpathIndex, curveIndex: x.curveIndex, time: x.time}));
    const kept = cutOut(this.contours, makeRegion(other.contours, other.bounds), cuts);
    return kept.length === 0 ? new Unipath() : fromContours(kept);
  }
  // The path moved sideways by `distance` (right of its direction when
  // positive; inwards for a closed path that runs clockwise on screen).
  // Original: offset.
  offset(distance, opts = {}) {
    checkOffset(distance, opts);
    if (distance === 0 || this.isEmpty()) return this;
    const moved = [];
    for (const c of this.contours) {
      if (c.closed && distance < 0 && !canInset(c, Math.abs(distance))) continue;
      const o = offsetContour(c, distance, opts);
      segmentCount(o) > 0 && moved.push(o);
    }
    if (moved.length === 0) return new Unipath();
    const path = fromContours(moved);
    if (!moved.every(c => c.closed) || path.getCrossings(path).length === 0) return path;
    const resolved = resolveCrossings(makeRegion(moved, path.bounds), path.bounds);
    return resolved.length === 0 ? new Unipath() : fromContours(resolved);
  }
  // The outline of the path drawn as a stroke `distance` to each side.
  // Original: expandStroke.
  expandStroke(distance, opts = {}) {
    checkOffset(distance, opts);
    if (distance === 0 || this.isEmpty()) return new Unipath();
    const d = Math.abs(distance), outlines = [];
    for (const c of this.contours) {
      if (segmentCount(c) < 2) continue;
      const single = fromContours([c]);
      if (c.closed) outlines.push(single.offset(d, opts).subtract(single.offset(-d, opts)));
      else {
        const outline = expandOpenStroke(c, d, opts);
        outline && outlines.push(fromContours([outline]));
      }
    }
    return outlines.length === 0 ? new Unipath() : outlines.slice(1).reduce((sum, p) => sum.unite(p), outlines[0]);
  }
  contains(p) {
    if (this.isEmpty()) return false;
    const b = this.bounds, e = Math.max(1, b.width, b.height) * 1e-10;
    if (p.x < b.x - e || p.x > b.x + b.width + e || p.y < b.y - e || p.y > b.y + b.height + e) return false;
    let w = 0;
    for (const c of this.contours) {
      const n = segmentCount(c);
      if (n < 2 || Math.abs(contourArea(c)) <= e * e && !bends(c, e)) continue;
      for (let i = 0; i < curveCount(c); i++) {
        const r = winding(curveValues(c, i), p, e);
        if (r.on) return true;
        w += r.winding;
      }
      if (!c.closed) {
        const k = (n - 1) * 6, x1 = c.segments[k] ?? 0, y1 = c.segments[k + 1] ?? 0, x0 = c.segments[0] ?? 0, y0 = c.segments[1] ?? 0;
        if (x1 !== x0 || y1 !== y0) {
          const r = winding([x1, y1, x1, y1, x0, y0, x0, y0], p, e);
          if (r.on) return true;
          w += r.winding;
        }
      }
    }
    return w !== 0;
  }
  translate(dx, dy) {
    if (dx === 0 && dy === 0) return this;
    return this.isEmpty() ? this : fromContours(this.contours.map(c => {
      const s = c.segments, out = new Float64Array(s.length);
      for (let i = 0; i < s.length; i += 6) {
        out[i] = s[i] + dx;
        out[i + 1] = s[i + 1] + dy;
        for (const k of [2, 3, 4, 5]) out[i + k] = s[i + k];
      }
      return contour(out, c.closed);
    }));
  }
  // A path with a new contour starting at (x, y). Original: moveTo.
  moveTo(x, y) { return fromContours([...this.contours, contour(Float64Array.of(x, y, 0, 0, 0, 0), false)]); }
  // A path with a straight segment added to its last contour (a first point
  // when it is empty). Original: lineTo.
  lineTo(x, y) {
    const last = this.contours.length - 1;
    if (last < 0) return this.moveTo(x, y);
    const c = this.contours[last], out = new Float64Array(c.segments.length + 6);
    out.set(c.segments);
    out.set([x, y, 0, 0, 0, 0], c.segments.length);
    return fromContours([...this.contours.slice(0, last), contour(out, c.closed)]);
  }
  // The same path, closed or open. Original: withClosed.
  withClosed(closed = true) { return fromContours(this.contours.map(c => contour(c.segments, closed))); }
  smooth(opts = {}) {
    let changed = false;
    const contours = this.contours.map(c => {
      const s = c.segments.slice();
      if (!smoothSegments(s, segmentCount(c), c.closed, opts)) return c;
      changed = true;
      return contour(s, c.closed);
    });
    return changed ? fromContours(contours) : this;
  }
  roundCorners(radius) {
    return this.isEmpty() ? this : fromContours(this.contours.map(c => {
      const n = segmentCount(c);
      if (n === 0) return c;
      const s = c.segments, out = [];
      for (let i = 0; i < n; i++) {
        const x = s[i * 6] ?? 0, y = s[i * 6 + 1] ?? 0;
        const prev = i > 0 ? i - 1 : c.closed ? n - 1 : undefined, next = i + 1 < n ? i + 1 : c.closed ? 0 : undefined;
        if (prev === undefined || next === undefined) { out.push(x, y, 0, 0, 0, 0); continue; }
        const ax = x - (s[prev * 6] ?? 0), ay = y - (s[prev * 6 + 1] ?? 0), bx = x - (s[next * 6] ?? 0), by = y - (s[next * 6 + 1] ?? 0);
        const r = Math.min(radius, Math.hypot(ax, ay) / 2, Math.hypot(bx, by) / 2), a = scaleTo(ax, ay, r), b = scaleTo(bx, by, r);
        out.push(x - a[0], y - a[1], 0, 0, a[0] * .552284, a[1] * .552284);
        out.push(x - b[0], y - b[1], b[0] * .552284, b[1] * .552284, 0, 0);
      }
      return contour(Float64Array.from(out), c.closed);
    }));
  }
  trim(offset) {
    return offset === 0 || this.isEmpty() ? this : offset > 0 ? this.slice(offset, this.length) : this.slice(0, this.length + offset);
  }
  slice(from = 0, to) {
    const m = measure(this), clampOffset = o => Math.max(0, Math.min(m.total, o < 0 ? m.total + o : o));
    from = clampOffset(from);
    to = clampOffset(to ?? m.total);
    const e = Math.max(1e-10, m.total * 1e-12);
    if (from <= e && to >= m.total - e) return this;
    if (to <= from + e) return new Unipath();
    const out = [];
    this.contours.forEach((c, i) => {
      const start = m.contourOffsets[i] ?? 0, end = start + (m.contourLengths[i] ?? 0), a = Math.max(from, start), b = Math.min(to, end);
      if (b <= a + e) return;
      if (a <= start + e && b >= end - e) { out.push(c); return; }
      const part = sliceContour(c, m.lengths[i], m.offsets[i], a - start, b - start);
      part && out.push(part);
    });
    return out.length === 0 ? new Unipath() : fromContours(out);
  }
  reverse() {
    return fromContours(this.contours.map(c => {
      const n = segmentCount(c), s = c.segments, out = new Float64Array(s.length);
      for (let i = 0; i < n; i++) {
        const a = (n - i - 1) * 6, b = i * 6;
        out.set([s[a], s[a + 1], s[a + 4], s[a + 5], s[a + 2], s[a + 3]], b);
      }
      return contour(out, c.closed);
    }));
  }
  toSVGPathData(precision = 5) {
    const cache = cacheOf(this), known = cache.svg.get(precision);
    if (known !== undefined) return known;
    const parts = [];
    for (const c of this.contours) {
      const n = segmentCount(c);
      if (n === 0) continue;
      const s = c.segments;
      parts.push(`M${pair(s[0] ?? 0, s[1] ?? 0, precision)}`);
      const m = curveCount(c);
      for (let i = 0; i < m; i++) {
        const a = i * 6, b = (i + 1) % n * 6, ox = s[a + 4] ?? 0, oy = s[a + 5] ?? 0, ix = s[b + 2] ?? 0, iy = s[b + 3] ?? 0,
          x1 = s[b] ?? 0, y1 = s[b + 1] ?? 0, x0 = s[a] ?? 0, y0 = s[a + 1] ?? 0;
        if (ox === 0 && oy === 0 && ix === 0 && iy === 0) {
          if (c.closed && i === m - 1) continue;
          const dx = x1 - x0, dy = y1 - y0;
          parts.push(dx === 0 ? `v${num(dy, precision)}` : dy === 0 ? `h${num(dx, precision)}` : `l${pair(dx, dy, precision)}`);
        } else {
          parts.push(`c${pair(x0 + ox - x0, y0 + oy - y0, precision)} ${pair(x1 + ix - x0, y1 + iy - y0, precision)} ${pair(x1 - x0, y1 - y0, precision)}`);
        }
      }
      c.closed && parts.push('z');
    }
    const d = parts.join('');
    cache.svg.set(precision, d);
    return d;
  }
}

function adjacent(a, b, t1, t2) {
  if (a.subpathIndex !== b.subpathIndex) return false;
  return b.curveIndex === a.curveIndex + 1 && Math.abs(t1 - 1) <= 1e-7 && Math.abs(t2) <= 1e-7
    || a.closed && a.curveIndex === 0 && b.curveIndex === a.count - 1 && Math.abs(t1) <= 1e-7 && Math.abs(t2 - 1) <= 1e-7;
}

function num(n, precision) {
  const f = 10 ** precision, x = n * f, r = Number.isFinite(x) ? Math.round(x) / f : n;
  return Object.is(r, -0) ? '0' : String(r);
}

const pair = (x, y, precision) => `${num(x, precision)},${num(y, precision)}`;

// ---------------------------------------------------------------------------
// Paper.js JSON, as the documents store paths. Original: fromPaperJSON,
// toPaperJSON (Bpb).

const round = (n, precision) => { const f = 10 ** precision, r = Math.round(n * f) / f; return Object.is(r, -0) ? 0 : r; };

function contourToJSON(c, precision) {
  const n = segmentCount(c), s = c.segments, segments = [];
  for (let i = 0; i < n; i++) {
    const k = i * 6, point = [round(s[k], precision), round(s[k + 1], precision)];
    segments.push(s[k + 2] === 0 && s[k + 3] === 0 && s[k + 4] === 0 && s[k + 5] === 0
      ? point : [point, [round(s[k + 2], precision), round(s[k + 3], precision)], [round(s[k + 4], precision), round(s[k + 5], precision)]]);
  }
  return c.closed ? ['Path', {applyMatrix: true, segments, closed: true}] : ['Path', {applyMatrix: true, segments}];
}

export function toPaperJSON(p, precision = 5) {
  const children = p.contours.map(c => contourToJSON(c, precision));
  return children.length <= 1 ? children[0] ?? ['Path', {applyMatrix: true, segments: []}]
    : ['CompoundPath', {applyMatrix: true, children}];
}

function contourFromJSON(props) {
  const segs = props.segments ?? [], s = new Float64Array(segs.length * 6);
  segs.forEach((g, i) => {
    const [[x, y], [ix, iy], [ox, oy]] = typeof g[0] === 'number' ? [g, [0, 0], [0, 0]] : [g[0], g[1] ?? [0, 0], g[2] ?? [0, 0]];
    s.set([x, y, ix, iy, ox, oy], i * 6);
  });
  return contour(s, !!props.closed);
}

export function fromPaperJSON(data) {
  const [kind, props] = data;
  return kind === 'CompoundPath'
    ? fromContours((props.children ?? []).map(([, p]) => contourFromJSON(p)))
    : fromContours([contourFromJSON(props)]);
}

// ---------------------------------------------------------------------------
// Boolean operations (unite, subtract), offsetting and stroke expansion.
//
// Both operations cut the curves of the two paths at their crossings into
// pieces, keep the pieces that lie on the boundary of the result (by testing
// a point just beside each piece against both shapes), and chain the kept
// pieces end to end into closed contours. Offsetting moves every curve
// sideways, joins the moved curves at the corners, and resolves the
// self-crossings that leaves with the same chaining. Original: Hnb (unite and
// subtract), $mb (subtract for strokes), Vmb (resolve crossings), Pnb
// (offset), Wnb (expand a stroke) and their helpers.

// A cubic's hit with another one: do they cross, or just touch? Original: gmb.
function classifyHit(a, t1, b, t2, overlap) {
  const da = direction(a.values, t1), db = direction(b.values, t2);
  const parallel = overlap || !!da && !!db && Math.abs(da.x * db.y - da.y * db.x) <= 1e-7;
  const inside = t1 >= 1e-7 && t1 <= .9999999;
  if (inside && t2 >= 1e-7 && t2 <= .9999999) return {crossing: !parallel, touching: parallel};
  const rays1 = raysAt(a, t1), rays2 = raysAt(b, t2);
  if (!rays1 || !rays2) return {crossing: false, touching: parallel};
  const [in1, out1] = rays1.map(r => Math.atan2(r.y, r.x)), [in2, out2] = rays2.map(r => Math.atan2(r.y, r.x));
  return {
    crossing: inside
      ? angleBetween(in1, in2, out2) !== angleBetween(out1, in2, out2) && angleBetween(in1, out2, in2) !== angleBetween(out1, out2, in2)
      : angleBetween(in2, in1, out1) !== angleBetween(out2, in1, out1) && angleBetween(in2, out1, in1) !== angleBetween(out2, out1, in1),
    touching: parallel
  };
}

// Whether angle `x` lies strictly between `from` and `to`, turning the short
// way round zero. Original: fmb.
const angleBetween = (x, from, to) => from < to ? x > from && x < to : x > from || x < to;

// The directions the path leaves the point at time t along, backwards and
// forwards (across a joint, those of the neighbouring curves). Original: emb.
function raysAt(entry, t) {
  if (t <= 1e-7) {
    const back = entry.previous && endRay(entry.previous.values, false), forward = endRay(entry.values, true);
    return back && forward ? [back, forward] : undefined;
  }
  if (t >= .9999999) {
    const back = endRay(entry.values, false), forward = entry.next && endRay(entry.next.values, true);
    return back && forward ? [back, forward] : undefined;
  }
  const back = rayAt(entry.values, t, -1), forward = rayAt(entry.values, t, 1);
  return back && forward ? [back, forward] : undefined;
}

// The unit direction from an end of a curve into it. Original: wmb.
function endRay(v, start) {
  const end = at(v, start ? 0 : 1);
  for (const step of [.03125, .0078125, 1 / 512, 1e-5, 1e-7]) {
    const p = at(v, start ? step : 1 - step), d = unit(p.x - end.x, p.y - end.y);
    if (d) return d;
  }
  return rayAt(v, start ? 0 : 1, start ? 1 : -1);
}

// The unit direction along the curve at t, going `sign` ways. Original: xmb.
function rayAt(v, t, sign) {
  const d = derivative(v, t), u = unit(d.x * sign, d.y * sign);
  if (u) return u;
  const p = at(v, t);
  for (const e of [1e-7, 1e-5, .001, .1]) {
    const s = clamp01(t + sign * e);
    if (s === t) continue;
    const q = at(v, s), r = unit(q.x - p.x, q.y - p.y);
    if (r) return r;
  }
}

// The unit tangent at t, found from both sides when the derivative vanishes.
// Original: knb.
function crossingTangent(v, t) {
  const d = derivativeAtTime(v, t);
  if (d.length > 1e-14) return d.normalize();
  const c = pointAtTime(v, t);
  for (const e of [1e-7, 1e-5, .001, .1]) {
    const lo = Math.max(0, t - e), hi = Math.min(1, t + e);
    if (hi !== lo) {
      const p = pointAtTime(v, lo), q = pointAtTime(v, hi), s = new Point(q.x - p.x, q.y - p.y);
      if (s.length > 1e-14) return s.normalize();
    }
    if (hi !== t) {
      const q = pointAtTime(v, hi), s = new Point(q.x - c.x, q.y - c.y);
      if (s.length > 1e-14) return s.normalize();
    }
    if (lo !== t) {
      const p = pointAtTime(v, lo), s = new Point(c.x - p.x, c.y - p.y);
      if (s.length > 1e-14) return s.normalize();
    }
  }
}

// Whether the curves meet at an angle (and so cross or touch properly rather
// than run along each other). Original: inb.
function meetAtAngle(v1, t1, v2, t2) {
  const a = crossingTangent(v1, t1), b = crossingTangent(v2, t2);
  return a && b ? Math.abs(a.x * b.y - a.y * b.x) > 1e-7 : false;
}

// ---- Curve pieces

const signedArea = c => {
  const x = c.segments[0] ?? 0, y = c.segments[1] ?? 0;
  let sum = 0;
  for (let i = 0; i < curveCount(c); i++) sum += curveArea(shifted(curveValues(c, i), x, y));
  return sum;
};

const startOf = v => ({x: v[0], y: v[1]});
const endOf = v => ({x: v[6], y: v[7]});
const near = (a, b, e) => Math.abs(a.x - b.x) <= e && Math.abs(a.y - b.y) <= e;
const boxesTouch = (a, b) => !(a.maxX < b.minX || b.maxX < a.minX || a.maxY < b.minY || b.maxY < a.minY);

// The curve between times `from` and `to`. Original: Ymb.
function curveRange(v, from, to) {
  if (from > 0) v = splitCurve(v, from)[1];
  if (to < 1) v = splitCurve(v, (to - from) / (1 - from))[0];
  return v;
}

// A shape to ask whether points lie inside: the contours that enclose
// something (not a straight line that is a path of zero area), with a curve
// by curve winding test. Original: Pmb.
function makeRegion(contours, bounds) {
  const e = Math.max(1, bounds.width, bounds.height) * 1e-10;
  const kept = contours.filter(c => segmentCount(c) >= 2 && (Math.abs(signedArea(c)) > e * e || bends(c, e))).map(c => {
    const s = c.segments, k = s.length - 6, x = s[k] ?? 0, y = s[k + 1] ?? 0;
    return {
      curves: Array.from({length: curveCount(c)}, (_, i) => {
        const v = curveValues(c, i);
        return {values: v, minY: Math.min(v[1], v[3], v[5], v[7]), maxX: Math.max(v[0], v[2], v[4], v[6]), maxY: Math.max(v[1], v[3], v[5], v[7])};
      }),
      // The straight line closing an open contour.
      closing: c.closed || x === (s[0] ?? 0) && y === (s[1] ?? 0) ? undefined : [x, y, x, y, s[0] ?? 0, s[1] ?? 0, s[0] ?? 0, s[1] ?? 0]
    };
  });
  const right = bounds.x + bounds.width, bottom = bounds.y + bounds.height;
  return {
    contours,
    contains(p) {
      if (p.x < bounds.x - e || p.x > right + e || p.y < bounds.y - e || p.y > bottom + e) return false;
      let w = 0;
      for (const c of kept) {
        for (const curve of c.curves) {
          if (p.y < curve.minY - e || p.y > curve.maxY + e || p.x > curve.maxX + e) continue;
          const r = winding(curve.values, p, e);
          if (r.on) return true;
          w += r.winding;
        }
        if (c.closing) {
          const r = winding(c.closing, p, e);
          if (r.on) return true;
          w += r.winding;
        }
      }
      return w !== 0;
    }
  };
}

const EMPTY_REGION = {contours: [], contains: () => false};

// The curves of contours, each with its bounds and the times it is to be cut
// at (the ends to begin with). An open contour also gets the line back to its
// start unless `open`. Original: Qmb.
function curvePieces(contours, closeOpen = true) {
  const out = [];
  contours.forEach((c, subpathIndex) => {
    if (!c || segmentCount(c) < 2) return;
    const n = curveCount(c);
    for (let curveIndex = 0; curveIndex < n; curveIndex++) {
      const v = curveValues(c, curveIndex);
      out.push({subpathIndex, curveIndex, values: v, bounds: box(v), cuts: [0, 1]});
    }
    if (closeOpen && !c.closed) {
      const s = c.segments, k = (segmentCount(c) - 1) * 6, x = s[k] ?? 0, y = s[k + 1] ?? 0, x0 = s[0] ?? 0, y0 = s[1] ?? 0;
      if (x !== x0 || y !== y0) {
        out.push({subpathIndex, curveIndex: n, values: [x, y, x, y, x0, y0, x0, y0],
                  bounds: {minX: Math.min(x, x0), minY: Math.min(y, y0), maxX: Math.max(x, x0), maxY: Math.max(y, y0)}, cuts: [0, 1]});
      }
    }
  });
  return out;
}

// Notes that a curve is to be cut at time t. Original: Wmb.
function addCut(cuts, t) {
  t = clamp01(t);
  cuts.some(c => Math.abs(c - t) <= 1e-8) || cuts.push(t);
}

// Whether two curves of one contour only meet where they join. Original: hnb.
function joined(a, b, t1, t2) {
  if (a.subpathIndex !== b.subpathIndex || !(t1 <= 1e-8 || t1 >= .99999999) || !(t2 <= 1e-8 || t2 >= .99999999)) return false;
  return near(t1 < .5 ? startOf(a.values) : endOf(a.values), t2 < .5 ? startOf(b.values) : endOf(b.values), 1e-8);
}

// Cuts the curves of one path where they cross themselves. Original: Rmb.
function cutAtSelfCrossings(pieces) {
  const sorted = [...pieces].sort((a, b) => a.bounds.minX - b.bounds.minX);
  for (let i = 0; i < sorted.length; i++) {
    const a = sorted[i];
    for (let j = i + 1; j < sorted.length; j++) {
      const b = sorted[j];
      if (b.bounds.minX > a.bounds.maxX) break;
      if (!boxesTouch(a.bounds, b.bounds)) continue;
      for (const hit of curveIntersections(a.values, b.values)) {
        if (joined(a, b, hit.t1, hit.t2) || !hit.overlap && !meetAtAngle(a.values, hit.t1, b.values, hit.t2)) continue;
        addCut(a.cuts, hit.t1);
        addCut(b.cuts, hit.t2);
      }
    }
  }
}

// Calls fn(a, b) for each curve of `as` and `bs` whose bounds touch. Original: Xmb.
function forTouchingPairs(as, bs, fn) {
  const sortedA = [...as].sort((a, b) => a.bounds.minX - b.bounds.minX), sortedB = [...bs].sort((a, b) => a.bounds.minX - b.bounds.minX);
  let start = 0;
  for (const a of sortedA) {
    while ((sortedB[start]?.bounds.maxX ?? Infinity) < a.bounds.minX) start++;
    for (let j = start; j < sortedB.length; j++) {
      const b = sortedB[j];
      if (!b || b.bounds.minX > a.bounds.maxX) break;
      boxesTouch(a.bounds, b.bounds) && fn(a, b);
    }
  }
}

// Cuts the curves of two paths where they meet. Original: jnb.
function cutAtCrossings(as, bs) {
  forTouchingPairs(as, bs, (a, b) => {
    for (const hit of curveIntersections(a.values, b.values)) {
      if (hit.overlap || meetAtAngle(a.values, hit.t1, b.values, hit.t2)) {
        addCut(a.cuts, hit.t1);
        addCut(b.cuts, hit.t2);
      }
    }
  });
}

// The parts of the curves between their cuts. Original: Umb.
function cutPieces(pieces) {
  const out = [];
  for (const p of pieces) {
    p.cuts.sort((a, b) => a - b);
    for (let i = 1; i < p.cuts.length; i++) {
      const from = p.cuts[i - 1] ?? 0, to = p.cuts[i] ?? 1;
      to - from <= 1e-10 || out.push({values: curveRange(p.values, from, to), used: false});
    }
  }
  return out;
}

// Whether a point is in the result of `operation` on regions a and b.
// Original: pnb.
function inResult(a, b, operation, p) {
  const inA = a.contains(p), inB = b.contains(p);
  return operation === 'unite' ? inA || inB : inA && !inB;
}

// The piece, turned to run with the result on its left, if it is on the
// result's boundary: a point just to each side of its middle is inside on one
// side only. Original: anb.
function oriented(piece, a, b, operation, probe) {
  const v = piece.values, mid = pointAtTime(v, .5);
  let d = derivativeAtTime(v, .5);
  d.length === 0 && (d = derivativeAtTime(v, .25));
  d.length === 0 && (d = derivativeAtTime(v, .75));
  d.length === 0 && (d = pointAtTime(v, 1).subtract(pointAtTime(v, 0)));
  if (d.length === 0) return undefined;
  const normal = new Point(-d.y, d.x).normalize();
  for (const k of [1, 10, 100]) {
    const side = normal.normalize(probe * k), left = inResult(a, b, operation, mid.add(side));
    if (left !== inResult(a, b, operation, mid.subtract(side))) return {values: left ? v : reversedValues(v), used: false};
  }
}

// Whether a piece is a point. Original: cnb.
const isDot = (v, e) => Math.hypot(v[6] - v[0], v[7] - v[1]) <= e && Math.hypot(v[2] - v[0], v[3] - v[1]) <= e && Math.hypot(v[4] - v[0], v[5] - v[1]) <= e;

// Whether two pieces are the same curve, either way round. Original: enb.
const samePiece = (a, b, e) => sameValues(a, b, e) || sameValues(a, reversedValues(b), e);

// The pieces on the boundary of the result, each once. Original: Tmb.
function boundaryPieces(pieces, a, b, operation, probe, tolerance) {
  const out = [];
  for (const p of pieces) {
    const r = oriented(p, a, b, operation, probe);
    r && !isDot(r.values, tolerance) && (out.some(o => samePiece(o.values, r.values, tolerance)) || out.push(r));
  }
  return out;
}

// The direction of a piece leaving its start (or arriving at its end), from
// the first control point that is not on it. Original: xnb.
function pieceDirection(v, start) {
  const candidates = start
    ? [[v[2] - v[0], v[3] - v[1]], [v[4] - v[0], v[5] - v[1]], [v[6] - v[0], v[7] - v[1]]]
    : [[v[6] - v[4], v[7] - v[5]], [v[6] - v[2], v[7] - v[3]], [v[6] - v[0], v[7] - v[1]]];
  for (const [x, y] of candidates) {
    const p = new Point(x ?? 0, y ?? 0);
    if (p.length > 1e-14) return p.normalize();
  }
  return new Point(1, 0);
}

// A closed contour through the pieces, if it encloses something. Original: wnb.
function closeChain(chain, tolerance) {
  const first = chain[0]?.values;
  if (!first) return undefined;
  const s = new Float64Array(chain.length * 6);
  s[0] = first[0];
  s[1] = first[1];
  for (let i = 0; i < chain.length; i++) {
    const v = chain[i].values, at6 = i * 6, next = (i + 1) % chain.length, n6 = next * 6;
    s[at6 + 4] = v[2] - v[0];
    s[at6 + 5] = v[3] - v[1];
    if (next !== 0) { s[n6] = v[6]; s[n6 + 1] = v[7]; }
    s[n6 + 2] = v[4] - v[6];
    s[n6 + 3] = v[5] - v[7];
  }
  const c = contour(s, true);
  return Math.abs(signedArea(c)) > tolerance * tolerance ? c : undefined;
}

// Follows pieces end to end from `first` back to its start, trying at each
// joint the pieces that turn least first, and backtracking. Returns the
// pieces used and the contour. Original: snb.
function followChain(pieces, first, tolerance) {
  const origin = startOf(first.values), chain = [first], onChain = new Set(chain), options = [], taken = [];
  while (chain.length > 0) {
    const depth = chain.length - 1, last = chain[depth], end = endOf(last.values);
    if (near(end, origin, tolerance)) {
      const c = closeChain(chain, tolerance);
      if (c) return {pieces: chain, contour: c};
      onChain.delete(last);
      chain.pop();
      options.pop();
      taken.pop();
      continue;
    }
    let candidates = options[depth];
    if (!candidates) {
      const incoming = pieceDirection(last.values, false);
      candidates = pieces.filter(p => !p.used && !onChain.has(p) && near(startOf(p.values), end, tolerance)).map(p => {
        const out = pieceDirection(p.values, true), turn = Math.atan2(incoming.x * out.y - incoming.y * out.x, incoming.x * out.x + incoming.y * out.y);
        return {piece: p, turn: turn < 0 ? turn + Math.PI * 2 : turn};
      }).sort((a, b) => a.turn - b.turn).map(c => c.piece);
      options[depth] = candidates;
      taken[depth] = 0;
    }
    const i = taken[depth] ?? 0, next = candidates[i];
    if (next) {
      taken[depth] = i + 1;
      chain.push(next);
      onChain.add(next);
    } else {
      onChain.delete(last);
      chain.pop();
      options.pop();
      taken.pop();
    }
  }
}

// Closed contours out of the pieces. Original: Smb.
function chainPieces(pieces, tolerance) {
  const out = [];
  for (const p of pieces) {
    if (p.used) continue;
    const r = followChain(pieces, p, tolerance);
    if (r) {
      for (const used of r.pieces) used.used = true;
      out.push(r.contour);
    }
  }
  return out;
}

// An open contour through the curves. Original: fnb.
function openContourOf(curves) {
  const s = new Float64Array((curves.length + 1) * 6);
  curves.forEach((v, i) => {
    const a = i * 6, b = (i + 1) * 6;
    s[a] = v[0];
    s[a + 1] = v[1];
    s[a + 4] = v[2] - v[0];
    s[a + 5] = v[3] - v[1];
    s[b] = v[6];
    s[b + 1] = v[7];
    s[b + 2] = v[4] - v[6];
    s[b + 3] = v[5] - v[7];
  });
  return contour(s, false);
}

// The runs of kept curves, as open contours (a closed contour starts after a
// dropped curve). Original: Zmb.
function keptRuns(parts, closed) {
  if (parts.length === 0) return [];
  let list = [...parts];
  if (closed) {
    const dropped = list.findIndex(p => !p.keep);
    dropped >= 0 && (list = [...list.slice(dropped + 1), ...list.slice(0, dropped + 1)]);
  }
  const out = [];
  let run = [];
  for (const p of list) {
    if (p.keep) run.push(p.values);
    else if (run.length > 0) { out.push(openContourOf(run)); run = []; }
  }
  run.length > 0 && out.push(openContourOf(run));
  return out;
}

// Unite or subtract: the contours of the result. Original: Hnb.
function combine(a, b, operation) {
  if (!(b instanceof Unipath)) throw new TypeError(`Path ${operation} requires a Unipath`);
  const apart = a.closed && b.closed && !boundsTouch(a.bounds, b.bounds);
  if (apart && a.getCrossings(a).length === 0 && b.getCrossings(b).length === 0) {
    return operation === 'unite' ? fromContours([...a.contours, ...b.contours]) : a;
  }
  const ab = a.bounds, bb = b.bounds;
  const width = Math.max(ab.x + ab.width, bb.x + bb.width) - Math.min(ab.x, bb.x);
  const height = Math.max(ab.y + ab.height, bb.y + bb.height) - Math.min(ab.y, bb.y);
  const regionA = makeRegion(a.contours, a.bounds), regionB = makeRegion(b.contours, b.bounds);
  const piecesA = curvePieces(regionA.contours), piecesB = curvePieces(regionB.contours);
  cutAtSelfCrossings(piecesA);
  cutAtSelfCrossings(piecesB);
  cutAtCrossings(piecesA, piecesB);
  const size = Math.max(1, width, height), tolerance = size * 1e-8, probe = size * 1e-7;
  const contours = chainPieces(boundaryPieces([...cutPieces(piecesA), ...cutPieces(piecesB)], regionA, regionB, operation, probe, tolerance), tolerance);
  return contours.length === 0 ? new Unipath() : fromContours(contours);
}

// Subtracts a shape from a path without tracing the result: the path's
// curves are cut where `cuts` ({subpathIndex, curveIndex, time}) say, or
// where they meet the shape, and the parts outside the shape stay as open
// contours. This is how the eraser cuts a stroke. Original: $mb.
function cutOut(contours, region, cuts) {
  const regionPieces = cuts ? [] : curvePieces(region.contours, false), out = [];
  contours.forEach((c, i) => {
    if (!c) return;
    const n = segmentCount(c);
    if (n < 2) {
      const p = {x: c.segments[0] ?? 0, y: c.segments[1] ?? 0};
      n !== 1 || region.contains(p) || out.push(c);
      return;
    }
    const pieces = curvePieces([c], false);
    if (cuts) {
      for (const cut of cuts) if (cut.subpathIndex === i) pieces[cut.curveIndex] && addCut(pieces[cut.curveIndex].cuts, cut.time);
    } else {
      forTouchingPairs(pieces, regionPieces, (a, b) => { for (const hit of curveIntersections(a.values, b.values)) addCut(a.cuts, hit.t1); });
    }
    const parts = [];
    for (const p of pieces) {
      p.cuts.sort((a, b) => a - b);
      for (let k = 1; k < p.cuts.length; k++) {
        const from = p.cuts[k - 1] ?? 0, to = p.cuts[k] ?? 1;
        if (to - from <= 1e-10) continue;
        const values = curveRange(p.values, from, to);
        parts.push({values, keep: !region.contains(pointAtTime(values, .5))});
      }
    }
    parts.length > 0 && parts.every(p => p.keep) ? out.push(c) : out.push(...keptRuns(parts, c.closed));
  });
  return out;
}

// Splits crossing curves of a shape's contours and chains them again, so a
// self-crossing outline becomes a clean one (an offset's loops go). Original: Vmb.
function resolveCrossings(region, bounds) {
  const pieces = curvePieces(region.contours);
  cutAtSelfCrossings(pieces);
  const size = Math.max(1, bounds.width, bounds.height), tolerance = size * 1e-8, probe = size * 1e-7;
  return chainPieces(boundaryPieces(cutPieces(pieces), region, EMPTY_REGION, 'unite', probe, tolerance), tolerance);
}

// ---- Offsetting

// Vectors as {x, y}. Original: ev (length), cob (add), fv (subtract), aob
// (scale), dob (project), gob (dot), eob (cross), pob (set the length).
const vlen = a => Math.hypot(a.x, a.y);
const vadd = (a, b) => ({x: a.x + b.x, y: a.y + b.y});
const vsub = (a, b) => ({x: a.x - b.x, y: a.y - b.y});
const vscale = (a, k) => ({x: a.x * k, y: a.y * k});
const vdot = (a, b) => a.x * b.x + a.y * b.y;
const vcross = (a, b) => a.x * b.y - a.y * b.x;
const vproject = (a, b) => { const l = vdot(b, b); return l === 0 ? {x: 0, y: 0} : vscale(b, vdot(a, b) / l); };
const vlength = (a, l) => { const n = vlen(a); return n === 0 ? {x: 0, y: 0} : vscale(a, l / n); };
// The normal to the right of a direction, `distance` long. Original: bob.
const rightNormal = (d, distance) => { const v = vlength(d, distance); return {x: v.y, y: -v.x}; };
// A straight cubic between two points. Original: oob.
const lineCurve = (a, b) => [a.x, a.y, a.x, a.y, b.x, b.y, b.x, b.y];

// The curves of a contour. Original: Qnb.
const contourCurves = c => Array.from({length: curveCount(c)}, (_, i) => curveValues(c, i));

// The unit direction at the start (or end) of a curve. Original: Tnb.
function endDirection(v, start) {
  const candidates = start
    ? [{x: v[2] - v[0], y: v[3] - v[1]}, {x: v[4] - v[0], y: v[5] - v[1]}, {x: v[6] - v[0], y: v[7] - v[1]}]
    : [{x: v[6] - v[4], y: v[7] - v[5]}, {x: v[6] - v[2], y: v[7] - v[3]}, {x: v[6] - v[0], y: v[7] - v[1]}];
  return vlength(candidates.find(d => vlen(d) > 1e-14) ?? {x: 1, y: 0}, 1);
}

// The options of offset and expandStroke. Original: Enb, Xnb.
function offsetOptions(o) {
  const join = o.join ?? 'miter';
  if (join !== 'miter' && join !== 'round' && join !== 'bevel') throw new TypeError(`Unknown offset join '${join}'`);
  const miterLimit = o.miterLimit ?? o.limit ?? 10;
  if (!Number.isFinite(miterLimit) || miterLimit <= 0) throw new RangeError('Miter limit must be a finite positive number');
  return {join, miterLimit};
}

function checkOffset(distance, o) {
  if (!Number.isFinite(distance)) throw new TypeError('Offset distance must be finite');
  offsetOptions(o);
  if (o.cap !== undefined && o.cap !== 'butt' && o.cap !== 'round' && o.cap !== 'square') throw new TypeError(`Unknown stroke cap '${o.cap}'`);
}

// A contour with the points that coincide merged (their handles from the
// first's in and the last's out). Original: Fnb.
function mergeCoincident(c) {
  const n = segmentCount(c);
  if (n < 2) return c;
  const s = c.segments;
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (let i = 0; i < n; i++) {
    const x = s[i * 6] ?? 0, y = s[i * 6 + 1] ?? 0;
    x0 = Math.min(x0, x); y0 = Math.min(y0, y); x1 = Math.max(x1, x); y1 = Math.max(y1, y);
  }
  const e = Math.max(1, x1 - x0, y1 - y0) * 1e-12, groups = [];
  const apart = (i, j) => Math.hypot((s[i * 6] ?? 0) - (s[j * 6] ?? 0), (s[i * 6 + 1] ?? 0) - (s[j * 6 + 1] ?? 0)) > e;
  for (let i = 0; i < n; i++) {
    const g = groups[groups.length - 1], last = g?.[g.length - 1];
    g && last !== undefined && !apart(i, last) ? g.push(i) : groups.push([i]);
  }
  if (c.closed && groups.length > 1) {
    const first = groups[0], last = groups[groups.length - 1];
    if (!apart(first[0] ?? 0, last[last.length - 1] ?? 0)) { groups[0] = [...last, ...first]; groups.pop(); }
  }
  if (groups.length === n) return c;
  const out = new Float64Array(groups.length * 6);
  groups.forEach((g, i) => {
    const a = (g[0] ?? 0) * 6, b = (g[g.length - 1] ?? g[0] ?? 0) * 6, k = i * 6;
    out.set([s[a] ?? 0, s[a + 1] ?? 0, s[a + 2] ?? 0, s[a + 3] ?? 0, s[b + 4] ?? 0, s[b + 5] ?? 0], k);
  });
  return contour(out, c.closed);
}

// A contour from curves that follow each other, merging straight runs.
// Original: Nnb, rob, sob.
function contourOfCurves(curves, closed) {
  if (curves.length === 0) return contour(new Float64Array(), closed);
  const list = [];
  const isStraightLine = v => {
    const a = startOf(v), chord = vsub(endOf(v), a), scale = Math.max(1, vlen(chord));
    return vlen(chord) > scale * 1e-12 && Math.abs(vcross(chord, vsub({x: v[2], y: v[3]}, a))) <= scale * scale * 1e-10
      && Math.abs(vcross(chord, vsub({x: v[4], y: v[5]}, a))) <= scale * scale * 1e-10;
  };
  const continues = (p, q) => {
    if (!isStraightLine(p) || !isStraightLine(q)) return false;
    const c1 = vsub(endOf(p), startOf(p)), c2 = vsub(endOf(q), startOf(q)), scale = Math.max(1, vlen(c1), vlen(c2));
    return vlen(vsub(endOf(p), startOf(q))) <= scale * 1e-10 && Math.abs(vcross(c1, c2)) <= scale * scale * 1e-10 && vdot(c1, c2) > 0;
  };
  for (const v of curves) {
    const curve = isStraightLine(v) ? lineCurve(startOf(v), endOf(v)) : v, last = list[list.length - 1];
    last && continues(last, curve) ? list[list.length - 1] = lineCurve(startOf(last), endOf(curve)) : list.push(curve);
  }
  while (closed && list.length > 1 && continues(list[list.length - 1], list[0])) {
    list[0] = lineCurve(startOf(list[list.length - 1]), endOf(list[0]));
    list.pop();
  }
  const count = closed ? list.length : list.length + 1, s = new Float64Array(count * 6);
  list.forEach((v, i) => {
    const a = i * 6, b = (closed ? (i + 1) % count : i + 1) * 6;
    s[a] = v[0];
    s[a + 1] = v[1];
    s[a + 4] = v[2] - v[0];
    s[a + 5] = v[3] - v[1];
    s[b] = v[6];
    s[b + 1] = v[7];
    s[b + 2] = v[4] - v[6];
    s[b + 3] = v[5] - v[7];
  });
  return contour(s, closed);
}

// A curve moved sideways by `distance`, approximated by one cubic. Original: Ynb.
function shiftCurve(v, distance, last) {
  const start = rightNormal(endDirection(v, true), distance), end = rightNormal(endDirection(v, last), distance);
  let inner = {x: v[4] - v[2], y: v[5] - v[3]};
  vlen(inner) <= 1e-14 && (inner = endDirection(v, true));
  const mid = rightNormal(inner, distance), x0 = v[0] + start.x, y0 = v[1] + start.y, x1 = v[6] + end.x, y1 = v[7] + end.y;
  const tail = last ? {x: 0, y: 0} : {x: v[4] - v[6] + (mid.x - end.x) / 2, y: v[5] - v[7] + (mid.y - end.y) / 2};
  return [x0, y0, x0 + (v[2] - v[0] + (mid.x - start.x) / 2), y0 + (v[3] - v[1] + (mid.y - start.y) / 2), x1 + tail.x, y1 + tail.y, x1, y1];
}

// A curve moved sideways, as several curves when one is not close enough
// (its middle must be within a tenth of the distance, or 1, of right).
// Original: Lnb.
function offsetCurve(v, distance, depth = 0, last = false) {
  const moved = shiftCurve(v, distance, last);
  if (depth >= 10 || distance === 0) return [moved];
  const a = pointAtTime(v, .5), b = pointAtTime(moved, .5);
  if (Math.abs(a.getDistance(b) - Math.abs(distance)) <= Math.min(Math.abs(distance) / 10, 1)) return [moved];
  const [first, second] = splitCurve(v, .5), left = offsetCurve(first, distance, depth + 1), right = offsetCurve(second, distance, depth + 1, last);
  smoothJoin(left, right, endDirection(first, false));
  return [...left, ...right];
}

// Where a stroke ends, the offset of the last curve's tip: the middle of the
// two sides' offsets. Original: Onb.
function offsetTip(v, distance, depth = 0) {
  const moved = shiftCurve(v, distance, true);
  if (depth < 10 && distance !== 0) {
    const a = pointAtTime(v, .5), b = pointAtTime(moved, .5);
    if (Math.abs(a.getDistance(b) - Math.abs(distance)) > Math.min(Math.abs(distance) / 10, 1)) return offsetTip(splitCurve(v, .5)[1], distance, depth + 1);
  }
  let inner = {x: v[4] - v[2], y: v[5] - v[3]};
  vlen(inner) <= 1e-14 && (inner = endDirection(v, true));
  return vscale(vsub(rightNormal(inner, distance), rightNormal(endDirection(v, true), distance)), .5);
}

// Joins two runs of offset curves of a smooth point: their ends meet at the
// middle, their handles lie along the tangent. Original: $nb.
function smoothJoin(left, right, tangent) {
  const i = left.length - 1, a = left[i], b = right[0];
  if (!a || !b) return;
  const mid = vscale(vadd(endOf(a), startOf(b)), .5);
  const back = vproject({x: a[4] - a[6], y: a[5] - a[7]}, tangent), forward = vproject({x: b[2] - b[0], y: b[3] - b[1]}, tangent);
  left[i] = [a[0], a[1], a[2], a[3], mid.x + back.x, mid.y + back.y, mid.x, mid.y];
  right[0] = [mid.x, mid.y, mid.x + forward.x, mid.y + forward.y, b[4], b[5], b[6], b[7]];
}

// The curves of an arc round `center` from angle `from` by `sweep`, in
// quarter turns. Original: qob.
function arcCurves(center, radius, from, sweep) {
  if (radius === 0 || sweep === 0) return [];
  const n = Math.max(1, Math.ceil(Math.abs(sweep) / (Math.PI / 2))), step = sweep / n, out = [];
  for (let i = 0; i < n; i++) {
    const a = from + i * step, b = a + step, k = 4 / 3 * Math.tan(step / 4);
    const x0 = center.x + radius * Math.cos(a), y0 = center.y + radius * Math.sin(a), x1 = center.x + radius * Math.cos(b), y1 = center.y + radius * Math.sin(b);
    out.push([x0, y0, x0 + -radius * Math.sin(a) * k, y0 + radius * Math.cos(a) * k, x1 - -radius * Math.sin(b) * k, y1 - radius * Math.cos(b) * k, x1, y1]);
  }
  return out;
}

// The round join between offset ends p and q round `center`. Original: lob.
function roundJoin(center, p, q) {
  const from = Math.atan2(p.y - center.y, p.x - center.x);
  let sweep = Math.atan2(q.y - center.y, q.x - center.x) - from;
  while (sweep <= -Math.PI) sweep += Math.PI * 2;
  while (sweep > Math.PI) sweep -= Math.PI * 2;
  return arcCurves(center, vlen(vsub(center, p)), from, sweep);
}

// Where two lines meet: the line from `a` along `da` and the line from `b`
// along `db`. Original: mob.
function lineMeeting(a, da, b, db) {
  const d = vcross(da, db);
  if (Math.abs(d) <= 1e-12) return undefined;
  const p = vadd(a, vscale(da, vcross(vsub(b, a), db) / d));
  return Number.isFinite(p.x) && Number.isFinite(p.y) ? p : undefined;
}

// The curves joining offset end `p` to the next offset curve's start `q`,
// round `corner`. Original: Mnb. `before` and `after` are the runs of offset
// curves, adjusted in place where they cross or run smooth.
function offsetJoin(before, after, corner, distance, opts, curveBefore, curveAfter) {
  const i = before.length - 1, a = before[i], b = after[0];
  if (!a || !b) return [];
  const t1 = endDirection(curveBefore, false), t2 = endDirection(curveAfter, true);
  if (Math.abs(vcross(t1, t2)) <= 1e-7 && vdot(t1, t2) > 0) { smoothJoin(before, after, t1); return []; }
  const p = endOf(a), q = startOf(b), e = Math.max(1e-10, Math.abs(distance) * 1e-9);
  if (vlen(vsub(p, q)) <= e) return [];
  const cross = curveIntersections(a, b).filter(h => !h.overlap).sort((x, y) => 1 - x.t1 + x.t2 - (1 - y.t1 + y.t2))[0];
  if (cross) {
    before[i] = trimCurve(a, 0, cross.t1);
    after[0] = trimCurve(b, cross.t2, 1);
    return [];
  }
  if (opts.join === 'round') return roundJoin(corner, p, q);
  if (opts.join === 'miter') {
    const tip = lineMeeting(p, endDirection(a, false), q, endDirection(b, true));
    if (tip && Math.max(vlen(vsub(tip, p)), vlen(vsub(tip, q))) < Math.abs(distance) * opts.miterLimit) {
      const out = [];
      vlen(vsub(p, tip)) <= e || out.push(lineCurve(p, tip));
      vlen(vsub(tip, q)) <= e || out.push(lineCurve(tip, q));
      return out;
    }
  }
  return [lineCurve(p, q)];
}

// A curve from time `from` to `to`. Original: kob.
function trimCurve(v, from, to) {
  if (from <= 0 && to >= 1) return v;
  from > 0 && (v = splitCurve(v, from)[1]);
  to < 1 && (v = splitCurve(v, (to - from) / (1 - from))[0]);
  return v;
}

// A contour moved sideways by `distance` (to the right of its direction when
// positive, the way the contour runs; a closed contour that runs the other
// way is flipped to match), joining at the corners. Original: Pnb.
function offsetContour(c, distance, opts) {
  opts = offsetOptions(opts);
  if (segmentCount(c) < 2 || distance === 0) return c;
  const merged = mergeCoincident(c), d = merged.closed && signedArea(merged) < 0 ? -distance : distance;
  const curves = contourCurves(merged);
  const moved = curves.map((v, i) => offsetCurve(v, d, 0, !merged.closed && i === curves.length - 1));
  const joins = moved.map(() => []);
  const count = merged.closed ? moved.length : moved.length - 1;
  for (let i = 0; i < count; i++) {
    const j = (i + 1) % moved.length, before = moved[i], after = moved[j], k = j * 6;
    if (!before || !after) continue;
    joins[i] = offsetJoin(before, after, {x: merged.segments[k] ?? 0, y: merged.segments[k + 1] ?? 0}, d, opts, curves[i], curves[j]);
  }
  const chain = [];
  moved.forEach((run, i) => chain.push(...run, ...(joins[i] ?? [])));
  const out = contourOfCurves(chain, merged.closed);
  const lastCurve = curves[curves.length - 1];
  if (!merged.closed && segmentCount(out) > 0 && lastCurve) {
    const tip = offsetTip(lastCurve, d), s = new Float64Array(out.segments), k = (segmentCount(out) - 1) * 6, m = (segmentCount(merged) - 1) * 6;
    s[k + 4] = tip.x + (merged.segments[m + 4] ?? 0);
    s[k + 5] = tip.y + (merged.segments[m + 5] ?? 0);
    return contour(s, false);
  }
  return out;
}

// The cap at the end of a stroke from `from` to `to`, facing `direction`.
// Original: Unb.
function strokeCap(from, to, direction, distance, cap, flat) {
  if (cap === 'round') {
    const apex = vadd(vscale(vadd(from, to), .5), vlength(direction, distance)), m = 2 * vcross(vsub(apex, from), vsub(to, from));
    if (Math.abs(m) <= 1e-12) return [lineCurve(from, to)];
    const a = vdot(from, from), b = vdot(apex, apex), c = vdot(to, to);
    const center = {x: (a * (apex.y - to.y) + b * (to.y - from.y) + c * (from.y - apex.y)) / m, y: (a * (to.x - apex.x) + b * (from.x - to.x) + c * (apex.x - from.x)) / m};
    const start = Math.atan2(from.y - center.y, from.x - center.x);
    let toAngle = Math.atan2(to.y - center.y, to.x - center.x) - start, apexAngle = Math.atan2(apex.y - center.y, apex.x - center.x) - start;
    while (toAngle < 0) toAngle += Math.PI * 2;
    while (apexAngle < 0) apexAngle += Math.PI * 2;
    return arcCurves(center, vlen(vsub(center, from)), start, apexAngle <= toAngle ? toAngle : toAngle - Math.PI * 2);
  }
  if (cap === 'square') {
    const push = vlength(direction, distance), a = vadd(from, push), b = vadd(to, push);
    return [lineCurve(from, a), lineCurve(a, b), lineCurve(b, to)];
  }
  return [[from.x, from.y, from.x + flat.from.x, from.y + flat.from.y, to.x + flat.to.x, to.y + flat.to.y, to.x, to.y]];
}

// An open contour's stroke as a closed outline: its two offsets joined by
// caps. Original: Wnb.
function expandOpenStroke(c, distance, opts) {
  if (c.closed) throw new TypeError('Open stroke expansion requires an open contour');
  if (segmentCount(c) < 2 || distance === 0) return undefined;
  distance = Math.abs(distance);
  const left = offsetContour(c, distance, opts), right = offsetContour(c, -distance, opts), l = contourCurves(left), r = contourCurves(right);
  if (l.length === 0 || r.length === 0) return undefined;
  const leftStart = startOf(l[0]), leftEnd = endOf(l[l.length - 1]), rightStart = startOf(r[0]), rightEnd = endOf(r[r.length - 1]);
  const centre = contourCurves(c), startDirection = endDirection(centre[0], true), endDirectionOut = endDirection(centre[centre.length - 1], false);
  const cap = opts.cap ?? 'butt', lastL = (segmentCount(left) - 1) * 6, lastR = (segmentCount(right) - 1) * 6;
  const endFlat = {from: {x: left.segments[lastL + 4] ?? 0, y: left.segments[lastL + 5] ?? 0}, to: {x: right.segments[lastR + 4] ?? 0, y: right.segments[lastR + 5] ?? 0}};
  const startFlat = {from: {x: right.segments[2] ?? 0, y: right.segments[3] ?? 0}, to: {x: left.segments[2] ?? 0, y: left.segments[3] ?? 0}};
  return contourOfCurves([...l, ...strokeCap(leftEnd, rightEnd, endDirectionOut, distance, cap, endFlat),
                          ...[...r].reverse().map(reversedValues),
                          ...strokeCap(rightStart, leftStart, {x: -startDirection.x, y: -startDirection.y}, distance, cap, startFlat)], true);
}

// Whether a closed contour can be moved inwards by `distance` and leave
// something: a point inside it is further than that from the outline.
// Original: gpb.
function canInset(c, distance) {
  const p = fromContours([c]), b = p.bounds, e = Math.max(1, b.width, b.height) * 1e-8;
  if (distance + e >= Math.min(b.width, b.height) / 2) return false;
  const depth = q => p.contains(q) ? p.getNearestLocation(q)?.distance ?? -Infinity : -Infinity;
  if (depth({x: b.x + b.width / 2, y: b.y + b.height / 2}) > distance + e) return true;
  const grid = [];
  for (let i = 1; i < 8; i++) {
    for (let j = 1; j < 8; j++) {
      const q = {x: b.x + b.width * i / 8, y: b.y + b.height * j / 8}, d = depth(q);
      if (d > distance + e) return true;
      d > 0 && grid.push({point: q, depth: d});
    }
  }
  grid.sort((x, y) => y.depth - x.depth);
  // Climbs from the deepest sample points towards the deepest spot nearby.
  for (const start of grid.slice(0, 8)) {
    let q = start.point, best = start.depth, dx = b.width / 4, dy = b.height / 4;
    for (let step = 0; step < 40 && Math.max(dx, dy) > e; step++) {
      let next = q, nextDepth = best;
      for (const i of [-1, 0, 1]) {
        for (const j of [-1, 0, 1]) {
          if (i === 0 && j === 0) continue;
          const cand = {x: q.x + dx * i, y: q.y + dy * j}, d = depth(cand);
          if (d > nextDepth) { next = cand; nextDepth = d; }
        }
      }
      if (nextDepth > distance + e) return true;
      if (next === q) { dx /= 2; dy /= 2; } else { q = next; best = nextDepth; }
    }
  }
  return false;
}
