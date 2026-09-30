// Small facets: a set of outlined rects, a repeating background pattern,
// labels that keep a fixed screen size (frame titles), and a solid fill.
import {setFont} from './fonts.js';
import {RecordingContext, applyOps} from './ops.js';
import {RedrawResult} from './renderer.js';
import {animate, cancelAnimation} from './timing.js';
import {createCanvas, insetRect, lerpPoint, outsetRect, rectsEqual, rectsIntersect, unionRects} from './util.js';

const mapped = (drawCtx, color) => (color ? drawCtx.mapColor?.(color) ?? color : undefined);

/**
 * Rects drawn with a padding and border in screen pixels (e.g. selection
 * backdrops). Style: {staticPadding, staticBorderWidth, backgroundColor, borderColor}.
 */
export function createRectLayer(renderer, style = {}) {
  const state = {...style, rects: new Map(), contentRect: null, contentRectDirty: false, hidden: false};
  renderer.addFacet({
    composite({ctx, viewport, scale, drawCtx}) {
      const ps = drawCtx.pixelScale;
      const {staticPadding = 0, staticBorderWidth = 0, backgroundColor, borderColor} = state;
      const fill = mapped(drawCtx, backgroundColor), stroke = mapped(drawCtx, borderColor);
      if (!((borderColor && staticBorderWidth != 0) || backgroundColor)) return;
      const padding = staticPadding / scale, border = staticBorderWidth / scale;
      ctx.save();
      ctx.scale(ps, ps);
      ctx.translate(-viewport.x, -viewport.y);
      ctx.strokeStyle = stroke || 'none';
      if (staticBorderWidth > 0) ctx.lineWidth = staticBorderWidth / scale;
      ctx.fillStyle = fill || 'none';
      // Borders first, then all fills on top.
      const fills = [];
      for (const rect of state.rects.values()) {
        const outer = outsetRect(rect, padding + border);
        if (!rectsIntersect(outer, viewport)) continue;
        if (border > 0) {
          const {x, y, width, height} = insetRect(outer, border / 2);
          ctx.strokeRect(x, y, width, height);
        }
        if (backgroundColor) fills.push(insetRect(outer, border));
      }
      for (const r of fills) ctx.fillRect(r.x, r.y, r.width, r.height);
      ctx.restore();
    },
    get contentRect() {
      if (state.contentRectDirty) {
        let rect = null;
        for (const r of state.rects.values()) rect = rect ? unionRects(rect, r) : r;
        state.contentRect = rect;
        state.contentRectDirty = false;
      }
      return state.contentRect;
    },
    isHidden: () => state.hidden
  });
  return {
    setStyle(next) { Object.assign(state, next); renderer.invalidate(); },
    addOrReplaceRect(id, rect) {
      const current = state.rects.get(id);
      if (current && rectsEqual(rect, current)) return;
      state.rects.set(id, rect);
      state.contentRectDirty = true;
      renderer.invalidate();
    },
    removeRect(id) {
      if (state.rects.delete(id)) { state.contentRectDirty = true; renderer.invalidate(); }
    },
    clear() {
      if (state.rects.size === 0) return;
      state.rects.clear();
      state.contentRect = null;
      state.contentRectDirty = false;
      renderer.invalidate();
    },
    setHidden(hidden) { if (state.hidden !== hidden) { state.hidden = hidden; renderer.invalidate(); } }
  };
}

// ---------------------------------------------------------------------------

/** {size, draw, minScale?, maxScale?} -> {size, ops, minScale?, maxScale?} */
function recordPattern(spec) {
  if (!spec) return undefined;
  const rec = new RecordingContext();
  spec.draw(rec);
  return {
    size: spec.size,
    ops: rec.ops,
    ...(spec.minScale !== undefined && {minScale: spec.minScale}),
    ...(spec.maxScale !== undefined && {maxScale: spec.maxScale})
  };
}

