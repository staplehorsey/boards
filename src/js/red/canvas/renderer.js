// The renderer: owns the onscreen canvas, the viewport (scale + offset), and a
// list of facets that draw into it. Rendering has two phases per frame:
//
//   composite - every facet paints the onscreen canvas (cheap: blits tiles,
//               fills, labels). Runs whenever something is invalidated.
//   redraw    - facets refresh their offscreen caches (tiles) within a time
//               budget, after the viewport has been idle for a few frames.
//
// A facet is an object with any of these hooks:
//   composite({ctx, canvasSize, viewport, offset, scale, devicePixelRatio, drawCtx})
//   redraw({ctx, frameStart, redrawBudget, pixelScaleChanged, viewportChanged,
//           devicePixelRatio, minScale, drawCtx}) -> RedrawResult
//   predraw({redrawBudget, devicePixelRatio, minScale, drawCtx})   (async)
//   onViewportChange(info), onScaleChange(info)   info: {viewport, scale,
//           devicePixelRatio, pixelScale, canvasWidth, canvasHeight}
//   onCanvas({canvas, ctx, previousCanvas}), onColorMapChange(), dispose()
//   isHidden({scale}) -> boolean, contentRect (getter), statsPanels
import {colorMapFunction, describeOps} from './ops.js';
import {loadCosts, recalibrate} from './cost.js';
import {createImageCache} from './images.js';
import {drawPanels, emptyStats, isPageActive, recordFrame, removePanels, setStatsUIConfig, stopStats} from './stats.js';
import {now, pointsEqual, unionRects} from './util.js';

export const RedrawResult = {Partial: 0, Done: 1};

export const DEFAULT_OPTIONS = {
  backgroundColor: null,
  colorMap: null,
  maxScale: 4,
  minScale: 0.01,
  redrawDelayTicks: 3,       // idle frames before redrawing caches
  redrawBudget: 10,          // ms of redraw work per frame
  imagePlaceholderBackgroundColor: null,
  fontLoadTimeoutMs: 500,
  autoResize: true,
  logCalibration: false,
  canvasBounds: null,        // board rect the viewport is kept within
  canvasBoundsPadding: {left: 0, top: 0, bottom: 0, right: 0}
};

/** Whether more than `budget` ms have passed since `start`. */
export const budgetSpent = (budget, start) => now() - start > budget;

function drawCtxFor(r, facet) {
  return {
    pixelScale: r.pixelScale,
    images: r.images,
    imagePlaceholderBackgroundColor: r.imagePlaceholderBackgroundColor,
    invalidate: () => invalidate(r),
    fontOwner: facet,
    fontLoadTimeoutMs: r.fontLoadTimeoutMs,
    mapColor: r.mapColor
  };
}

// ---------------------------------------------------------------------------
// Frame loop

function clearCanvas(r) {
  const color = r.backgroundColor;
  if (color) {
    r.ctx.fillStyle = r.mapColor?.(color) ?? color;
    r.ctx.fillRect(0, 0, r.canvas.width, r.canvas.height);
  } else r.ctx.clearRect(0, 0, r.canvas.width, r.canvas.height);
}

function composite(r) {
  r.panels.compositeTime?.begin();
  r.needsComposite = false;
  clearCanvas(r);
  const canvasSize = {width: r.canvas.width, height: r.canvas.height};
  r.facets.forEach(facet => {
    if (facet.composite === undefined || facet.isHidden?.({scale: r.scale})) return;
    facet.composite({
      ctx: r.ctx, canvasSize, viewport: r.viewport, offset: r.offset, scale: r.scale,
      devicePixelRatio: r.devicePixelRatio, drawCtx: drawCtxFor(r, facet)
    });
  });
  r.panels.compositeTime?.end();
  drawPanels(r);
}

/** Composite on the next frame. */
export function invalidate(r) {
  if (!r.needsComposite) {
    r.needsComposite = true;
    if (!r.inFrameCallbacks) requestFrame(r);
  }
}

/** Refresh caches once the viewport settles. */
export function invalidateRedraw(r) {
  if (!r.needsRedraw) {
    r.needsRedraw = true;
    if (!r.inFrameCallbacks) requestFrame(r);
  }
}

