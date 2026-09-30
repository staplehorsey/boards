// Draw ops: drawing is recorded by a RecordingContext (a CanvasRenderingContext2D
// look-alike) as arrays like [OP.FillRect, x, y, w, h], then replayed onto real
// canvases with applyOps. Recording lets the renderer cache, tile, and cost ops.
import {setFont} from './fonts.js';
import {isAnimatedImage, isImageBitmap, isImageElement, isImageLoaded, whenImageLoads} from './images.js';
import {Path} from './path.js';
import {createCanvas} from './util.js';

export const OP_NAMES = ['ClearRect', 'FillRect', 'StrokeRect', 'FillText', 'StrokeText', 'SetLineWidth', 'SetLineCap',
  'SetLineJoin', 'SetMiterLimit', 'SetLineDash', 'SetLineDashOffset', 'SetFont', 'SetTextAlign', 'SetTextBaseline',
  'SetDirection', 'SetFillStyle', 'SetStrokeStyle', 'SetShadowBlur', 'SetShadowColor', 'SetShadowOffsetX',
  'SetShadowOffsetY', 'BeginPath', 'ClosePath', 'MoveTo', 'LineTo', 'BezierCurveTo', 'QuadraticCurveTo', 'Arc', 'ArcTo',
  'Ellipse', 'Rect', 'RoundRect', 'Fill', 'FillPath', 'Stroke', 'Clip', 'ClipPath', 'Rotate', 'Scale', 'Translate',
  'Transform', 'SetTransform', 'ResetTransform', 'SetGlobalAlpha', 'SetGlobalCompositeOperation', 'DrawImage',
  'DrawImageRect', 'DrawImageSourceRect', 'DrawImageURL', 'DrawImageURLRect', 'DrawImageURLSourceRect',
  'SetImageSmoothingEnabled', 'SetImageSmoothingQuality', 'Save', 'Restore'];

/** OP.FillRect === 1, etc. */
export const OP = Object.fromEntries(OP_NAMES.map((name, i) => [name, i]));

/** Readable op listing, e.g. "FillRect(0,0,10,10)", for debugging. */
export const describeOps = ops => ops.map(([op, ...args]) => `${OP_NAMES[op] || op}(${args.join(',')})`);

// ---------------------------------------------------------------------------
// Colors, gradients, patterns

/** A color-mapping function from a function, a Map-like, or a plain object (unknown colors pass through). */
export function colorMapFunction(colorMap) {
  if (!colorMap) return undefined;
  if (typeof colorMap === 'function') return colorMap;
  if ('get' in colorMap && typeof colorMap.get === 'function') return c => colorMap.get(c) ?? c;
  return c => colorMap[c] ?? c;
}

export const mapColor = (color, drawCtx) => drawCtx.mapColor?.(color) ?? color;

const GradientKind = {Linear: 0, Radial: 1, Conic: 2};

/** A gradient recorded for later creation on a real context. */
export const Gradient = class Gradient {
  constructor(kind, ...args) {
    this.kind = kind;
    this.args = args;
    this.stops = [];
  }
  addColorStop(offset, color) { this.stops.push([offset, color]); }
}

export const Pattern = class Pattern {
  constructor(image, repetition) {
    this.image = image;
    this.repetition = repetition;
  }
}

const isGradient = x => x != null && typeof x === 'object' && x.kind !== undefined && x.stops !== undefined;
const isPattern = x => x != null && typeof x === 'object' && x.image !== undefined && x.repetition !== undefined;

function createGradient(ctx, gradient, mapColorFn) {
  const {args, stops} = gradient;
  let g;
  switch (gradient.kind) {
    case GradientKind.Linear: g = ctx.createLinearGradient(...args); break;
    case GradientKind.Radial: g = ctx.createRadialGradient(...args); break;
    case GradientKind.Conic: g = ctx.createConicGradient(...args); break;
  }
  stops.forEach(([offset, color]) => g.addColorStop(offset, mapColorFn?.(color) ?? color));
  return g;
}