const isInvalidStateError = e => typeof e === 'object' && e !== null && e.name === 'InvalidStateError';

/**
 * A pattern tile ({size, draw}) repeated across the canvas, anchored to the
 * board (e.g. the dot grid). Hidden outside [minScale, maxScale].
 */
export function createPatternLayer(renderer, initial) {
  const pattern = initial != null ? recordPattern(initial) : undefined;
  const state = {...(pattern && {pattern}), dirty: pattern != null, hidden: false};

  function setPattern(next) {
    if (next === state.pattern) return;
    state.dirty = true;
    if (next) state.pattern = next; else delete state.pattern;
    renderer.invalidate();
  }

  // Renders the pattern tile at the current pixel scale into a CanvasPattern.
  function build(ctx, drawCtx) {
    const ps = drawCtx.pixelScale, p = state.pattern;
    if (!p) return;
    if (!Number.isFinite(p.size.width) || !Number.isFinite(p.size.height) || p.size.width <= 0 || p.size.height <= 0) {
      delete state.canvasPattern;
      delete state.pixelScale;
      delete state.tileScale;
      state.dirty = false;
      return;
    }
    if (!Number.isFinite(ps) || ps <= 0) return;
    let w = Math.round(p.size.width * ps), h = Math.round(p.size.height * ps);
    if (!Number.isFinite(w) || !Number.isFinite(h)) return;
    w = Math.max(1, w);
    h = Math.max(1, h);
    const tile = createCanvas(w, h);
    const tileCtx = tile.getContext('2d');
    if (!tileCtx) throw Error('Failed to get canvas 2D context');
    tileCtx.scale(ps, ps);
    applyOps(tileCtx, p.ops, {...drawCtx, invalidate: () => { state.dirty = true; renderer.invalidate(); }});
    let canvasPattern;
    try {
      canvasPattern = ctx.createPattern(tile, 'repeat');
    } catch (e) {
      if (!isInvalidStateError(e)) throw e;
      try {
        canvasPattern = tileCtx.createPattern(tile, 'repeat');
      } catch (e2) {
        if (!isInvalidStateError(e2)) throw e2;
        canvasPattern = null;
      }
    }
    if (canvasPattern) {
      state.canvasPattern = canvasPattern;
      state.pixelScale = ps;
      state.tileScale = {width: w / p.size.width, height: h / p.size.height};
      state.dirty = false;
    }
  }

  renderer.addFacet({
    composite({ctx, canvasSize, offset, drawCtx}) {
      const ps = drawCtx.pixelScale;
      if (state.dirty || state.pixelScale !== ps) build(ctx, drawCtx);
      const p = state.pattern, canvasPattern = state.canvasPattern, tileScale = state.tileScale;
      if (!(p && canvasPattern && tileScale)) return;
      const {width, height} = p.size;
      ctx.save();
      ctx.translate((offset.x < 0 ? width + offset.x % width : offset.x % width) * ps,
        (offset.y < 0 ? height + offset.y % height : offset.y % height) * ps);
      const sx = ps / tileScale.width, sy = ps / tileScale.height;
      ctx.scale(sx, sy);
      const x = -width * tileScale.width, y = -height * tileScale.height;
      ctx.fillStyle = canvasPattern;
      ctx.fillRect(x, y, canvasSize.width / sx - x, canvasSize.height / sy - y);
      ctx.restore();
    },
    redraw({pixelScaleChanged, ctx, drawCtx}) {
      if (pixelScaleChanged && state.pixelScale !== drawCtx.pixelScale) { build(ctx, drawCtx); renderer.invalidate(); }
      return RedrawResult.Done;
    },
    onColorMapChange: () => { state.dirty = true; },
    isHidden: ({scale}) => state.hidden || !state.pattern
      || (state.pattern.minScale !== undefined && scale < state.pattern.minScale)
      || (state.pattern.maxScale !== undefined && scale > state.pattern.maxScale)
  });
  return {
    setPattern(spec) { setPattern(recordPattern(spec)); },
    removePattern() { setPattern(undefined); },
    setHidden(hidden) { if (state.hidden !== hidden) { state.hidden = hidden; renderer.invalidate(); } }
  };
}

