// Estimating how long a list of ops takes to draw, so the renderer can spread
// redraw work across frames. Per-op costs (microseconds) are measured once per
// browser/device by a short benchmark and cached in localStorage.
import {isAnimatedImage} from './images.js';
import {OP} from './ops.js';

const STORAGE_KEY = 'unidraw-calibration';

function loadCachedCosts() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return null;
    const cached = JSON.parse(raw);
    return cached.version !== 1 || cached.userAgent !== navigator.userAgent || cached.devicePixelRatio !== window.devicePixelRatio
      ? null : cached.costs;
  } catch {
    return null;
  }
}

const sixteenSegments = ctx => {
  ctx.moveTo(10, 10); ctx.lineTo(30, 10); ctx.lineTo(50, 10); ctx.lineTo(50, 30); ctx.lineTo(50, 50);
  ctx.lineTo(30, 50); ctx.lineTo(10, 50); ctx.lineTo(10, 30); ctx.lineTo(15, 15); ctx.lineTo(35, 15);
  ctx.lineTo(45, 25); ctx.lineTo(45, 45); ctx.lineTo(35, 45); ctx.lineTo(15, 45); ctx.lineTo(15, 25);
  ctx.closePath();
};

function redSquareCanvas() {
  const canvas = new OffscreenCanvas(64, 64);
  const ctx = canvas.getContext('2d');
  if (!ctx) throw Error('Failed to get canvas 2D context');
  ctx.fillStyle = 'red';
  ctx.fillRect(0, 0, 64, 64);
  return canvas;
}

// Each benchmark sets up and returns the operation to time. Order matters:
// deriveCosts reads the results by position.
function benchmarks() {
  return [
    {name: 'fillRect', run: ctx => () => ctx.fillRect(10, 10, 50, 50)},
    {name: 'strokeRect', run: ctx => () => ctx.strokeRect(10, 10, 50, 50)},
    {name: 'clearRect', run: ctx => () => ctx.clearRect(10, 10, 50, 50)},
    {name: 'fillText(5)', run: ctx => { ctx.font = '16px sans-serif'; return () => ctx.fillText('Hello', 10, 30); }},
    {name: 'fillText(50)', run: ctx => { ctx.font = '16px sans-serif'; return () => ctx.fillText('Hello World, this is a long text for benchmarkin!!', 10, 30); }},
    {name: 'strokeText(5)', run: ctx => { ctx.font = '16px sans-serif'; return () => ctx.strokeText('Hello', 10, 30); }},
    {name: 'fill(4seg)', run: ctx => () => { ctx.beginPath(); ctx.rect(10, 10, 50, 50); ctx.fill(); }},
    {name: 'fill(16seg)', run: ctx => () => { ctx.beginPath(); sixteenSegments(ctx); ctx.fill(); }},
    {name: 'stroke(4seg)', run: ctx => () => { ctx.beginPath(); ctx.rect(10, 10, 50, 50); ctx.stroke(); }},
    {name: 'stroke(16seg)', run: ctx => () => { ctx.beginPath(); sixteenSegments(ctx); ctx.stroke(); }},
    {name: 'drawImage', run: (ctx, canvas) => { const img = redSquareCanvas(); const c = canvas.getContext('2d'); return () => c.drawImage(img, 10, 10); }},
    {name: 'drawImageScaled', run: (ctx, canvas) => { const img = redSquareCanvas(); const c = canvas.getContext('2d'); return () => c.drawImage(img, 10, 10, 128, 128); }},
    {name: 'clip', run: ctx => () => { ctx.save(); ctx.beginPath(); ctx.rect(10, 10, 50, 50); ctx.clip(); ctx.restore(); }},
    {name: 'fillRect+shadow', run: ctx => () => {
      ctx.save(); ctx.shadowBlur = 10; ctx.shadowColor = 'rgba(0,0,0,0.5)'; ctx.shadowOffsetX = 4; ctx.shadowOffsetY = 4;
      ctx.fillRect(10, 10, 50, 50); ctx.restore();
    }},
    {name: 'spriteOverhead', run: ctx => () => { ctx.save(); ctx.beginPath(); ctx.rect(0, 0, 512, 512); ctx.clip(); ctx.translate(100, 100); ctx.restore(); }},
    {name: 'tileComposite', run: () => {
      const tile = new OffscreenCanvas(512, 512), t = tile.getContext('2d');
      if (!t) throw Error('Failed to get canvas 2D context');
      t.fillStyle = 'blue';
      t.fillRect(0, 0, 512, 512);
      const target = new OffscreenCanvas(512, 512).getContext('2d');
      if (!target) throw Error('Failed to get canvas 2D context');
      return () => target.drawImage(tile, 0, 0);
    }}
  ];
}

/** Average microseconds per call of `benchmark`, run for about `ms`. */
function time(benchmark, ms) {
  const canvas = new OffscreenCanvas(512, 512), ctx = canvas.getContext('2d');
  if (!ctx) throw Error('Failed to get canvas 2D context');
  const op = benchmark.run(ctx, canvas);
  for (let i = 0; i < 10; i++) op();
  const fallback = ms * 1000;
  let count = 0;
  const start = performance.now();
  for (const end = start + ms; performance.now() < end;) { op(); count++; }
  const elapsed = (performance.now() - start) * 1000;
  return count > 0 ? elapsed / count : fallback;
}