function toCanvasStyle(ctx, style, drawCtx) {
  if (isGradient(style)) return createGradient(ctx, style, drawCtx.mapColor);
  if (isPattern(style)) return ctx.createPattern(style.image, style.repetition) || undefined;
  return typeof style === 'string' ? mapColor(style, drawCtx) : style;
}

// ---------------------------------------------------------------------------
// Images in ops

// Images still loading draw a placeholder box (and a redraw is requested).
function drawImagePlaceholder(ctx, drawCtx, x, y, w, h) {
  if (drawCtx.imagePlaceholderBackgroundColor && w > 0 && h > 0) {
    ctx.save();
    ctx.fillStyle = mapColor(drawCtx.imagePlaceholderBackgroundColor, drawCtx);
    ctx.fillRect(x, y, w, h);
    ctx.restore();
  }
}

function drawImageElement(ctx, drawCtx, img, x, y) {
  if (isImageLoaded(img)) ctx.drawImage(img, x, y);
  else { whenImageLoads(img, drawCtx.invalidate); drawImagePlaceholder(ctx, drawCtx, x, y, img.width, img.height); }
}

/**
 * Normalizes a recorded DrawImage op. <img> sources that aren't plain
 * PNG/JPEG/SVG become URL ops (so the image cache decodes them, e.g. GIFs);
 * canvases are copied, since the caller may keep drawing on them.
 */