function onFrame(r) {
  const start = now(), frameStartedAt = r.frameStartedAt, counted = r.frameCounted;
  r.frameRequested = false;
  r.frameStartedAt = undefined;
  r.frameCounted = false;
  r.inFrameCallbacks = true;
  const callbacks = r.frameCallbacks;
  if (callbacks.length > 0) { r.frameCallbacks = []; callbacks.forEach(cb => cb()); }
  r.inFrameCallbacks = false;
  if (r.needsComposite) {
    composite(r);
    r.idleTicks = 0;
    if (r.needsRedraw) requestFrame(r);
  } else {
    r.idleTicks++;
    if (r.needsRedraw) { if (r.idleTicks > r.redrawDelayTicks) redraw(r, start); else requestFrame(r); }
  }
  if (r.stats !== undefined && frameStartedAt !== undefined && counted && isPageActive()) recordFrame(r, now() - frameStartedAt);
}

/** Runs `callback` (optional) on the next animation frame. */
export function requestFrame(r, callback) {
  if (callback) r.frameCallbacks.push(callback);
  if (r.frameRequested) return;
  if (r.stats !== undefined) { r.frameStartedAt = now(); r.frameCounted = isPageActive(); }
  requestAnimationFrame(() => onFrame(r));
  r.frameRequested = true;
}

function redraw(r, frameStart) {
  const pixelScaleChanged = r.pixelScale !== r.lastRedrawPixelScale, viewportChanged = r.viewport !== r.lastRedrawViewport;
  if (pixelScaleChanged || viewportChanged) {
    r.lastRedrawPixelScale = r.pixelScale;
    r.lastRedrawViewport = r.viewport;
    r.panels.redrawTime?.begin();
  }
  for (const facet of r.facets) {
    if (facet.redraw === undefined || facet.isHidden?.({scale: r.scale})) continue;
    const result = facet.redraw({
      ctx: r.ctx, frameStart, redrawBudget: r.redrawBudget, pixelScaleChanged, viewportChanged,
      devicePixelRatio: r.devicePixelRatio, minScale: r.minScale, drawCtx: drawCtxFor(r, facet)
    });
    if (result === RedrawResult.Partial) { drawPanels(r); requestFrame(r); return; }
  }
  r.needsRedraw = false;
  r.panels.redrawTime?.end();
  drawPanels(r);
}

/** Lets facets warm their caches ahead of time (e.g. before a transition). */
async function predraw(r) {
  for (const facet of r.facets) {
    if (facet.predraw === undefined) continue;
    await facet.predraw({redrawBudget: r.redrawBudget, devicePixelRatio: r.devicePixelRatio, minScale: r.minScale, drawCtx: drawCtxFor(r, facet)});
  }
}

// ---------------------------------------------------------------------------
// Viewport. `offset` is the board point at the canvas origin, negated;
// `viewport` is the visible board rect.

const clientSize = canvas => ({width: canvas.clientWidth, height: canvas.clientHeight});

const viewportRect = (offset, canvas, pixelScale) =>
  ({x: -offset.x, y: -offset.y, width: canvas.width / pixelScale, height: canvas.height / pixelScale});

function viewportInfo(r) {
  return {viewport: r.viewport, scale: r.scale, devicePixelRatio: r.devicePixelRatio, pixelScale: r.pixelScale,
    canvasWidth: r.canvas.width, canvasHeight: r.canvas.height};
}

function viewportChanged(r, {sync} = {}) {
  r.viewport = viewportRect(r.offset, r.canvas, r.pixelScale);
  const info = viewportInfo(r);
  r.facets.forEach(f => f.onViewportChange?.(info));
  const event = {scale: r.scale, offset: {...r.offset}, rect: {...r.viewport}};
  for (const listener of r.viewportListeners) listener(event);
  if (sync) composite(r); else invalidate(r);
  invalidateRedraw(r);
}

function scaleChanged(r) {
  r.pixelScale = r.scale * r.devicePixelRatio;
  const info = viewportInfo(r);
  r.facets.forEach(f => f.onScaleChange?.(info));
}

function sizeCanvasToClient(canvas, dpr) {
  const width = Math.max(canvas.clientWidth * dpr, 1), height = Math.max(canvas.clientHeight * dpr, 1);
  if (canvas.width !== width || canvas.height !== height) { canvas.width = width; canvas.height = height; }
}

