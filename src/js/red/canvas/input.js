// Pointer input for a renderer: mouse-drag panning, click/hover callbacks
// (in board coordinates), draggable overlay scrollbars, and wheel/trackpad
// pan + zoom tuned per browser and OS.
import {padBounds} from './renderer.js';
import {unionRects} from './util.js';

export const DEFAULT_INPUT_OPTIONS = {
  mouseWheelZoom: true,
  mouseWheelPan: true,
  mouseDragPan: true,
  scrollbars: true,
  clickThreshold: 4,  // px of movement before a press becomes a drag
  onClick: null,      // (boardPoint) => void
  onHover: null       // (boardPoint) => cursor | null
};

function listen(listeners, target, type, handler, opts) {
  target.addEventListener(type, handler, opts);
  listeners.push(() => target.removeEventListener(type, handler, opts));
}

// ---------------------------------------------------------------------------
// Drag to pan, click, hover

function attachPointer(listeners, renderer, canvas, options, setRefreshCursor) {
  const toLocal = e => {
    const r = canvas.getBoundingClientRect();
    return {x: e.clientX - r.left, y: e.clientY - r.top};
  };
  let dragging = false, moved = false, lastX = 0, lastY = 0, startX = 0, startY = 0, button = 0;
  const idleCursor = () => (options.mouseDragPan && renderer.canPan ? 'grab' : 'default');
  function refreshCursor() {
    if (!dragging) canvas.style.cursor = idleCursor();
  }
  function hover(e) {
    if (dragging) return;
    if (options.mouseDragPan && options.onHover) {
      const cursor = options.onHover(renderer.screenToBoard(toLocal(e)));
      if (cursor) { canvas.style.cursor = cursor; return; }
    }
    canvas.style.cursor = idleCursor();
  }
  listen(listeners, canvas, 'mousedown', e => {
    if (!options.mouseDragPan || (e.button !== 0 && e.button !== 1)) return;
    dragging = true;
    moved = false;
    button = e.button;
    lastX = startX = e.clientX;
    lastY = startY = e.clientY;
    canvas.style.cursor = renderer.canPan ? 'grabbing' : 'default';
    e.preventDefault();
  });
  // Middle-click would otherwise paste/open links on some platforms.
  listen(listeners, canvas, 'auxclick', e => { if (e.button === 1) e.preventDefault(); });
  listen(listeners, window, 'mousemove', e => {
    if (!dragging) { hover(e); return; }
    if (!options.mouseDragPan) { dragging = moved = false; hover(e); return; }
    const dx = e.clientX - lastX, dy = e.clientY - lastY;
    lastX = e.clientX;
    lastY = e.clientY;
    if (!moved && (Math.abs(e.clientX - startX) > options.clickThreshold || Math.abs(e.clientY - startY) > options.clickThreshold)) moved = true;
    renderer.panBy({x: -dx, y: -dy});
  });
  listen(listeners, window, 'mouseup', e => {
    if (!dragging || e.button !== button) return;
    dragging = false;
    if (!moved && button === 0 && options.onClick) options.onClick(renderer.screenToBoard(toLocal(e)));
    hover(e);
  });
  refreshCursor();
  setRefreshCursor(refreshCursor);
  listeners.push(renderer.onViewportChange(() => refreshCursor()));
  listeners.push(() => setRefreshCursor(null));
}

// ---------------------------------------------------------------------------
// Scrollbars (screen px): a 5px thumb inset 3.5px, leaving 15px at the far end
// so the two bars don't overlap.

const BAR_INSET = 3.5, BAR_WIDTH = 5, BAR_END_GAP = 15, MIN_THUMB = 50;

function thumbLength(track, total, visible) {
  if (track <= 0) return 0;
  if (total <= 0 || visible <= 0) return track;
  return Math.max(Math.min(MIN_THUMB, track), Math.min(visible / total * track, track));
}

const elementSize = el => {
  const r = el.getBoundingClientRect();
  return {width: r.width, height: r.height};
};

/** The scrollable extent: the (padded) canvas bounds or the content, plus the viewport. While dragging it's frozen. */
function scrollExtent(renderer, viewport, scale, drag) {
  if (drag) return drag.extent;
  const bounds = renderer.canvasBounds ? padBounds(renderer.canvasBounds, renderer.canvasBoundsPadding, scale) : renderer.contentRect;
  return bounds ? unionRects(bounds, viewport) : viewport;
}