function deriveCosts(results) {
  const [fillRect, strokeRect, clearRect, fillText5, fillText50, strokeText, fill4, fill16, stroke4, stroke16,
    drawImage, drawImageScaled, clip, shadowedFillRect, spriteOverhead, tileComposite] = results;
  return {
    fillRect, strokeRect, clearRect,
    fillText: fillText5,
    strokeText,
    perExtraChar: Math.max(0, (fillText50 - fillText5) / 45),
    fill: fill4,
    stroke: stroke4,
    perExtraFillSegment: Math.max(0, (fill16 - fill4) / 12),
    perExtraStrokeSegment: Math.max(0, (stroke16 - stroke4) / 12),
    drawImage,
    drawImageScaled,
    clip,
    shadowMultiplier: Math.max(1, shadowedFillRect / fillRect),
    tileComposite,
    spriteOverhead
  };
}

async function calibrate({durationMs = 5, perFrame = 3, log = false} = {}) {
  const tests = benchmarks();
  const results = [];
  for (let i = 0; i < tests.length; i += perFrame) {
    await new Promise(resolve => requestAnimationFrame(() => resolve()));
    const end = Math.min(i + perFrame, tests.length);
    for (let j = i; j < end; j++) if (tests[j]) results.push(time(tests[j], durationMs));
  }
  if (results.length !== 16) throw Error(`Expected 16 benchmark results, got ${results.length}`);
  const costs = deriveCosts(results);
  if (log) {
    console.log('[calibrate] results:');
    console.table(tests.map((t, i) => ({step: t.name, 'cost (us)': results[i]?.toFixed(2)})));
    console.log('[calibrate] derived costs:', costs);
  }
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      version: 1, userAgent: navigator.userAgent, devicePixelRatio: window.devicePixelRatio, costs
    }));
  } catch {}
  return costs;
}

/** Cached costs, or measured now (null if measuring fails). */
export async function loadCosts(opts = {}) {
  try {
    const cached = loadCachedCosts();
    if (cached) { if (opts.log) console.log('[calibrate] loaded from cache'); return cached; }
    return await calibrate(opts);
  } catch {
    return null;
  }
}

/** Re-measures, ignoring the cache. */
export async function recalibrate(opts = {}) {
  try {
    try { localStorage.removeItem(STORAGE_KEY); } catch {}
    return await calibrate(opts);
  } catch {
    return null;
  }
}

// A path-data string's segment count: its command letters (at least 4).
function pathSegments(d) {
  let n = 0;
  for (let i = 0; i < d.length; i++) {
    const c = d.charCodeAt(i);
    if ((c >= 65 && c <= 90) || (c >= 97 && c <= 122)) n++;
  }
  return Math.max(n, 4);
}

let segmentCounts; // path-building op -> segments it adds

/**
 * Estimated microseconds to draw `ops` with `costs`, or -1 when an animated
 * image is involved (it must be redrawn every frame anyway).
 */
export function estimateCost(ops, costs, images) {
  let total = 0, segments = 0, shadowed = false;
  const shadowStack = [];
  segmentCounts ||= new Map([[OP.MoveTo, 1], [OP.LineTo, 1], [OP.BezierCurveTo, 1], [OP.QuadraticCurveTo, 1],
    [OP.Arc, 4], [OP.ArcTo, 1], [OP.Ellipse, 4], [OP.Rect, 4], [OP.RoundRect, 8]]);
  const add = cost => { total += shadowed ? cost * costs.shadowMultiplier : cost; };
  for (const op of ops) {
    if (!op) continue;
    const kind = op[0];
    const adds = segmentCounts.get(kind);
    if (adds !== undefined) { segments += adds; continue; }
    switch (kind) {
      case OP.BeginPath: segments = 0; break;
      case OP.FillRect: add(costs.fillRect); break;
      case OP.StrokeRect: add(costs.strokeRect); break;
      case OP.ClearRect: total += costs.clearRect; break;
      case OP.FillText: add(costs.fillText + Math.max(0, op[1].length - 5) * costs.perExtraChar); break;
      case OP.StrokeText: add(costs.strokeText + Math.max(0, op[1].length - 5) * costs.perExtraChar); break;
      case OP.Fill:
        add(costs.fill + Math.max(0, Math.max(segments, 4) - 4) * costs.perExtraFillSegment);
        segments = 0;
        break;
      case OP.FillPath: add(costs.fill + Math.max(0, pathSegments(op[1]) - 4) * costs.perExtraFillSegment); break;
      case OP.Stroke: {
        let n;
        if (op[1]) n = pathSegments(op[1]); else { n = Math.max(segments, 4); segments = 0; }
        add(costs.stroke + Math.max(0, n - 4) * costs.perExtraStrokeSegment);
        break;
      }
      case OP.Clip: total += costs.clip; segments = 0; break;
      case OP.ClipPath: total += costs.clip; break;
      case OP.DrawImage: total += costs.drawImage; break;
      case OP.DrawImageURL:
        if (images && isAnimatedImage(images.get(op[1]))) return -1;
        total += costs.drawImage;
        break;
      case OP.DrawImageRect:
      case OP.DrawImageSourceRect: total += costs.drawImageScaled; break;
      case OP.DrawImageURLRect:
      case OP.DrawImageURLSourceRect:
        if (images && isAnimatedImage(images.get(op[1]))) return -1;
        total += costs.drawImageScaled;
        break;
      case OP.SetShadowBlur: shadowed = op[1] > 0; break;
      case OP.Save: shadowStack.push(shadowed); break;
      case OP.Restore: shadowed = shadowStack.pop() ?? false; break;
    }
  }
  return total;
}