function normalizeDrawImageOp(op) {
  const [kind, source, ...rest] = op;
  if (isImageElement(source)) {
    const src = source.currentSrc || source.src;
    if (!src) { console.warn('Image has no src, skipping', source); return null; }
    let raster;
    if (/^data:image\/(?:png|jpe?g|svg\+xml);/i.test(src)) raster = true;
    else if (/^data:/i.test(src)) raster = false;
    else raster = /\.(?:png|jpe?g|svg)$/.test(src.split(/[?#]/, 1)[0]?.toLowerCase() ?? '');
    if (raster) return op;
    const urlKind = kind === OP.DrawImage ? OP.DrawImageURL : kind === OP.DrawImageRect ? OP.DrawImageURLRect : OP.DrawImageURLSourceRect;
    return [urlKind, src, ...rest];
  }
  if ((typeof HTMLCanvasElement !== 'undefined' && source instanceof HTMLCanvasElement)
      || (typeof OffscreenCanvas !== 'undefined' && source instanceof OffscreenCanvas)) {
    let copy = createCanvas(source.width, source.height);
    const copyCtx = copy.getContext('2d');
    if (copyCtx) copyCtx.drawImage(source, 0, 0); else copy = null;
    if (copy) return [kind, copy, ...rest];
    console.warn('Failed to clone canvas, skipping', source);
    return null;
  }
  return op;
}

// ---------------------------------------------------------------------------
// Replay

/*
 * Handlers get (ctx, op, drawCtx, replay):
 *   drawCtx: {invalidate, fontLoadTimeoutMs, fontOwner, mapColor, pixelScale,
 *             images, imagePlaceholderBackgroundColor}
 *   replay:  {textReady, textReadyStack, baseTransform} for this replay
 * Text is skipped while its font is still loading (a redraw follows the load).
 */
const handlers = new Map();
const on = (op, fn) => handlers.set(op, fn);
const scaled = (value, drawCtx) => (value ? value * drawCtx.pixelScale : value);

on(OP.ClearRect, (ctx, [, x, y, w, h]) => ctx.clearRect(x, y, w, h));
on(OP.FillRect, (ctx, [, x, y, w, h]) => ctx.fillRect(x, y, w, h));
on(OP.StrokeRect, (ctx, [, x, y, w, h]) => ctx.strokeRect(x, y, w, h));
on(OP.FillText, (ctx, [, text, x, y], drawCtx, replay) => { if (replay.textReady) ctx.fillText(text, x, y); });
on(OP.StrokeText, (ctx, [, text, x, y], drawCtx, replay) => { if (replay.textReady) ctx.strokeText(text, x, y); });
on(OP.SetLineWidth, (ctx, [, v]) => { ctx.lineWidth = v; });
on(OP.SetLineCap, (ctx, [, v]) => { ctx.lineCap = v; });
on(OP.SetLineJoin, (ctx, [, v]) => { ctx.lineJoin = v; });
on(OP.SetMiterLimit, (ctx, [, v]) => { ctx.miterLimit = v; });
on(OP.SetLineDash, (ctx, [, v]) => ctx.setLineDash(v));
on(OP.SetLineDashOffset, (ctx, [, v]) => { ctx.lineDashOffset = v; });
on(OP.SetFont, (ctx, [, font], drawCtx, replay) => {
  replay.textReady = setFont(ctx, font, drawCtx.invalidate, drawCtx.fontLoadTimeoutMs, drawCtx.fontOwner);
});
on(OP.SetTextAlign, (ctx, [, v]) => { ctx.textAlign = v; });
on(OP.SetTextBaseline, (ctx, [, v]) => { ctx.textBaseline = v; });
on(OP.SetDirection, (ctx, [, v]) => { ctx.direction = v; });
on(OP.SetFillStyle, (ctx, [, style], drawCtx) => { const s = toCanvasStyle(ctx, style, drawCtx); if (s) ctx.fillStyle = s; });
on(OP.SetStrokeStyle, (ctx, [, style], drawCtx) => { const s = toCanvasStyle(ctx, style, drawCtx); if (s) ctx.strokeStyle = s; });
// Shadows are in device pixels, so they scale with the drawing; tiny blurs are dropped.
on(OP.SetShadowBlur, (ctx, [, v], drawCtx) => {
  let blur = scaled(v, drawCtx);
  if (blur && blur < 1) blur = 0;
  ctx.shadowBlur = blur;
});
on(OP.SetShadowColor, (ctx, [, v], drawCtx) => { ctx.shadowColor = mapColor(v, drawCtx); });
on(OP.SetShadowOffsetX, (ctx, [, v], drawCtx) => { ctx.shadowOffsetX = scaled(v, drawCtx); });
on(OP.SetShadowOffsetY, (ctx, [, v], drawCtx) => { ctx.shadowOffsetY = scaled(v, drawCtx); });
on(OP.BeginPath, ctx => ctx.beginPath());
on(OP.ClosePath, ctx => ctx.closePath());
on(OP.MoveTo, (ctx, [, x, y]) => ctx.moveTo(x, y));
on(OP.LineTo, (ctx, [, x, y]) => ctx.lineTo(x, y));
on(OP.BezierCurveTo, (ctx, [, a, b, c, d, e, f]) => ctx.bezierCurveTo(a, b, c, d, e, f));
on(OP.QuadraticCurveTo, (ctx, [, a, b, c, d]) => ctx.quadraticCurveTo(a, b, c, d));
on(OP.Arc, (ctx, [, x, y, r, start, end, ccw]) => ctx.arc(x, y, r, start, end, ccw));
on(OP.ArcTo, (ctx, [, a, b, c, d, r]) => ctx.arcTo(a, b, c, d, r));
on(OP.Ellipse, (ctx, [, x, y, rx, ry, rot, start, end, ccw]) => ctx.ellipse(x, y, rx, ry, rot, start, end, ccw));
on(OP.Rect, (ctx, [, x, y, w, h]) => ctx.rect(x, y, w, h));
on(OP.RoundRect, (ctx, [, x, y, w, h, r]) => ctx.roundRect(x, y, w, h, r));
on(OP.Fill, (ctx, [, rule]) => (rule ? ctx.fill(rule) : ctx.fill()));
on(OP.FillPath, (ctx, [, d, rule]) => (rule ? ctx.fill(new Path2D(d), rule) : ctx.fill(new Path2D(d))));
on(OP.Stroke, (ctx, [, d]) => (d ? ctx.stroke(new Path2D(d)) : ctx.stroke()));
on(OP.Clip, (ctx, [, rule]) => (rule ? ctx.clip(rule) : ctx.clip()));
on(OP.ClipPath, (ctx, [, d, rule]) => (rule ? ctx.clip(new Path2D(d), rule) : ctx.clip(new Path2D(d))));
on(OP.Rotate, (ctx, [, angle]) => ctx.rotate(angle));
on(OP.Scale, (ctx, [, x, y]) => ctx.scale(x, y));
on(OP.Translate, (ctx, [, x, y]) => ctx.translate(x, y));
on(OP.Transform, (ctx, [, a, b, c, d, e, f]) => ctx.transform(a, b, c, d, e, f));
// SetTransform/ResetTransform are relative to the transform the replay started with.
on(OP.SetTransform, (ctx, [, a, b, c, d, e, f], drawCtx, replay) => {
  const base = replay.baseTransform;
  if (base) { ctx.setTransform(base.a, base.b, base.c, base.d, base.e, base.f); ctx.transform(a, b, c, d, e, f); }
  else ctx.setTransform(a, b, c, d, e, f);
});
on(OP.ResetTransform, (ctx, op, drawCtx, replay) => {
  const base = replay.baseTransform;
  if (base) ctx.setTransform(base.a, base.b, base.c, base.d, base.e, base.f); else ctx.resetTransform();
});
on(OP.SetGlobalAlpha, (ctx, [, v]) => { ctx.globalAlpha = v; });
on(OP.SetGlobalCompositeOperation, (ctx, [, v]) => { ctx.globalCompositeOperation = v; });
on(OP.DrawImage, (ctx, [, img, x, y], drawCtx) => {
  if (isImageElement(img)) drawImageElement(ctx, drawCtx, img, x, y); else ctx.drawImage(img, x, y);
});
on(OP.DrawImageRect, (ctx, [, img, x, y, w, h], drawCtx) => {
  if (!isImageElement(img) || isImageLoaded(img)) ctx.drawImage(img, x, y, w, h);
  else { whenImageLoads(img, drawCtx.invalidate); drawImagePlaceholder(ctx, drawCtx, x, y, w, h); }
});
on(OP.DrawImageSourceRect, (ctx, [, img, sx, sy, sw, sh, x, y, w, h], drawCtx) => {
  if (!isImageElement(img) || isImageLoaded(img)) ctx.drawImage(img, sx, sy, sw, sh, x, y, w, h);
  else { whenImageLoads(img, drawCtx.invalidate); drawImagePlaceholder(ctx, drawCtx, x, y, w, h); }
});
on(OP.DrawImageURL, (ctx, [, url, x, y], drawCtx) => {
  const img = drawCtx.images.get(url, drawCtx.invalidate);
  if (isImageBitmap(img)) ctx.drawImage(img, x, y);
  else if (isImageElement(img)) drawImageElement(ctx, drawCtx, img, x, y);
  else if (isAnimatedImage(img)) { ctx.drawImage(img.currentFrame, x, y); img.onFrame(drawCtx.invalidate); }
});
on(OP.DrawImageURLRect, (ctx, [, url, x, y, w, h], drawCtx) => {
  const img = drawCtx.images.get(url, drawCtx.invalidate);
  if (isImageBitmap(img)) ctx.drawImage(img, x, y, w, h);
  else if (isImageElement(img)) {
    if (isImageLoaded(img)) ctx.drawImage(img, x, y, w, h);
    else { whenImageLoads(img, drawCtx.invalidate); drawImagePlaceholder(ctx, drawCtx, x, y, w, h); }
  } else if (isAnimatedImage(img)) { ctx.drawImage(img.currentFrame, x, y, w, h); img.onFrame(drawCtx.invalidate); }
  else drawImagePlaceholder(ctx, drawCtx, x, y, w, h);
});
on(OP.DrawImageURLSourceRect, (ctx, [, url, sx, sy, sw, sh, x, y, w, h], drawCtx) => {
  const img = drawCtx.images.get(url, drawCtx.invalidate);
  if (isImageBitmap(img)) ctx.drawImage(img, sx, sy, sw, sh, x, y, w, h);
  else if (isImageElement(img)) {
    if (isImageLoaded(img)) ctx.drawImage(img, sx, sy, sw, sh, x, y, w, h);
    else { whenImageLoads(img, drawCtx.invalidate); drawImagePlaceholder(ctx, drawCtx, x, y, w, h); }
  } else if (isAnimatedImage(img)) { ctx.drawImage(img.currentFrame, sx, sy, sw, sh, x, y, w, h); img.onFrame(drawCtx.invalidate); }
  else drawImagePlaceholder(ctx, drawCtx, x, y, w, h);
});
on(OP.SetImageSmoothingEnabled, (ctx, [, v]) => { ctx.imageSmoothingEnabled = v; });
on(OP.SetImageSmoothingQuality, (ctx, [, v]) => { ctx.imageSmoothingQuality = v; });
on(OP.Save, (ctx, op, drawCtx, replay) => { replay.textReadyStack.push(replay.textReady); ctx.save(); });
on(OP.Restore, (ctx, op, drawCtx, replay) => { ctx.restore(); replay.textReady = replay.textReadyStack.pop() ?? true; });

/** Replays `ops` onto a real 2D context. */
export function applyOps(ctx, ops, drawCtx) {
  const replay = {
    textReady: true,
    textReadyStack: [],
    ...(typeof ctx.getTransform === 'function' && {baseTransform: ctx.getTransform()})
  };
  ops.forEach(op => {
    const handler = handlers.get(op[0]);
    if (handler) handler(ctx, op, drawCtx, replay); else console.warn(`[applyOps] Unknown op type: ${op[0]}`);
  });
}

// ---------------------------------------------------------------------------
// Recording

export const DEFAULT_STATE = {
  fillStyle: '#000', strokeStyle: '#000', lineWidth: 1, lineCap: 'butt', lineJoin: 'miter', miterLimit: 10,
  lineDash: [], lineDashOffset: 0, font: '10px sans-serif', textAlign: 'start', textBaseline: 'alphabetic',
  direction: 'inherit', shadowBlur: 0, shadowColor: 'rgba(0, 0, 0, 0)', shadowOffsetX: 0, shadowOffsetY: 0,
  globalAlpha: 1, globalCompositeOperation: 'source-over', imageSmoothingEnabled: true, imageSmoothingQuality: 'low',
  transform: new DOMMatrixReadOnly()
};

// -0 prints as "-0" in op listings and breaks equality; normalize it.
const noNegativeZero = n => (Object.is(n, -0) ? 0 : n);
const matrixValues = m => [m.a, m.b, m.c, m.d, m.e, m.f].map(noNegativeZero);

function invertMatrix({a, b, c, d, e, f}) {
  const det = a * d - b * c;
  return new DOMMatrixReadOnly([d / det, -b / det, -c / det, a / det, (c * f - d * e) / det, (b * e - a * f) / det]);
}

function isBuiltInPath2D(path) {
  if (path instanceof Path2D) {
    console.warn('Built-in Path2D cannot be used with Unicanvas. Please use DrawContext.createPath2D instead.');
    return true;
  }
  return false;
}

/**
 * A CanvasRenderingContext2D look-alike that records ops. Getters reflect the
 * recorded state (for code that reads back, e.g. measureText with the current
 * font). `baseTransform` is the transform the ops will be replayed under.
 */
export const RecordingContext = class RecordingContext {
  constructor(opts = {}) {
    this.recorded = [];
    this.state = {};
    this.stack = [this.state];
    this.measureCanvas = undefined;
    this.baseTransform = new DOMMatrixReadOnly(matrixValues(opts.baseTransform || DEFAULT_STATE.transform));
  }
  get ops() { return this.recorded; }
  current(key) {
    for (let i = this.stack.length - 1; i >= 0; i--) {
      const value = this.stack[i]?.[key];
      if (value !== undefined) return value;
    }
    return DEFAULT_STATE[key];
  }
  push(op) { this.recorded.push(op); }
  setState(op, key, value) { this.push([op, value]); this.state[key] = value; }

  clearRect(x, y, w, h) { this.push([OP.ClearRect, x, y, w, h]); }
  fillRect(x, y, w, h) { this.push([OP.FillRect, x, y, w, h]); }
  strokeRect(x, y, w, h) { this.push([OP.StrokeRect, x, y, w, h]); }
  fillText(text, x, y) { this.push([OP.FillText, text, x, y]); }
  strokeText(text, x, y) { this.push([OP.StrokeText, text, x, y]); }
  measureText(text) {
    if (!this.measureCanvas) this.measureCanvas = createCanvas(1, 1);
    const ctx = this.measureCanvas.getContext('2d');
    if (!ctx) throw Error('Failed to get canvas 2D context');
    ctx.font = this.current('font');
    return ctx.measureText(text);
  }

  set lineWidth(v) { this.setState(OP.SetLineWidth, 'lineWidth', v); }
  get lineWidth() { return this.current('lineWidth'); }
  set lineCap(v) { this.setState(OP.SetLineCap, 'lineCap', v); }
  get lineCap() { return this.current('lineCap'); }
  set lineJoin(v) { this.setState(OP.SetLineJoin, 'lineJoin', v); }
  get lineJoin() { return this.current('lineJoin'); }
  set miterLimit(v) { this.setState(OP.SetMiterLimit, 'miterLimit', v); }
  get miterLimit() { return this.current('miterLimit'); }
  setLineDash(v) { this.setState(OP.SetLineDash, 'lineDash', v); }
  getLineDash() { return this.current('lineDash'); }
  set lineDashOffset(v) { this.setState(OP.SetLineDashOffset, 'lineDashOffset', v); }
  get lineDashOffset() { return this.current('lineDashOffset'); }

  createConicGradient(...args) { return new Gradient(GradientKind.Conic, ...args); }
  createLinearGradient(...args) { return new Gradient(GradientKind.Linear, ...args); }
  createRadialGradient(...args) { return new Gradient(GradientKind.Radial, ...args); }
  createPattern(image, repetition) { return new Pattern(image, repetition); }

  set font(v) { this.setState(OP.SetFont, 'font', v); }
  get font() { return this.current('font'); }
  set textAlign(v) { this.setState(OP.SetTextAlign, 'textAlign', v); }
  get textAlign() { return this.current('textAlign'); }
  set textBaseline(v) { this.setState(OP.SetTextBaseline, 'textBaseline', v); }
  get textBaseline() { return this.current('textBaseline'); }
  set direction(v) { this.setState(OP.SetDirection, 'direction', v); }
  get direction() { return this.current('direction'); }
  set fillStyle(v) { this.setState(OP.SetFillStyle, 'fillStyle', v); }
  get fillStyle() { return this.current('fillStyle'); }
  set strokeStyle(v) { this.setState(OP.SetStrokeStyle, 'strokeStyle', v); }
  get strokeStyle() { return this.current('strokeStyle'); }
  // Shadow, alpha, composite and smoothing setters are recorded but (as in the
  // original) not tracked in the readable state.
  set shadowBlur(v) { this.push([OP.SetShadowBlur, v]); }
  get shadowBlur() { return this.current('shadowBlur'); }
  set shadowColor(v) { this.push([OP.SetShadowColor, v]); }
  get shadowColor() { return this.current('shadowColor'); }
  set shadowOffsetX(v) { this.push([OP.SetShadowOffsetX, v]); }
  get shadowOffsetX() { return this.current('shadowOffsetX'); }
  set shadowOffsetY(v) { this.push([OP.SetShadowOffsetY, v]); }
  get shadowOffsetY() { return this.current('shadowOffsetY'); }

  beginPath() { this.push([OP.BeginPath]); }
  closePath() { this.push([OP.ClosePath]); }
  moveTo(x, y) { this.push([OP.MoveTo, x, y]); }
  lineTo(x, y) { this.push([OP.LineTo, x, y]); }
  bezierCurveTo(a, b, c, d, e, f) { this.push([OP.BezierCurveTo, a, b, c, d, e, f]); }
  quadraticCurveTo(a, b, c, d) { this.push([OP.QuadraticCurveTo, a, b, c, d]); }
  arc(x, y, r, start, end, ccw) { this.push([OP.Arc, x, y, r, start, end, ccw ?? false]); }
  arcTo(a, b, c, d, r) { this.push([OP.ArcTo, a, b, c, d, r]); }
  ellipse(x, y, rx, ry, rot, start, end, ccw) { this.push([OP.Ellipse, x, y, rx, ry, rot, start, end, ccw ?? false]); }
  rect(x, y, w, h) { this.push([OP.Rect, x, y, w, h]); }
  roundRect(x, y, w, h, r) { this.push([OP.RoundRect, x, y, w, h, r]); }
  createPath2D(from) { return new Path(from); }
  fill(pathOrRule, rule) {
    if (isBuiltInPath2D(pathOrRule)) return;
    this.push(pathOrRule instanceof Path
      ? (rule ? [OP.FillPath, pathOrRule.d, rule] : [OP.FillPath, pathOrRule.d])
      : (pathOrRule ? [OP.Fill, pathOrRule] : [OP.Fill]));
  }
  stroke(path) {
    if (isBuiltInPath2D(path)) return;
    this.push(path ? [OP.Stroke, path.d] : [OP.Stroke]);
  }
  clip(pathOrRule, rule) {
    if (isBuiltInPath2D(pathOrRule)) return;
    this.push(pathOrRule instanceof Path
      ? (rule ? [OP.ClipPath, pathOrRule.d, rule] : [OP.ClipPath, pathOrRule.d])
      : (pathOrRule ? [OP.Clip, pathOrRule] : [OP.Clip]));
  }

  rotate(angle) {
    this.push([OP.Rotate, angle]);
    const cos = Math.cos(angle), sin = Math.sin(angle);
    this.state.transform = this.current('transform').multiply(new DOMMatrixReadOnly([cos, sin, -sin, cos, 0, 0]));
  }
  scale(x, y) {
    this.push([OP.Scale, x, y]);
    this.state.transform = this.current('transform').scale(x, y);
  }
  translate(x, y) {
    this.push([OP.Translate, x, y]);
    this.state.transform = this.current('transform').translate(x, y);
  }
  transform(a, b, c, d, e, f) {
    this.push([OP.Transform, a, b, c, d, e, f]);
    this.state.transform = this.current('transform').multiply(new DOMMatrixReadOnly([a, b, c, d, e, f]));
  }
  // Absolute transforms are recorded relative to the base transform.
  setTransform(a, b, c, d, e, f) {
    const m = invertMatrix(this.baseTransform).multiply(new DOMMatrixReadOnly([a, b, c, d, e, f]));
    this.push([OP.SetTransform, ...matrixValues(m)]);
    this.state.transform = m;
  }
  resetTransform() {
    const {a, b, c, d, e, f} = this.baseTransform;
    if (a === 1 && b === 0 && c === 0 && d === 1 && e === 0 && f === 0) {
      this.push([OP.ResetTransform]);
      this.state.transform = new DOMMatrixReadOnly();
    } else {
      const m = invertMatrix(this.baseTransform);
      this.push([OP.SetTransform, ...matrixValues(m)]);
      this.state.transform = m;
    }
  }
  getTransform() { return this.baseTransform.multiply(this.current('transform')); }

  set globalAlpha(v) { this.push([OP.SetGlobalAlpha, v]); }
  get globalAlpha() { return this.current('globalAlpha'); }
  set globalCompositeOperation(v) { this.push([OP.SetGlobalCompositeOperation, v]); }
  get globalCompositeOperation() { return this.current('globalCompositeOperation'); }
  drawImage(...args) {
    const op = args.length === 9 ? [OP.DrawImageSourceRect, ...args]
      : args.length === 5 ? [OP.DrawImageRect, ...args] : [OP.DrawImage, ...args];
    const normalized = normalizeDrawImageOp(op);
    if (normalized) this.push(normalized);
  }
  set imageSmoothingEnabled(v) { this.push([OP.SetImageSmoothingEnabled, v]); }
  get imageSmoothingEnabled() { return this.current('imageSmoothingEnabled'); }
  set imageSmoothingQuality(v) { this.push([OP.SetImageSmoothingQuality, v]); }
  get imageSmoothingQuality() { return this.current('imageSmoothingQuality'); }

  save() {
    this.push([OP.Save]);
    this.state = {};
    this.stack.push(this.state);
  }
  restore() {
    this.push([OP.Restore]);
    if (this.stack.length > 1) {
      this.stack.pop();
      const top = this.stack[this.stack.length - 1];
      if (top) this.state = top;
    }
  }
}