function scrollState(renderer, size, drag) {
  const viewport = renderer.viewport, scale = renderer.scale;
  return {viewport, extent: scrollExtent(renderer, viewport, scale, drag), scale, width: size.width, height: size.height};
}

/** Thumb rect for `axis` ('h' | 'v'), or null when there's nothing to scroll. */
function thumbRect(state, axis, dragAxis) {
  const {viewport, extent, width, height} = state, horizontal = axis === 'h';
  const visible = horizontal ? viewport.width : viewport.height, total = horizontal ? extent.width : extent.height;
  const pos = horizontal ? viewport.x : viewport.y, start = horizontal ? extent.x : extent.y;
  const trackEnd = horizontal ? width : height, track = trackEnd - BAR_INSET - BAR_END_GAP;
  if ((!((total - visible) * state.scale > 1) && dragAxis !== axis) || track <= 0) return null;
  const length = thumbLength(track, total, visible);
  if (length <= 0) return null;
  const at = Math.max(BAR_INSET, Math.min(BAR_INSET + (total > visible ? (pos - start) / (total - visible) : 0) * (track - length), trackEnd - length - BAR_END_GAP));
  return horizontal
    ? {axis, x: at, y: height - BAR_INSET - BAR_WIDTH, width: length, height: BAR_WIDTH}
    : {axis, x: width - BAR_INSET - BAR_WIDTH, y: at, width: BAR_WIDTH, height: length};
}

const inRect = (p, r) => p.x >= r.x && p.x <= r.x + r.width && p.y >= r.y && p.y <= r.y + r.height;

function thumbAt(renderer, canvas, e, scroll) {
  const state = scrollState(renderer, elementSize(canvas), scroll.drag);
  const r = canvas.getBoundingClientRect(), p = {x: e.clientX - r.left, y: e.clientY - r.top};
  const dragAxis = scroll.drag?.axis;
  const h = thumbRect(state, 'h', dragAxis);
  if (h && inRect(p, h)) return h;
  const v = thumbRect(state, 'v', dragAxis);
  return v && inRect(p, v) ? v : null;
}

const resizeCursor = axis => (axis === 'h' ? 'ew-resize' : 'ns-resize');

function drawThumb(ctx, r) {
  ctx.beginPath();
  ctx.roundRect(r.x, r.y, r.width, r.height, 2.5);
  ctx.fillStyle = 'rgba(0,0,0,0.2)';
  ctx.fill();
  ctx.lineWidth = 1;
  ctx.strokeStyle = 'rgba(255,255,255,0.4)';
  ctx.stroke();
}

function updateScrollCursor(renderer, canvas, options, scroll) {
  if (!options.scrollbars) return;
  if (scroll.drag) canvas.style.cursor = resizeCursor(scroll.drag.axis);
  else if (scroll.lastMouse) {
    const thumb = thumbAt(renderer, canvas, scroll.lastMouse, scroll);
    if (thumb) canvas.style.cursor = resizeCursor(thumb.axis);
  }
}

function attachScrollbars(listeners, renderer, canvas, options, scroll) {
  listen(listeners, canvas, 'mousedown', e => {
    if (!options.scrollbars || e.button !== 0) return;
    const thumb = thumbAt(renderer, canvas, e, scroll);
    if (!thumb) return;
    e.preventDefault();
    e.stopImmediatePropagation(); // don't start a pan
    const state = scrollState(renderer, elementSize(canvas));
    scroll.drag = {axis: thumb.axis, startMouse: thumb.axis === 'h' ? e.clientX : e.clientY, startOffset: {...renderer.offset}, extent: state.extent};
    canvas.style.cursor = resizeCursor(thumb.axis);
    renderer.invalidate();
  }, {capture: true});
  listen(listeners, window, 'mousemove', e => {
    scroll.lastMouse = e;
    if (scroll.drag) {
      e.preventDefault();
      const drag = scroll.drag, size = elementSize(canvas), scale = renderer.scale, extent = drag.extent;
      if (drag.axis === 'h') {
        const visible = size.width / scale;
        let track = size.width - BAR_INSET - BAR_END_GAP;
        track -= thumbLength(track, extent.width, visible);
        const range = extent.width - visible;
        if (!(track <= 0 || range <= 0)) {
          renderer.setViewportScaleOffset(scale, {
            x: -Math.floor(Math.max(extent.x, Math.min(-drag.startOffset.x + range / track * (e.clientX - drag.startMouse), extent.x + extent.width - visible))),
            y: renderer.offset.y
          });
        }
      } else {
        const visible = size.height / scale;
        let track = size.height - BAR_INSET - BAR_END_GAP;
        track -= thumbLength(track, extent.height, visible);
        const range = extent.height - visible;
        if (!(track <= 0 || range <= 0)) {
          renderer.setViewportScaleOffset(scale, {
            x: renderer.offset.x,
            y: -Math.floor(Math.max(extent.y, Math.min(-drag.startOffset.y + range / track * (e.clientY - drag.startMouse), extent.y + extent.height - visible)))
          });
        }
      }
    }
    updateScrollCursor(renderer, canvas, options, scroll);
  });
  listen(listeners, window, 'mouseup', e => {
    if (scroll.drag && e.button === 0) {
      scroll.drag = null;
      scroll.lastMouse = e;
      renderer.invalidate();
      updateScrollCursor(renderer, canvas, options, scroll);
    }
  });
}

