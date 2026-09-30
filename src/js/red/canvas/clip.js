// Clip shapes and z-order keys for sprites.
//
// A clip shape is a rect {x y width height}, an SVG path string, a Path-like
// {d x y}, or an array of those (intersected). null means "clipped away".
import {Path} from './path.js';
import {addPoints, intersectRects, rectsEqual} from './util.js';

export const isRectShape = s => s != null && typeof s === 'object' && !Array.isArray(s) && 'width' in s && 'height' in s;
const isPathShape = s => typeof s === 'string' || (s != null && typeof s === 'object' && !Array.isArray(s) && 'd' in s);

export const shapeList = s => (s == null ? [] : Array.isArray(s) ? s : [s]);
const fromList = list => (list.length === 0 ? null : list.length === 1 ? list[0] ?? null : list);

export const pathData = p => (typeof p === 'string' ? p : p.d);
export const pathX = p => (typeof p === 'string' ? 0 : p.x);
export const pathY = p => (typeof p === 'string' ? 0 : p.y);

/** `shape`, given relative to `rect`, in absolute coordinates. */
export const translateShape = (shape, rect) =>
  fromList(shapeList(shape).map(s =>
    isRectShape(s) ? addPoints(s, rect) : typeof s === 'string' ? new Path(s).translate(rect.x, rect.y) : s.translate(rect.x, rect.y)));

/** Intersection of two shapes: rects are intersected, paths are kept alongside. */
export function intersectShapes(a, b) {
  if (a == null || b == null) return null;
  const paths = [];
  let rect; // undefined: no rect seen; null: rects don't overlap
  for (const s of [...shapeList(a), ...shapeList(b)]) {
    if (isRectShape(s)) {
      rect = rect === undefined ? s : rect == null ? null : intersectRects(rect, s);
      if (rect == null) return null;
    } else paths.push(s);
  }
  return rect === undefined ? fromList(paths) : rect == null ? null : fromList([rect, ...paths]);
}

/** The rect bounding a shape's rect parts, or null. */
export function shapeBoundingRect(shape) {
  let rect;
  for (const s of shapeList(shape)) {
    if (isRectShape(s)) {
      rect = rect === undefined ? s : rect == null ? null : intersectRects(rect, s);
      if (rect == null) return null;
    }
  }
  return rect ?? null;
}

export function shapesEqual(a, b) {
  const as = shapeList(a), bs = shapeList(b);
  return as.length === bs.length && as.every((s, i) => {
    const t = bs[i];
    if (t == null) return false;
    if (isRectShape(s) && isRectShape(t)) return rectsEqual(s, t);
    if (isPathShape(s) && isPathShape(t)) return pathData(s) === pathData(t) && pathX(s) === pathX(t) && pathY(s) === pathY(t);
    return false;
  });
}

// ---------------------------------------------------------------------------
// z-order: a sprite's zIndex is a number, string, Bottom/Top, or an array of
// those compared lexicographically. Children sort as [parent's zIndex, Bottom,
// child's zIndex], so they draw right after their parent.

const Extreme = class Extreme {
  constructor(name) { this.name = name; }
  toString() { return this.name; }
}
export const Bottom = new Extreme('Bottom');
export const Top = new Extreme('Top');

function compareLists(a, b) {
  const n = Math.min(a.length, b.length);
  for (let i = 0; i < n; i++) {
    const c = compareZ(a[i], b[i]);
    if (c !== 0) return c;
  }
  return a.length < b.length ? -1 : a.length > b.length ? 1 : 0;
}

export function compareZ(a, b) {
  if (Array.isArray(a)) return Array.isArray(b) ? compareLists(a, b) : compareLists(a, [b]);
  if (Array.isArray(b)) return compareLists([a], b);
  if (a === Bottom) return b === Bottom ? 0 : -1;
  if (a === Top) return b === Top ? 0 : 1;
  if (b === Bottom) return 1;
  if (b === Top) return -1;
  return a < b ? -1 : a > b ? 1 : 0;
}
