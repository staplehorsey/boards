// Small helpers shared by the renderer.

export const now = () => (performance || Date).now();

export function createCanvas(width, height) {
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  return canvas;
}

export const lerp = (a, b, t) => a + (b - a) * t;

// Points {x y} and rects {x y width height}.
export const pointsEqual = (a, b) => a.x === b.x && a.y === b.y;
export const addPoints = (a, b) => ({...a, x: a.x + b.x, y: a.y + b.y});
export const lerpPoint = (a, b, t) => ({...a, x: lerp(a.x, b.x, t), y: lerp(a.y, b.y, t)});
export const sizesEqual = (a, b) => a && b && a.width === b.width && a.height === b.height;
export const rectsEqual = (a, b) => sizesEqual(a, b) && pointsEqual(a, b);
export const rectsIntersect = (a, b) =>
  a.x < b.x + b.width && a.x + a.width > b.x && a.y < b.y + b.height && a.y + a.height > b.y;
export const rectContainsPoint = (r, p) => p.x >= r.x && p.x < r.x + r.width && p.y >= r.y && p.y < r.y + r.height;
export const insetRect = (r, d) => ({x: r.x + d, y: r.y + d, width: r.width - d * 2, height: r.height - d * 2});
export const outsetRect = (r, d) => insetRect(r, -d);
export const rectCenter = r => ({x: r.x + r.width / 2, y: r.y + r.height / 2});

export function intersectRects(a, b) {
  const x = Math.max(a.x, b.x), y = Math.max(a.y, b.y);
  const width = Math.min(a.x + a.width, b.x + b.width) - x;
  const height = Math.min(a.y + a.height, b.y + b.height) - y;
  return width <= 0 || height <= 0 ? null : {x, y, width, height};
}

// Interpolates size about the centers.
export function lerpRect(a, b, t) {
  const ca = rectCenter(a), cb = rectCenter(b);
  const width = lerp(a.width, b.width, t), height = lerp(a.height, b.height, t);
  return {x: lerp(ca.x, cb.x, t) - width / 2, y: lerp(ca.y, cb.y, t) - height / 2, width, height};
}

export function unionRects(a, b) {
  const x = Math.min(a.x, b.x), y = Math.min(a.y, b.y);
  return {x, y, width: Math.max(a.x + a.width, b.x + b.width) - x, height: Math.max(a.y + a.height, b.y + b.height) - y};
}

// Bounds are {minX minY maxX maxY} (as stored in the spatial index).
export const boundsContainPoint = (b, p) => p.x >= b.minX && p.x <= b.maxX && p.y >= b.minY && p.y <= b.maxY;