// ---------------------------------------------------------------------------
// Scaling labels: text (or ops) of constant screen height sitting above an
// anchor point in board coordinates, clipped to `width` board units and
// truncated with an ellipsis.

const labelRect = (label, scale) => {
  const h = label.staticHeight / scale;
  return {x: label.anchor.x, y: label.anchor.y - h, width: label.width, height: h};
};

const recordOps = draw => {
  if (draw === undefined) return undefined;
  if (draw == null) return null;
  const rec = new RecordingContext();
  draw(rec);
  return rec.ops;
};

function applyLabelChanges(label, changes) {
  if (changes.text !== undefined || changes.font !== undefined) { label.textWidth = undefined; label.prefixWidths = undefined; }
  for (const key of ['anchor', 'width', 'staticHeight', 'text', 'font', 'color', 'ops']) {
    if (changes[key] !== undefined) label[key] = changes[key];
  }
}

const ANCHOR_ANIMATION = 'anchor';

function changeLabel(renderer, state, label, changes, animateOpts) {
  if (changes.anchor !== undefined && label.animation && label.animation.key === ANCHOR_ANIMATION) cancelAnimation(label);
  if (animateOpts) {
    if (changes.anchor == null) console.warn('Only anchor changes can be animated. Ignoring animation.');
    else {
      const from = {...label.anchor}, to = changes.anchor;
      animate(renderer, label, {...animateOpts, key: ANCHOR_ANIMATION}, t => {
        const step = {anchor: lerpPoint(from, to, t)};
        if (!label.animation) console.warn('No active animation for frame label', label.id);
        else if (label.animation.key === ANCHOR_ANIMATION) { applyLabelChanges(label, step); state.contentRectDirty = true; renderer.invalidate(); }
      });
    }
    applyLabelChanges(label, {...changes, anchor: undefined});
  } else applyLabelChanges(label, changes);
  state.contentRectDirty = true;
  renderer.invalidate();
}

/** The longest prefix + "…" fitting `maxWidth`, by binary search over cached widths. */
function truncate(label, maxWidth) {
  const widths = label.prefixWidths, text = label.text;
  if (widths && text) {
    let lo = 0, hi = widths.length - 1;
    while (lo <= hi) {
      const mid = Math.floor((lo + hi) / 2);
      const entry = widths[mid];
      if (!entry) break;
      if (entry[1] <= maxWidth) lo = mid + 1; else hi = mid - 1;
    }
    if (!(hi < 0) && widths[hi]) return text.substring(0, widths[hi][0]).trim() + '…';
  }
  return undefined;
}

function drawLabels({ctx, viewport, scale, devicePixelRatio: dpr, drawCtx}, state) {
  ctx.save();
  ctx.scale(dpr, dpr);
  ctx.translate(-viewport.x * scale, -viewport.y * scale);
  state.labels.forEach(label => {
    if (!rectsIntersect(labelRect(label, scale), viewport)) return;
    const x = label.anchor.x * scale, y = label.anchor.y * scale - label.staticHeight;
    const width = label.width * scale, height = label.staticHeight;
    ctx.save();
    ctx.beginPath();
    ctx.rect(x, y, width, height);
    ctx.clip();
    ctx.beginPath();
    if (label.text != null && label.font != null && label.color != null
        && setFont(ctx, label.font, drawCtx.invalidate, drawCtx.fontLoadTimeoutMs, drawCtx.fontOwner)) {
      if (!label.textWidth && label.text != null && label.font != null) {
        ctx.save();
        ctx.font = label.font;
        label.textWidth = ctx.measureText(label.text).width;
        label.prefixWidths = [];
        for (let i = 0; i < Math.min(label.text.length, 1024); i++) {
          label.prefixWidths.push([i + 1, ctx.measureText(label.text.substring(0, i + 1).trim() + '…').width]);
        }
        ctx.restore();
      }
      const text = (label.textWidth || 0) > width ? truncate(label, width) : label.text;
      if (text) {
        ctx.fillStyle = drawCtx.mapColor?.(label.color) ?? label.color;
        ctx.textBaseline = 'top';
        ctx.fillText(text, x, y);
      }
    }
    if (label.ops != null) { ctx.translate(x, y); applyOps(ctx, label.ops, drawCtx); }
    ctx.restore();
  });
  ctx.restore();
}