function drawScrollbars(renderer, options, scroll, {ctx, canvasSize, devicePixelRatio: dpr, viewport, scale}) {
  if (!options.scrollbars) return;
  const state = {viewport, extent: scrollExtent(renderer, viewport, scale, scroll.drag), scale,
    width: canvasSize.width / dpr, height: canvasSize.height / dpr};
  const h = thumbRect(state, 'h', scroll.drag?.axis), v = thumbRect(state, 'v', scroll.drag?.axis);
  if (!h && !v) return;
  ctx.save();
  ctx.scale(dpr, dpr);
  if (h) drawThumb(ctx, h);
  if (v) drawThumb(ctx, v);
  ctx.restore();
}

// ---------------------------------------------------------------------------
// Wheel

/** Wheel delta -> relative zoom factor, symmetric for in/out. */
function zoomFactor(delta, sensitivity) {
  let a = Math.max(-0.5, Math.min(delta * sensitivity, 0.5));
  if (a > 0) a *= 2;
  return -a / (1 + a);
}

// Shift+wheel scrolls horizontally with a plain mouse wheel.
const wheelDelta = (dx, dy, shift) => (shift ? {dx: dy, dy: dx} : {dx, dy});

const localPoint = (canvas, e) => {
  const r = canvas.getBoundingClientRect();
  return {x: e.clientX - r.left, y: e.clientY - r.top};
};

const userAgent = typeof navigator !== 'undefined' ? navigator.userAgent : '';
const isFirefox = /Gecko\//.test(userAgent) && /Firefox\//.test(userAgent);
const isSafari = /AppleWebKit\//.test(userAgent) && !/Chrome\//.test(userAgent);
const browser = isFirefox ? 'firefox' : isSafari ? 'safari' : 'chrome';
const os = /Windows/.test(userAgent) ? 'windows' : /Linux/.test(userAgent) ? 'linux' : 'osx';

// Large deltas (> 50) come from notched mouse wheels; small ones from trackpads.
// ctrlKey without a large delta is a trackpad pinch.
const chromeWindowsOrLinux = (renderer, canvas, e) => {
  const notched = Math.abs(e.deltaY) > 50, pinch = e.ctrlKey && !notched;
  if (e.ctrlKey || pinch) renderer.zoomBy(zoomFactor(e.deltaY, pinch ? 0.008 : notched ? 5e-4 : 0.002), localPoint(canvas, e));
  else {
    const speed = notched ? 0.25 : 1, d = wheelDelta(e.deltaX, e.deltaY, e.shiftKey);
    renderer.panBy({x: d.dx * speed, y: d.dy * speed});
  }
};
const FIREFOX_WINDOWS_NOTCH = 150 / 102;
const fallbackWheel = (renderer, canvas, e) => {
  if (e.ctrlKey || e.metaKey) renderer.zoomBy(zoomFactor(e.deltaY, 0.002), localPoint(canvas, e));
  else renderer.panBy({x: e.deltaX * 1.9, y: e.deltaY * 1.9});
};