// Re-run on devicePixelRatio changes (moving the window between displays, zooming the page).
function watchDevicePixelRatio(r) {
  r.unwatchDevicePixelRatio?.();
  const query = window.matchMedia(`(resolution: ${window.devicePixelRatio}dppx)`);
  if (query.addEventListener) {
    const onChange = () => { watchDevicePixelRatio(r); resized(r); };
    query.addEventListener('change', onChange);
    r.unwatchDevicePixelRatio = () => query.removeEventListener('change', onChange);
  }
}

export const screenToBoard = (r, p) => ({x: p.x / r.scale - r.offset.x, y: p.y / r.scale - r.offset.y});
export const boardToScreen = (r, p) => ({x: (p.x + r.offset.x) * r.scale, y: (p.y + r.offset.y) * r.scale});

/** Zooms to `scale` keeping the screen point `anchor` (default: center) fixed. */
function setScale(r, scale, anchor) {
  const {minScale, maxScale} = r;
  scale = Math.min(maxScale, Math.max(minScale, scale));
  if (scale === r.scale) return;
  anchor ||= boardToScreen(r, {x: r.viewport.x + r.viewport.width / 2, y: r.viewport.y + r.viewport.height / 2});
  const before = screenToBoard(r, anchor);
  r.scale = Math.min(maxScale, Math.max(minScale, scale));
  const after = screenToBoard(r, anchor);
  r.offset = {x: r.offset.x + (after.x - before.x), y: r.offset.y + (after.y - before.y)};
  constrainToBounds(r);
  scaleChanged(r);
  viewportChanged(r);
}

function setOffset(r, offset) {
  r.offset = offset;
  const scale = r.scale;
  constrainToBounds(r);
  if (r.scale !== scale) scaleChanged(r);
  viewportChanged(r);
}

function setViewportScaleOffset(r, scale, offset, opts) {
  const before = r.scale;
  scale = Math.min(r.maxScale, Math.max(r.minScale, scale));
  if (scale === before && pointsEqual(offset, r.offset)) return;
  r.scale = scale;
  r.offset = offset;
  constrainToBounds(r);
  if (r.scale !== before) scaleChanged(r);
  viewportChanged(r, {sync: opts?.sync ?? false});
}

/** The scale at which `bounds` (plus padding) fits a width x height canvas, at most 1. */
export function fitScale(bounds, width, height, padding = {left: 0, top: 0, bottom: 0, right: 0}) {
  return bounds.width <= 0 || bounds.height <= 0 ? 0.02
    : Math.min(Math.max(width - (padding.left + padding.right), 1) / bounds.width,
      Math.max(height - (padding.top + padding.bottom), 1) / bounds.height, 1);
}

/** `bounds` grown by screen-pixel `padding` at `scale`. */
export function padBounds(bounds, padding, scale) {
  const s = 1 / scale;
  return {x: bounds.x - padding.left * s, y: bounds.y - padding.top * s,
    width: bounds.width + (padding.left + padding.right) * s, height: bounds.height + (padding.top + padding.bottom) * s};
}

// With canvasBounds set, the scale can't go below "fit" and the viewport is
// kept inside the (padded) bounds, centered along an axis where it's larger.
function constrainToBounds(r) {
  if (!r.canvasBounds) return;
  const {width, height} = clientSize(r.canvas), scale = r.scale, offset = r.offset;
  const newScale = Math.max(fitScale(r.canvasBounds, width, height, r.canvasBoundsPadding), Math.min(scale, r.maxScale));
  const bounds = padBounds(r.canvasBounds, r.canvasBoundsPadding, newScale);
  const w = width / newScale, h = height / newScale;
  let x = -offset.x, y = -offset.y;
  if (newScale !== scale) { x = x + width / scale / 2 - w / 2; y = y + height / scale / 2 - h / 2; }
  x = w >= bounds.width ? bounds.x + (bounds.width - w) / 2 : Math.max(bounds.x, Math.min(x, bounds.x + bounds.width - w));
  y = h >= bounds.height ? bounds.y + (bounds.height - h) / 2 : Math.max(bounds.y, Math.min(y, bounds.y + bounds.height - h));
  r.scale = newScale;
  r.offset = {x: -Math.floor(x), y: -Math.floor(y)};
}