export function createLabelLayer(renderer) {
  const labels = new Map();
  const state = {labels, hidden: false, lastId: 0, scale: 1, contentRect: null, contentRectDirty: false};
  const fromSpec = ({id, anchor, width, staticHeight, text, font, color}, ops) =>
    ({id, anchor, width, staticHeight, text: text || null, font: font || null, color: color || null, ops});

  renderer.addFacet({
    composite: params => drawLabels(params, state),
    get contentRect() {
      if (state.contentRectDirty) {
        let rect = null;
        for (const label of labels.values()) { const r = labelRect(label, state.scale); rect = rect ? unionRects(rect, r) : r; }
        state.contentRect = rect;
        state.contentRectDirty = false;
      }
      return state.contentRect;
    },
    onViewportChange: ({scale}) => { if (state.scale !== scale) { state.scale = scale; state.contentRectDirty = true; } },
    isHidden: () => state.hidden
  });

  return {
    /** Adds a label; id defaults to a counter. Returns the id. */
    addScalingLabel(spec) {
      const id = spec.id ?? ++state.lastId;
      if (labels.get(id)) { console.warn('Frame label already exists with id', id); return id; }
      labels.set(id, fromSpec({...spec, id}, recordOps(spec.draw) || null));
      state.contentRectDirty = true;
      renderer.invalidate();
      return id;
    },
    addOrReplaceScalingLabel(spec) {
      const ops = recordOps(spec.draw) || null;
      const label = labels.get(spec.id);
      if (label) {
        const {id, ...changes} = fromSpec(spec, ops);
        changeLabel(renderer, state, label, changes, spec.animate);
      } else {
        labels.set(spec.id, fromSpec(spec, ops));
        state.contentRectDirty = true;
        renderer.invalidate();
      }
      return spec.id;
    },
    updateScalingLabel({id, anchor, width, staticHeight, text, font, color, draw, animate: animateOpts}) {
      const label = labels.get(id);
      if (label) changeLabel(renderer, state, label, {anchor, width, staticHeight, text, font, color, ops: recordOps(draw)}, animateOpts);
    },
    removeScalingLabel(id) {
      if (labels.delete(id)) { state.contentRectDirty = true; renderer.invalidate(); }
    },
    clear() {
      labels.clear();
      state.contentRect = null;
      state.contentRectDirty = false;
      renderer.invalidate();
    },
    setHidden(hidden) { if (state.hidden !== hidden) { state.hidden = hidden; renderer.invalidate(); } }
  };
}

// ---------------------------------------------------------------------------

/** Fills the whole canvas with a color (the board background). */
export function createFillLayer(renderer, color) {
  let hidden = false;
  renderer.addFacet({
    composite({ctx, canvasSize, drawCtx}) {
      ctx.fillStyle = drawCtx.mapColor?.(color) ?? color;
      ctx.fillRect(0, 0, canvasSize.width, canvasSize.height);
    },
    isHidden: () => hidden
  });
  return {
    setColor(next) { if (next !== color) { color = next; renderer.invalidate(); } },
    setHidden(next) { if (hidden !== next) { hidden = next; renderer.invalidate(); } }
  };
}