const WHEEL_HANDLERS = {
  'chrome:osx': (renderer, canvas, e) => {
    if (e.metaKey || e.ctrlKey) renderer.zoomBy(zoomFactor(e.deltaY, e.ctrlKey ? 0.008 : 0.002), localPoint(canvas, e));
    else renderer.panBy({x: e.deltaX * 1.9, y: e.deltaY * 1.9});
  },
  'firefox:osx': (renderer, canvas, e) => {
    const pixels = e.deltaMode === 0, pinch = e.ctrlKey && pixels;
    if (e.metaKey || pinch) renderer.zoomBy(zoomFactor(e.deltaY, pinch ? 0.008 : pixels ? 0.002 : 0.02), localPoint(canvas, e));
    else { const speed = pixels ? 1.9 : 4; renderer.panBy({x: e.deltaX * speed, y: e.deltaY * speed}); }
  },
  'safari:osx': (renderer, canvas, e) => {
    if (e.metaKey) renderer.zoomBy(zoomFactor(e.deltaY, 0.002), localPoint(canvas, e));
    else renderer.panBy({x: e.deltaX * 1.9, y: e.deltaY * 1.9});
  },
  'chrome:windows': chromeWindowsOrLinux,
  'firefox:windows': (renderer, canvas, e) => {
    const notched = Math.abs(e.deltaY) > 50;
    if (e.ctrlKey) renderer.zoomBy(zoomFactor(e.deltaY, notched ? 5e-4 * FIREFOX_WINDOWS_NOTCH : 0.008), localPoint(canvas, e));
    else {
      const speed = notched ? 0.25 * FIREFOX_WINDOWS_NOTCH : 1, d = wheelDelta(e.deltaX, e.deltaY, e.shiftKey);
      renderer.panBy({x: d.dx * speed, y: d.dy * speed});
    }
  },
  'chrome:linux': chromeWindowsOrLinux,
  'firefox:linux': (renderer, canvas, e) => {
    if (e.ctrlKey) renderer.zoomBy(zoomFactor(e.deltaY, 6e-5), localPoint(canvas, e));
    else { const d = wheelDelta(e.deltaX, e.deltaY, e.shiftKey); renderer.panBy({x: d.dx * 0.3, y: d.dy * 0.3}); }
  }
};

const handleWheel = WHEEL_HANDLERS[`${browser}:${os}`] ?? fallbackWheel;

function attachWheel(listeners, renderer, canvas, options) {
  listen(listeners, canvas, 'wheel', e => {
    if (e.ctrlKey || e.metaKey) {
      if (!options.mouseWheelZoom) return;
    } else {
      if (!options.mouseWheelPan) return;
      const canY = e.deltaY !== 0 && renderer.canPanAxis('y');
      if (!((e.deltaX !== 0 && renderer.canPanAxis('x')) || canY)) return; // let the page scroll
    }
    e.preventDefault();
    handleWheel(renderer, canvas, e);
  }, {passive: false});
}

// ---------------------------------------------------------------------------

/** Adds pointer input to `renderer`; the returned object's options are live-settable. */
export function createInput(renderer, options = {}) {
  const opts = {...DEFAULT_INPUT_OPTIONS, ...options};
  const listeners = [];
  const scroll = {drag: null, lastMouse: null};
  let refreshCursor = null, disposed = false;

  function detach() {
    for (const off of listeners) off();
    listeners.length = 0;
    scroll.drag = null;
    refreshCursor = scroll.lastMouse = null;
  }
  function dispose() {
    if (disposed) return;
    disposed = true;
    detach();
    if (opts.scrollbars) renderer.invalidate();
  }
  function attach(canvas) {
    if (disposed) return;
    detach();
    attachWheel(listeners, renderer, canvas, opts);
    attachPointer(listeners, renderer, canvas, opts, fn => { refreshCursor = fn; });
    attachScrollbars(listeners, renderer, canvas, opts, scroll);
  }
  function set(changes) {
    const scrollbarsChanged = changes.scrollbars !== undefined && changes.scrollbars !== opts.scrollbars;
    Object.assign(opts, changes);
    if (scrollbarsChanged && !opts.scrollbars) scroll.drag = null;
    refreshCursor?.();
    if (scrollbarsChanged) renderer.invalidate();
  }

  renderer.addFacet({
    composite: params => { if (!disposed) drawScrollbars(renderer, opts, scroll, params); },
    onCanvas: ({canvas}) => attach(canvas),
    dispose
  });

  const api = {dispose};
  for (const key of Object.keys(DEFAULT_INPUT_OPTIONS)) {
    Object.defineProperty(api, key, {get: () => opts[key], set: value => set({[key]: value}), enumerable: true});
  }
  return api;
}