function resized(r) {
  const dpr = r.devicePixelRatio;
  r.devicePixelRatio = window.devicePixelRatio;
  sizeCanvasToClient(r.canvas, r.devicePixelRatio);
  const scale = r.scale;
  constrainToBounds(r);
  if (r.scale !== scale || r.devicePixelRatio !== dpr) scaleChanged(r);
  viewportChanged(r, {sync: true});
}

function initialViewport(canvas) {
  const dpr = window.devicePixelRatio, offset = {x: 0, y: 0}, pixelScale = dpr;
  sizeCanvasToClient(canvas, dpr);
  return {
    viewportListeners: new Set(),
    scale: 1,
    offset,
    viewport: viewportRect(offset, canvas, pixelScale),
    devicePixelRatio: dpr,
    pixelScale,
    unwatchDevicePixelRatio: null,
    resizeObserver: null
  };
}

function observeCanvas(r) {
  r.resizeObserver?.disconnect();
  r.resizeObserver = null;
  r.canvas.addEventListener('contextlost', () => { console.log('Onscreen canvas context lost'); });
  r.canvas.addEventListener('contextrestored', () => { console.log('Onscreen canvas context restored'); composite(r); });
  if (r.autoResize) {
    const observer = new ResizeObserver(() => resized(r));
    observer.observe(r.canvas);
    r.resizeObserver = observer;
  }
}

// ---------------------------------------------------------------------------

/**
 * Creates a renderer drawing into `canvas`. Resolves once draw costs are
 * calibrated (cached per device after the first run).
 */
export async function createRenderer(canvas, options = {}) {
  options = {...DEFAULT_OPTIONS, ...options};
  const mapColor = colorMapFunction(options.colorMap);
  const ctx = canvas.getContext('2d');
  if (!ctx) throw Error('Failed to get canvas 2D context');
  const costs = await loadCosts({log: options.logCalibration});
  const r = {
    ...options,
    canvas,
    ctx,
    facets: [],
    images: createImageCache(),
    costs,
    ...(mapColor && {mapColor}),
    needsComposite: false,
    frameRequested: false,
    frameStartedAt: undefined,
    frameCounted: false,
    inFrameCallbacks: false,
    frameCallbacks: [],
    idleTicks: 0,
    needsRedraw: false,
    lastRedrawPixelScale: 1,
    lastRedrawViewport: null,
    ...initialViewport(canvas),
    stats: undefined,
    statsUIConfig: {},
    panels: {},
    extraPanels: [],
    panelCanvases: [],
    panelsFrame: undefined
  };
  watchDevicePixelRatio(r);
  observeCanvas(r);
  clearCanvas(r);

  const canPan = axis => {
    if (!r.canvasBounds) return true;
    const size = clientSize(r.canvas), bounds = padBounds(r.canvasBounds, r.canvasBoundsPadding, r.scale);
    return axis === 'x' ? size.width / r.scale < bounds.width : size.height / r.scale < bounds.height;
  };

  return {
    setOnscreenCanvas(next) {
      if (next === r.canvas) return;
      const nextCtx = next.getContext('2d');
      if (!nextCtx) throw Error('Failed to get canvas 2D context');
      const previousCanvas = r.canvas;
      r.canvas = next;
      r.ctx = nextCtx;
      observeCanvas(r);
      for (const f of r.facets) f.onCanvas?.({canvas: next, ctx: nextCtx, previousCanvas});
      resized(r);
    },
    get offset() { return r.offset; },
    setOffset: offset => setOffset(r, offset),
    /** Pans by a screen-pixel delta. */
    panBy: delta => setOffset(r, {x: r.offset.x - delta.x / r.scale, y: r.offset.y - delta.y / r.scale}),
    get canPan() { return canPan('x') || canPan('y'); },
    canPanAxis: canPan,
    setScale: (scale, anchor) => setScale(r, scale, anchor),
    get scale() { return r.scale; },
    get minScale() {
      if (!r.canvasBounds) return r.minScale;
      const size = clientSize(r.canvas);
      return fitScale(r.canvasBounds, size.width, size.height, r.canvasBoundsPadding);
    },
    get maxScale() { return r.maxScale; },
    /** Zooms by a relative factor (0.1 = 10% in) around a screen point. */
    zoomBy: (factor, anchor) => setScale(r, r.scale + r.scale * factor, anchor),
    get viewport() { return r.viewport; },
    setViewportScaleOffset: (scale, offset, opts) => setViewportScaleOffset(r, scale, offset, opts),
    setCanvasBounds(bounds) {
      r.canvasBounds = bounds;
      const scale = r.scale;
      constrainToBounds(r);
      if (r.scale !== scale) scaleChanged(r);
      viewportChanged(r);
    },
    get canvasBounds() { return r.canvasBounds; },
    setCanvasBoundsPadding(padding) {
      r.canvasBoundsPadding = {...padding};
      if (!r.canvasBounds) return;
      const scale = r.scale;
      constrainToBounds(r);
      if (r.scale !== scale) scaleChanged(r);
      viewportChanged(r);
    },
    get canvasBoundsPadding() { return r.canvasBoundsPadding; },
    /** Union of the visible facets' content rects. */
    get contentRect() {
      let rect = null;
      for (const f of r.facets) {
        if (f.isHidden?.({scale: r.scale}) === true) continue;
        const c = f.contentRect;
        if (c) rect = rect ? unionRects(rect, c) : c;
      }
      return rect;
    },
    zoomViewportToBounds() {
      if (!r.canvasBounds) { console.warn('Unicanvas.zoomViewportToBounds(): canvasBounds is not set'); return; }
      const {width, height} = clientSize(r.canvas);
      const scale = fitScale(r.canvasBounds, width, height, r.canvasBoundsPadding);
      const bounds = padBounds(r.canvasBounds, r.canvasBoundsPadding, scale);
      setViewportScaleOffset(r, scale, {
        x: -Math.floor(bounds.x + (bounds.width - width / scale) / 2),
        y: -Math.floor(bounds.y + (bounds.height - height / scale) / 2)
      });
    },
    /** Calls listener({scale, offset, rect}) on viewport changes; returns an unsubscribe fn. */
    onViewportChange(listener) {
      r.viewportListeners.add(listener);
      return () => r.viewportListeners.delete(listener);
    },
    setCanvasSize(size) {
      r.canvas.style.width = `${size.width}px`;
      r.canvas.style.height = `${size.height}px`;
      resized(r);
    },
    screenToBoard: p => screenToBoard(r, p),
    boardToScreen: p => boardToScreen(r, p),
    setColorMap(colorMap) {
      r.colorMap = colorMap;
      const fn = colorMapFunction(colorMap);
      if (fn) r.mapColor = fn; else delete r.mapColor;
      r.facets.forEach(f => f.onColorMapChange?.());
      invalidate(r);
      invalidateRedraw(r);
    },
    async loadImageBitmap(url) { return await createImageBitmap(await (await fetch(url)).blob()); },
    async cacheImage(url) { await r.images.cacheImage(url); },
    releaseImage(url) { r.images.releaseImage(url); },
    predraw: () => predraw(r),
    compositeNow() { composite(r); },
    async recalibrate() {
      const costs = await recalibrate({log: r.logCalibration});
      if (costs) r.costs = costs;
    },
    addFacet(facet) {
      r.facets.push(facet);
      const info = viewportInfo(r);
      facet.onViewportChange?.(info);
      facet.onScaleChange?.(info);
      facet.onCanvas?.({canvas: r.canvas, ctx: r.ctx, previousCanvas: null});
    },
    invalidate: () => invalidate(r),
    invalidateRedraw: () => invalidateRedraw(r),
    requestFrame: callback => requestFrame(r, callback),
    get costs() { return r.costs; },
    get stats() { return {...(r.stats ?? emptyStats())}; },
    startStats() {
      r.stats = emptyStats();
      if (r.frameRequested) { r.frameStartedAt = now(); r.frameCounted = isPageActive(); }
    },
    stopStats: () => stopStats(r),
    get statsUIConfig() { return {...r.statsUIConfig}; },
    set statsUIConfig(config) { setStatsUIConfig(r, config); invalidate(r); },
    describeOps,
    dispose() {
      r.resizeObserver?.disconnect();
      r.resizeObserver = null;
      for (const f of r.facets) f.dispose?.();
      r.unwatchDevicePixelRatio?.();
      stopStats(r);
      removePanels(r);
    }
  };
}
