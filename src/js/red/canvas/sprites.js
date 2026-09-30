// The sprite layer: the board's objects are sprites (recorded ops at a rect),
// bucketed into square tiles of `tileSize` board units. Each tile is either
// cached (drawn once onto an offscreen canvas, then blitted every composite)
// or direct (its sprites replayed onto the onscreen canvas every composite).
// A periodic rebalance caches the most expensive tiles, up to maxCachedTiles,
// and leaves cheap or animated ones direct.
//
// Sprites can have a parent: children sort right above it, inherit its alpha,
// and are clipped to its childrenClipShape (unless ignoreParentClip).
import {Bottom, compareZ, intersectShapes, isRectShape, pathData, pathX, pathY, shapeBoundingRect, shapeList, shapesEqual, translateShape} from './clip.js';
import {estimateCost} from './cost.js';
import {RecordingContext, applyOps} from './ops.js';
import {RedrawResult, budgetSpent} from './renderer.js';
import {animate, cancelAnimation} from './timing.js';
import {boundsContainPoint, createCanvas, lerpRect, now, pointsEqual, rectContainsPoint, rectsEqual, rectsIntersect, unionRects} from './util.js';

export const DEFAULT_TILE_OPTIONS = {
  tileSize: 2048,
  minTileSize: 128,                  // smallest cache canvas, in pixels
  forceDirectDrawScaleThreshold: 0.5, // above this pixel scale, draw everything direct
  maxCachedTiles: 1024,
  warmViewportRatio: 2,              // keep tiles this many viewports around fresh
  debugOutlineActiveTiles: false,
  debugShowTileSize: false,
  debugLogCache: false,
  debugHighlightSpriteUpdates: false,
  rebalanceInterval: 500,
  delayedDirtyRedraw: false          // draw dirty cached tiles direct until the next redraw
};

const TILE_PADDING = 2; // pixels around a cache canvas, so blits can be snapped to device pixels
const liveLayers = new Set(); // for the tile memory stats panel

// ---------------------------------------------------------------------------
// Drawing one sprite

function drawSprite(ctx, sprite, drawCtx) {
  if (sprite.hidden || sprite.clip == null) return;
  const alpha = sprite.alpha != null ? sprite.alpha : sprite.inheritedAlpha;
  let previousAlpha;
  if (alpha != null) { previousAlpha = ctx.globalAlpha; ctx.globalAlpha = alpha; }
  ctx.save();
  ctx.beginPath();
  for (const shape of shapeList(sprite.clip)) {
    ctx.beginPath();
    if (isRectShape(shape)) { ctx.rect(shape.x, shape.y, shape.width, shape.height); ctx.clip(); }
    else {
      ctx.translate(pathX(shape), pathY(shape));
      ctx.clip(new Path2D(pathData(shape)));
      ctx.translate(-pathX(shape), -pathY(shape));
    }
  }
  if (!(isRectShape(sprite.clip) && rectsEqual(sprite.clip, sprite.rect))) {
    ctx.beginPath();
    ctx.rect(sprite.rect.x, sprite.rect.y, sprite.rect.width, sprite.rect.height);
    ctx.clip();
  }
  ctx.translate(sprite.rect.x, sprite.rect.y);
  ctx.beginPath();
  applyOps(ctx, sprite.ops, drawCtx);
  ctx.restore();
  if (previousAlpha) ctx.globalAlpha = previousAlpha;
}

// ---------------------------------------------------------------------------
// Tile canvases, pooled while they all have the same size

function takePooledCanvas(layer, size) {
  if (layer.poolSize != null && size.height === layer.poolSize.height && size.width === layer.poolSize.width) {
    const canvas = layer.canvasPool.pop();
    if (canvas) {
      const ctx = canvas.getContext('2d');
      if (ctx) { ctx.resetTransform(); return canvas; }
      layer.canvasPool = [];
      delete layer.poolSize;
    }
  } else {
    layer.canvasPool = [];
    layer.poolSize = size;
  }
  return createCanvas(size.width, size.height);
}

function releaseTileCanvas(layer, tile) {
  if (!tile.canvas) return;
  const canvas = tile.canvas, size = {width: canvas.width, height: canvas.height};
  if (layer.poolSize == null || size.height !== layer.poolSize.height || size.width !== layer.poolSize.width) {
    layer.canvasPool = [];
    layer.poolSize = size;
  }
  layer.canvasPool.push(canvas);
  tile.canvas = undefined;
  tile.ctx = undefined;
  layer.cachedCount--;
}

const tileKey = pos => `${pos.x},${pos.y}`;

/** Cache canvas size for a pixel scale, capped where tiles go direct anyway. */
function tileSizing(layer, pixelScale, devicePixelRatio) {
  const size = layer.tileSize;
  let px = Math.max(Math.round(size * pixelScale), layer.minTileSize);
  px = Math.min(px, Math.max(1, Math.round(size * layer.forceDirectDrawScaleThreshold * Math.max(devicePixelRatio, 1e-6))));
  return {tilePixelSize: px, tileScale: px / size};
}

function allocateTileCanvas(renderer, layer, tile, tilePixelSize, scale, fromPool) {
  const hadCanvas = tile.canvas !== undefined;
  const size = tilePixelSize + TILE_PADDING * 2;
  const canvas = fromPool ? takePooledCanvas(layer, {width: size, height: size}) : createCanvas(size, size);
  const ctx = canvas.getContext('2d');
  if (ctx) {
    canvas.oncontextlost = () => {
      tile.canvas = undefined;
      tile.ctx = undefined;
      tile.padding = undefined;
      layer.cachedCount--;
      tile.dirty = true;
      renderer.invalidate();
    };
    const tileSize = layer.tileSize;
    tile.scale = scale;
    tile.padding = TILE_PADDING;
    ctx.scale(scale, scale);
    ctx.translate(TILE_PADDING / scale - tile.pos.x * tileSize, TILE_PADDING / scale - tile.pos.y * tileSize);
    tile.canvas = canvas;
    tile.ctx = ctx;
    if (!hadCanvas) layer.cachedCount++;
    return ctx;
  }
  // Out of canvas memory: fall back to direct drawing.
  tile.direct = true;
  tile.dirty = true;
  layer.needsRebalance = true;
  layer.canvasPool = [];
  delete layer.poolSize;
  renderer.invalidate();
}

function tileContext(renderer, layer, tile) {
  const {tileScale, tilePixelSize} = layer;
  return tile.ctx === undefined || tile.scale !== tileScale || tile.padding !== TILE_PADDING
    ? allocateTileCanvas(renderer, layer, tile, tilePixelSize, tileScale, true)
    : tile.ctx;
}

// ---------------------------------------------------------------------------
// Tile lookup

const getTile = (layer, pos) => layer.tiles.get(tileKey(pos));

function ensureTile(layer, pos) {
  const key = tileKey(pos);
  const existing = layer.tiles.get(key);
  if (existing) return existing;
  const size = layer.tileSize;
  const tile = {
    pos,
    sprites: [],   // sorted by z
    rect: {x: pos.x * size, y: pos.y * size, width: size, height: size},
    dirty: true,
    cost: 0,       // estimated µs to draw direct; -1 when animated
    direct: false,
    costDirty: true
  };
  layer.tiles.set(key, tile);
  layer.needsRebalance = true;
  return tile;
}

/** Tile coordinates covering `rect` (inclusive). */
function tileBounds(layer, rect) {
  const size = layer.tileSize;
  return {
    minX: Math.floor(rect.x / size), minY: Math.floor(rect.y / size),
    maxX: Math.floor((rect.x + rect.width) / size), maxY: Math.floor((rect.y + rect.height) / size)
  };
}

function forEachTilePos(layer, rect, f) {
  const b = tileBounds(layer, rect);
  for (let y = b.minY; y <= b.maxY; y++) for (let x = b.minX; x <= b.maxX; x++) f({x, y});
}

function forEachTile(layer, rect, f) {
  forEachTilePos(layer, rect, pos => {
    const tile = getTile(layer, pos);
    if (tile) f(pos, tile);
  });
}

/** `rect` with its edges rounded to device pixels. */
function snapRect({x, y, width, height}, dpr) {
  const origin = {x: Math.round(x * dpr) / dpr, y: Math.round(y * dpr) / dpr};
  return {...origin, width: Math.round((x + width) * dpr) / dpr - origin.x, height: Math.round((y + height) * dpr) / dpr - origin.y};
}

// ---------------------------------------------------------------------------
// Drawing tiles

function drawTileToCache(renderer, layer, tile, drawCtx, opts = {}) {
  const ctx = opts.ctx || tileContext(renderer, layer, tile);
  if (!ctx) return false;
  const pixelScale = opts.pixelScale || tile.scale || drawCtx.pixelScale;
  const alpha = layer.alpha, rect = tile.rect;
  const tileDrawCtx = {
    ...drawCtx,
    pixelScale,
    invalidate: opts.noInvalidate ? () => {} : () => { tile.dirty = true; renderer.invalidate(); },
    fontOwner: tile
  };
  const pad = (tile.padding ?? 0) / (tile.scale ?? pixelScale);
  ctx.clearRect(rect.x - pad, rect.y - pad, rect.width + pad * 2, rect.height + pad * 2);
  ctx.globalAlpha = alpha;
  tile.alpha = alpha;
  tile.sprites.forEach(sprite => drawSprite(ctx, sprite, tileDrawCtx));
  tile.dirty = false;
  return true;
}

function drawTileDirect(renderer, layer, {tile, dest, ctx, drawCtx, devicePixelRatio}) {
  const alpha = layer.alpha, size = layer.tileSize;
  const invalidateTile = () => { tile.dirty = true; renderer.invalidate(); };
  const clip = snapRect(dest, devicePixelRatio);
  ctx.save();
  ctx.beginPath();
  ctx.rect(clip.x, clip.y, clip.width, clip.height);
  ctx.clip();
  ctx.translate(dest.x, dest.y);
  ctx.scale(dest.width / size, dest.height / size);
  ctx.translate(-tile.pos.x * size, -tile.pos.y * size);
  ctx.globalAlpha = alpha;
  tile.sprites.forEach(sprite => drawSprite(ctx, sprite, {...drawCtx, invalidate: invalidateTile, fontOwner: tile}));
  ctx.restore();
}

/** Blits a tile's cache canvas to `dest` (screen px); returns the rect drawn. */
function blitTile(layer, {tile, dest, pixelScale, ctx, devicePixelRatio, scale}) {
  const canvas = tile.canvas;
  if (!canvas) return dest;
  const pad = tile.padding ?? 0, tileScale = tile.scale;
  if (pad > 0 && tileScale != null) {
    // Snap to device pixels, sampling into the padding, when it covers the overhang.
    const snapped = snapRect(dest, devicePixelRatio), ratio = tileScale / scale;
    const overhang = Math.max(Math.max(dest.x - snapped.x, 0), Math.max(dest.y - snapped.y, 0),
      Math.max(snapped.x + snapped.width - (dest.x + dest.width), 0), Math.max(snapped.y + snapped.height - (dest.y + dest.height), 0));
    if (overhang * ratio <= pad + 1e-6) {
      ctx.drawImage(canvas, pad + (snapped.x - dest.x) * ratio, pad + (snapped.y - dest.y) * ratio, snapped.width * ratio,
        snapped.height * ratio, snapped.x, snapped.y, snapped.width, snapped.height);
      return snapped;
    }
  }
  const target = layer.tileScale > pixelScale + 1e-6 ? snapRect(dest, devicePixelRatio) : dest;
  ctx.drawImage(canvas, pad, pad, canvas.width - pad * 2, canvas.height - pad * 2, target.x, target.y, target.width, target.height);
  return target;
}

function drawUpdateHighlights(renderer, layer, {ctx, viewport, drawCtx}) {
  const updates = layer.recentUpdates;
  if (updates.size === 0) return;
  const t = now(), ps = drawCtx.pixelScale;
  ctx.save();
  ctx.scale(ps, ps);
  ctx.translate(-viewport.x, -viewport.y);
  for (const [id, {rect, time}] of updates) {
    const age = (t - time) / 500;
    if (age >= 1) updates.delete(id);
    else if (rectsIntersect(rect, viewport)) {
      ctx.fillStyle = `rgba(0,0,255,${0.2 * (1 - age)})`;
      ctx.fillRect(rect.x, rect.y, rect.width, rect.height);
    }
  }
  ctx.restore();
  if (updates.size > 0) renderer.invalidate();
}

function compositeTiles(renderer, layer, params) {
  const {ctx, viewport, scale, devicePixelRatio: dpr, drawCtx} = params;
  const visible = layer.visibleTiles, alpha = layer.alpha, threshold = layer.forceDirectDrawScaleThreshold;
  const originX = -viewport.x * scale, originY = -viewport.y * scale, tileScreenSize = layer.tileSize * scale;
  ctx.save();
  ctx.scale(dpr, dpr);
  const pixelScale = drawCtx.pixelScale, forceDirect = scale > threshold;
  let anyDelayed = false;
  const draw = tile => {
    const {x, y} = tile.pos;
    const dest = {x: x * tileScreenSize + originX, y: y * tileScreenSize + originY, width: tileScreenSize, height: tileScreenSize};
    let drawn = dest;
    const stale = tile.dirty || tile.alpha !== alpha;
    const delayed = !tile.direct && stale && layer.delayedDirtyRedraw;
    if (tile.direct || delayed || forceDirect) {
      drawTileDirect(renderer, layer, {tile, ctx, dest, devicePixelRatio: dpr, drawCtx});
      if (delayed) anyDelayed = true;
    } else if (stale && !drawTileToCache(renderer, layer, tile, drawCtx)) {
      drawTileDirect(renderer, layer, {tile, ctx, dest, devicePixelRatio: dpr, drawCtx});
    } else {
      drawn = blitTile(layer, {tile, ctx, dest, pixelScale, devicePixelRatio: dpr, scale});
    }
    const debugColor = tile.direct ? 'green' : delayed ? 'orange' : forceDirect ? 'magenta' : null;
    if (layer.debugShowTileSize) {
      ctx.fillStyle = debugColor ?? 'blue';
      ctx.font = '8px sans-serif';
      const label = tile.direct || forceDirect ? 'direct' : delayed ? 'dirty' : `${tile.canvas?.width}px`;
      const costLabel = renderer.costs
        ? tile.cost < 0 ? ' (anim)' : forceDirect ? ` (>scale ${threshold})` : tile.cost > 0 ? ` (${tile.cost.toFixed(2) + 'µs'})` : ''
        : '';
      ctx.fillText(label + costLabel, drawn.x + 1, drawn.y + 8);
    }
    if (layer.debugOutlineActiveTiles) {
      ctx.strokeStyle = tile.direct ? '#00ff0033' : delayed ? '#ff990033' : forceDirect ? '#ff00ff33' : '#ff000033';
      ctx.strokeRect(drawn.x, drawn.y, drawn.width, drawn.height);
      ctx.fillStyle = debugColor ?? 'red';
      ctx.font = '8px sans-serif';
      ctx.fillText(`${x},${y}`, drawn.x + 1, drawn.y + 8 + (layer.debugShowTileSize ? 8 : 0));
    }
  };
  // Walk whichever is smaller: the visible grid or the tile map.
  if ((visible.maxX - visible.minX + 1) * (visible.maxY - visible.minY + 1) <= layer.tiles.size) {
    for (let y = visible.minY; y <= visible.maxY; y++) for (let x = visible.minX; x <= visible.maxX; x++) {
      const tile = getTile(layer, {x, y});
      if (tile) draw(tile);
    }
  } else {
    for (const tile of layer.tiles.values()) if (boundsContainPoint(visible, tile.pos)) draw(tile);
  }
  ctx.restore();
  if (layer.debugHighlightSpriteUpdates) drawUpdateHighlights(renderer, layer, params);
  if (anyDelayed) renderer.invalidateRedraw();
  scheduleRebalance(renderer, layer, scale, drawCtx);
}

// ---------------------------------------------------------------------------
// Viewport tracking

function updateVisibleTiles(layer, {viewport, scale, canvasWidth, canvasHeight, devicePixelRatio: dpr}) {
  const size = layer.tileSize, ox = -viewport.x * scale, oy = -viewport.y * scale;
  const minX = Math.floor(-ox / scale / size), minY = Math.floor(-oy / scale / size);
  layer.visibleTiles = {
    minX, minY,
    maxX: minX + Math.ceil((canvasWidth / dpr - (minX * size * scale + ox)) / scale / size) - 1,
    maxY: minY + Math.ceil((canvasHeight / dpr - (minY * size * scale + oy)) / scale / size) - 1
  };
  const ratio = layer.warmViewportRatio, v = layer.visibleTiles;
  if (ratio > 1) {
    const dx = Math.ceil((ratio - 1) * (v.maxX - v.minX + 1) / 2), dy = Math.ceil((ratio - 1) * (v.maxY - v.minY + 1) / 2);
    layer.warmTiles = {minX: v.minX - dx, minY: v.minY - dy, maxX: v.maxX + dx, maxY: v.maxY + dy};
  } else layer.warmTiles = v;
}

// ---------------------------------------------------------------------------
// Rebalancing: which tiles get cache canvases

const formatMicros = n => n.toFixed(2) + 'µs';

function updateTileCost(renderer, tile, images) {
  if (!tile.costDirty || !renderer.costs) return;
  const costs = renderer.costs;
  let total = 0;
  for (const sprite of tile.sprites) {
    if (!sprite) continue;
    const cost = estimateCost(sprite.ops, costs, images);
    if (cost === -1) { total = -1; break; }
    total += costs.spriteOverhead + cost;
  }
  if (total !== tile.cost) tile.cost = total;
  tile.costDirty = false;
}

function shouldRebalance(renderer, layer) {
  const n = layer.tiles.size;
  return renderer.costs && layer.rebalanceInterval > 0 && layer.maxCachedTiles > 0 && (n > layer.maxCachedTiles || layer.cachedCount < n);
}

function scheduleRebalance(renderer, layer, scale, drawCtx) {
  if (layer.needsRebalance && shouldRebalance(renderer, layer) && !layer.rebalanceTimer) {
    layer.rebalanceTimer = setTimeout(() => {
      layer.rebalanceTimer = 0;
      rebalance(renderer, layer, drawCtx.images);
      if (!(scale > layer.forceDirectDrawScaleThreshold)) renderer.invalidate();
    }, layer.rebalanceInterval);
  }
}

function rebalance(renderer, layer, images) {
  if (!shouldRebalance(renderer, layer)) return;
  const max = layer.maxCachedTiles, costs = renderer.costs;
  if (!costs) return;
  layer.needsRebalance = false;
  const start = performance.now();
  const tiles = [...layer.tiles.values()];
  for (const tile of tiles) updateTileCost(renderer, tile, images);
  const byCost = tiles.sort((a, b) => b.cost - a.cost);
  const log = layer.debugLogCache;
  let promoted = 0, demoted = 0, cached = 0;
  for (let i = 0; i < byCost.length; i++) {
    const tile = byCost[i];
    if (!tile) continue;
    const cheap = tile.cost >= 0 && tile.cost < costs.tileComposite;
    const animated = tile.cost < 0;
    const cache = !cheap && !animated && (max <= 0 || i < max);
    if (cache && tile.direct) {
      tile.direct = false;
      tile.dirty = true;
      if (log) console.log(`[rebalance] promote ${tileKey(tile.pos)} to cached (${formatMicros(tile.cost)})`);
      promoted++;
    } else if (!cache && !tile.direct) {
      if (log) console.log(cheap
        ? `[rebalance] demote ${tileKey(tile.pos)} to direct — cheap tile (${formatMicros(tile.cost)} < threshold:${formatMicros(costs.tileComposite)})`
        : `[rebalance] demote ${tileKey(tile.pos)} to direct (${formatMicros(tile.cost)})`);
      releaseTileCanvas(layer, tile);
      tile.direct = true;
      demoted++;
    }
    if (!tile.direct) cached++;
  }
  if (log) console.log(`[rebalance] ${performance.now() - start}ms, tiles: ${byCost.length}, promoted: ${promoted}, demoted: ${demoted}, cached: ${cached}`);
}

// ---------------------------------------------------------------------------
// Redraw and predraw (refreshing caches off the composite path)

const nextFrame = () => new Promise(requestAnimationFrame);

async function predrawTiles(renderer, layer, {devicePixelRatio: dpr, minScale, drawCtx, redrawBudget}) {
  let frames = 1, frameStart = now(), atMinScale = 0;
  const warm = layer.warmTiles, minPixelScale = minScale * dpr;
  const {tilePixelSize, tileScale} = tileSizing(layer, minPixelScale, dpr);
  for (const tile of [...layer.tiles.values()]) {
    if (layer.tiles.get(tileKey(tile.pos)) !== tile || tile.direct) continue;
    if (tile.canvas == null) {
      if (layer.maxCachedTiles > 0 && layer.cachedCount >= layer.maxCachedTiles) { tile.direct = true; continue; }
      if (boundsContainPoint(warm, tile.pos)) drawTileToCache(renderer, layer, tile, drawCtx);
      else {
        // Offscreen tiles are cached at the minimum scale, to be blitted while zooming out.
        const ctx = allocateTileCanvas(renderer, layer, tile, tilePixelSize, tileScale);
        if (ctx) { drawTileToCache(renderer, layer, tile, drawCtx, {pixelScale: minPixelScale, ctx, noInvalidate: true}); atMinScale++; }
      }
    }
    if (frameStart + redrawBudget < now()) { await nextFrame(); frameStart = now(); frames++; }
  }
  if (layer.debugLogCache) console.log(`[predraw] warm tiles: ${warm.maxX - warm.minX + 1}x${warm.maxY - warm.minY + 1} | min scale: ${atMinScale} | frames: ${frames}`);
}

function redrawTiles(renderer, layer, {frameStart, redrawBudget, pixelScaleChanged, viewportChanged, minScale, devicePixelRatio: dpr, drawCtx}) {
  const warm = layer.warmTiles, alpha = layer.alpha, max = layer.maxCachedTiles;
  if (pixelScaleChanged || viewportChanged) { layer.redrawnCount = 0; layer.downscaledCount = 0; }
  const cachedAtThisScale = !(drawCtx.pixelScale / dpr > layer.forceDirectDrawScaleThreshold);
  let redrawn = 0;
  const refresh = tile => {
    if (tile.direct || (!tile.dirty && tile.scale === layer.tileScale && tile.alpha === alpha)) return false;
    if (!tile.canvas && max > 0 && layer.cachedCount >= max) { tile.direct = true; layer.needsRebalance = true; return false; }
    if (!drawTileToCache(renderer, layer, tile, drawCtx)) return false;
    redrawn++;
    layer.redrawnCount++;
    return true;
  };
  const partial = () => { if (cachedAtThisScale) renderer.invalidate(); return RedrawResult.Partial; };
  // Stale warm tiles first.
  if ((warm.maxX - warm.minX + 1) * (warm.maxY - warm.minY + 1) <= layer.tiles.size) {
    layer.resumeAt = {x: warm.minX, y: warm.minY};
    const at = layer.resumeAt;
    for (let y = at.y; y <= warm.maxY; y++) {
      for (let x = at.x; x <= warm.maxX; x++) {
        const tile = getTile(layer, {x, y});
        if (tile && refresh(tile) && budgetSpent(redrawBudget, frameStart)) {
          layer.resumeAt = {x: x + 1, y};
          return partial();
        }
      }
      at.x = warm.minX;
    }
  } else {
    for (const tile of layer.tiles.values()) {
      if (boundsContainPoint(warm, tile.pos) && refresh(tile) && budgetSpent(redrawBudget, frameStart)) return partial();
    }
  }
  // Then shrink caches of tiles outside the warm area to the minimum scale.
  const minPixelScale = minScale * dpr;
  const {tilePixelSize, tileScale} = tileSizing(layer, minPixelScale, dpr);
  for (const tile of layer.tiles.values()) {
    if (tile.direct || tile.canvas == null) continue;
    if (boundsContainPoint(warm, tile.pos)) continue;
    if (tile.scale != null && tile.scale <= tileScale) continue;
    releaseTileCanvas(layer, tile);
    const ctx = allocateTileCanvas(renderer, layer, tile, tilePixelSize, tileScale);
    if (ctx) {
      drawTileToCache(renderer, layer, tile, drawCtx, {pixelScale: minPixelScale, ctx, noInvalidate: true});
      layer.downscaledCount++;
      if (budgetSpent(redrawBudget, frameStart)) return partial();
    }
  }
  if (redrawn > 0 && cachedAtThisScale) renderer.invalidate();
  if (layer.debugLogCache) console.log(`[redraw] warm tiles: ${warm.maxX - warm.minX + 1}x${warm.maxY - warm.minY + 1} | redrawn: ${layer.redrawnCount} | downscaled: ${layer.downscaledCount}`);
  return RedrawResult.Done;
}

// ---------------------------------------------------------------------------
// Sprite hierarchy

function ancestors(layer, sprite, seen) {
  const parentId = sprite.parentId;
  if (parentId == null) return [];
  if (seen?.has(parentId)) { console.warn('Loop detected in sprite hierarchy: ' + JSON.stringify([...seen])); return []; }
  const parent = layer.sprites.get(parentId);
  if (parent == null) return [];
  if (seen == null) seen = new Set([sprite.id]); else seen.add(sprite.id);
  return [parent, ...ancestors(layer, parent, seen)];
}

function addChild(layer, sprite) {
  if (sprite.parentId == null) return;
  const siblings = layer.children.get(sprite.parentId);
  if (siblings) siblings.add(sprite); else layer.children.set(sprite.parentId, new Set([sprite]));
}

function removeChild(layer, sprite) {
  if (sprite.parentId == null) return;
  const siblings = layer.children.get(sprite.parentId);
  if (siblings) { siblings.delete(sprite); if (siblings.size === 0) layer.children.delete(sprite.parentId); }
}

function setParent(layer, sprite, parentId) {
  removeChild(layer, sprite);
  sprite.parentId = parentId;
  addChild(layer, sprite);
}

/** Adds the tiles under every descendant of `sprite` to `tiles`. */
function collectDescendantTiles(layer, sprite, tiles = new Set()) {
  const stack = [sprite], visited = new Set();
  while (stack.length > 0) {
    const s = stack.pop();
    if (!s) break;
    if (visited.has(s.id)) { console.warn('Loop detected in sprite hierarchy', JSON.stringify(s)); continue; }
    visited.add(s.id);
    layer.children.get(s.id)?.forEach(child => {
      forEachTile(layer, child.rect, (pos, tile) => { tiles.add(tile); });
      stack.push(child);
    });
  }
}

/**
 * Recomputes `sprite.clip` (the shape it's drawn within: its rect, narrowed
 * by its ancestors' childrenClipShapes) and its inherited alpha.
 */
function applyParentClip(layer, sprite, parent) {
  const previousClip = sprite.clip;
  sprite.clip = sprite.rect;
  if (parent == null) {
    sprite.inheritedClip = undefined;
    sprite.inheritedAlpha = undefined;
    return;
  }
  if ((parent.childrenClipShape == null && parent.inheritedClip == null) || sprite.ignoreParentClip) {
    sprite.inheritedClip = undefined;
  } else {
    if (parent.childrenClipShape) {
      sprite.clip = translateShape(parent.childrenClipShape, parent.rect);
      if (parent.inheritedClip) sprite.clip = intersectShapes(sprite.clip, parent.inheritedClip);
      sprite.inheritedClip = sprite.clip;
    } else if (parent.inheritedClip) {
      sprite.clip = parent.inheritedClip;
      sprite.inheritedClip = sprite.clip;
    }
    if (sprite.clip != null) sprite.clip = intersectShapes(sprite.clip, sprite.rect);
  }
  const clipChanged = !shapesEqual(previousClip ?? null, sprite.clip ?? null);
  const previousAlpha = sprite.inheritedAlpha;
  sprite.inheritedAlpha = parent.alpha != null ? parent.alpha : parent.inheritedAlpha;
  if (clipChanged || previousAlpha !== sprite.inheritedAlpha) {
    forEachTile(layer, sprite.rect, (pos, tile) => { tile.dirty = true; tile.costDirty = true; });
    layer.needsRebalance = true;
  }
}

const updateInheritedClip = (layer, sprite) =>
  applyParentClip(layer, sprite, sprite.parentId == null ? undefined : layer.sprites.get(sprite.parentId));

function propagateToChildren(layer, sprite, visited) {
  const children = layer.children.get(sprite.id);
  if (children == null) return;
  if (visited == null) visited = new Set([sprite.id]);
  children.forEach(child => {
    let seen = visited;
    if (seen == null) seen = new Set([child.id]);
    else if (seen.has(child.id)) { console.warn('Loop detected in sprite hierarchy: ' + JSON.stringify([...seen])); seen = undefined; }
    else seen.add(child.id);
    if (seen !== undefined) { applyParentClip(layer, child, sprite); propagateToChildren(layer, child, seen); }
  });
}

// ---------------------------------------------------------------------------
// z-order within tiles

/** Sort key: children sort as [...ancestor zIndexes, Bottom, own zIndex]. */
function effectiveZ(layer, sprite) {
  const z = sprite.zIndex;
  if (sprite.parentId == null) return z;
  const key = [z];
  ancestors(layer, sprite).forEach(a => { key.unshift(a.zIndex, Bottom); });
  return key;
}

function sortTile(layer, tile) {
  tile.sprites.sort((a, b) => compareZ(effectiveZ(layer, a), effectiveZ(layer, b)));
  tile.dirty = true;
  tile.costDirty = true;
  layer.needsRebalance = true;
}

/** Re-sorts the tiles under `sprite` (unless skipOwn) and under its descendants. */
function resortAround(layer, sprite, skipOwn = false) {
  const tiles = new Set();
  if (!skipOwn) forEachTile(layer, sprite.rect, (pos, tile) => { tiles.add(tile); });
  collectDescendantTiles(layer, sprite, tiles);
  tiles.forEach(tile => sortTile(layer, tile));
}

function updateTileContentRect(layer, tile) {
  let rect = null;
  for (const s of tile.sprites) if (!s.hidden) rect = rect ? unionRects(rect, s.rect) : s.rect;
  if (rect) tile.contentRect = rect; else delete tile.contentRect;
  layer.contentRectDirty = true;
}

function insertIntoTile(layer, sprite, tile) {
  const z = effectiveZ(layer, sprite);
  // Binary search for the position after equal keys. (A zIndex of 0 is
  // falsy, so such sprites are simply appended - as in the original.)
  if (z) {
    let lo = 0, hi = tile.sprites.length;
    while (lo < hi) {
      const mid = (lo + hi) >>> 1;
      const other = tile.sprites[mid];
      if (!other) break;
      if (compareZ(effectiveZ(layer, other), z) <= 0) lo = mid + 1; else hi = mid;
    }
    tile.sprites.splice(lo, 0, sprite);
  } else tile.sprites.push(sprite);
  tile.dirty = true;
  tile.costDirty = true;
  updateTileContentRect(layer, tile);
  layer.needsRebalance = true;
}

function removeFromTile(layer, sprite, pos) {
  const key = tileKey(pos);
  const tile = layer.tiles.get(key);
  if (!tile) return;
  const i = tile.sprites.indexOf(sprite);
  if (i > -1) tile.sprites.splice(i, 1);
  if (tile.sprites.length === 0) {
    releaseTileCanvas(layer, tile);
    layer.tiles.delete(key);
    layer.contentRectDirty = true;
  } else {
    tile.dirty = true;
    tile.costDirty = true;
    updateTileContentRect(layer, tile);
  }
  layer.needsRebalance = true;
}

// ---------------------------------------------------------------------------
// Adding, changing, removing sprites

function addSprite(layer, sprite) {
  layer.sprites.set(sprite.id, sprite);
  addChild(layer, sprite);
  forEachTilePos(layer, sprite.rect, pos => insertIntoTile(layer, sprite, ensureTile(layer, pos)));
  updateInheritedClip(layer, sprite);
  const children = layer.children.get(sprite.id);
  if (children != null && children.size > 0) {
    resortAround(layer, sprite, true);
    propagateToChildren(layer, sprite);
  }
}

function record(draw) {
  const ctx = new RecordingContext();
  draw(ctx);
  return ctx.ops;
}

/** Adds a sprite; id and zIndex default to increasing counters. Returns the id. */
function createSprite(renderer, layer, {id, rect, draw, zIndex, parentId, alpha, hidden, childrenClipShape, ignoreParentClip}) {
  if (id == null) id = ++layer.lastId;
  if (zIndex == null) zIndex = ++layer.lastZ;
  const sprite = {
    id, rect, ops: record(draw), zIndex,
    parentId: parentId === undefined ? null : parentId,
    alpha: alpha ?? null,
    hidden: hidden ?? false,
    childrenClipShape: childrenClipShape === undefined ? null : childrenClipShape,
    ignoreParentClip: ignoreParentClip ?? false
  };
  if (layer.sprites.get(sprite.id)) console.warn('Sprite already exists with id', sprite.id);
  else { addSprite(layer, sprite); renderer.invalidate(); }
  return id;
}

function addOrReplaceSprite(renderer, layer, {id, rect, draw, zIndex, parentId, alpha, hidden, childrenClipShape, ignoreParentClip, animate}) {
  const sprite = {
    id, rect, ops: record(draw), zIndex,
    parentId: parentId === undefined ? null : parentId,
    hidden,
    alpha: alpha ?? null,
    childrenClipShape: childrenClipShape === undefined ? null : childrenClipShape,
    ignoreParentClip: ignoreParentClip ?? false
  };
  const existing = layer.sprites.get(sprite.id);
  if (existing) changeSprite(renderer, layer, existing, sprite, animate);
  else { addSprite(layer, sprite); renderer.invalidate(); }
  return id;
}

/** Applies the defined fields of `changes`; returns whether anything changed. */
function applySpriteChanges(layer, sprite, {rect, ops, zIndex, parentId, alpha, hidden, childrenClipShape, ignoreParentClip}) {
  const rectChanged = rect !== undefined && !rectsEqual(rect, sprite.rect);
  const opsChanged = ops !== undefined;
  const zChanged = zIndex !== undefined && compareZ(zIndex, sprite.zIndex) !== 0;
  const parentChanged = parentId !== undefined && parentId !== sprite.parentId;
  const alphaChanged = alpha !== undefined && alpha !== sprite.alpha;
  const hiddenChanged = hidden !== undefined && hidden !== sprite.hidden;
  const clipShapeChanged = childrenClipShape !== undefined && !shapesEqual(childrenClipShape, sprite.childrenClipShape);
  const ignoreClipChanged = ignoreParentClip !== undefined && ignoreParentClip !== sprite.ignoreParentClip;
  if (!(rectChanged || opsChanged || zChanged || parentChanged || alphaChanged || hiddenChanged || clipShapeChanged || ignoreClipChanged)) return false;
  if (opsChanged) sprite.ops = ops;
  if (zChanged) sprite.zIndex = zIndex;
  if (parentChanged) setParent(layer, sprite, parentId);
  if (alphaChanged) sprite.alpha = alpha;
  if (hiddenChanged) sprite.hidden = hidden;
  if (clipShapeChanged) sprite.childrenClipShape = childrenClipShape;
  if (ignoreClipChanged) sprite.ignoreParentClip = ignoreParentClip;
  const reorder = zChanged || parentChanged;
  if (rectChanged) {
    // Move between tiles, touching only those it enters or leaves (all of them when re-sorting).
    const oldBounds = tileBounds(layer, sprite.rect), newBounds = tileBounds(layer, rect);
    forEachTilePos(layer, sprite.rect, pos => {
      if (reorder || !boundsContainPoint(newBounds, pos)) removeFromTile(layer, sprite, pos);
    });
    sprite.rect = rect;
    forEachTilePos(layer, rect, pos => {
      const tile = ensureTile(layer, pos);
      if (reorder || !boundsContainPoint(oldBounds, pos)) insertIntoTile(layer, sprite, tile);
      tile.dirty = true;
      tile.costDirty = true;
      updateTileContentRect(layer, tile);
    });
    layer.needsRebalance = true;
    if (reorder) resortAround(layer, sprite, true);
    updateInheritedClip(layer, sprite);
  } else {
    if (parentChanged || ignoreClipChanged) updateInheritedClip(layer, sprite);
    if (reorder) resortAround(layer, sprite);
    forEachTile(layer, sprite.rect, (pos, tile) => {
      tile.dirty = true;
      tile.costDirty = true;
      updateTileContentRect(layer, tile);
    });
    layer.needsRebalance = true;
  }
  if (clipShapeChanged || parentChanged || sprite.childrenClipShape || alphaChanged) propagateToChildren(layer, sprite);
  if (opsChanged && layer.debugHighlightSpriteUpdates) layer.recentUpdates.set(sprite.id, {rect: sprite.rect, time: now()});
  return true;
}

const RECT_ANIMATION = 'rect';

/** Applies changes, animating the rect when `animateOpts` ({duration, easing}) is given. */
function changeSprite(renderer, layer, sprite, changes, animateOpts) {
  if (changes.rect !== undefined && sprite.animation && sprite.animation.key === RECT_ANIMATION) cancelAnimation(sprite);
  let changed = false;
  if (animateOpts) {
    if (changes.rect == null) console.warn('Only rect changes can be animated. Ignoring animation.');
    else {
      const from = {...sprite.rect}, to = changes.rect;
      animate(renderer, sprite, {...animateOpts, key: RECT_ANIMATION}, t => {
        const step = {rect: lerpRect(from, to, t)};
        if (!sprite.animation) console.warn('No active animation for sprite', sprite.id);
        else if (sprite.animation.key === RECT_ANIMATION && applySpriteChanges(layer, sprite, step)) renderer.invalidate();
      });
    }
    changed = applySpriteChanges(layer, sprite, {...changes, rect: undefined});
  } else changed = applySpriteChanges(layer, sprite, changes);
  if (changed) renderer.invalidate();
}

function updateSprite(renderer, layer, {id, rect, draw, zIndex, parentId, alpha, hidden, childrenClipShape, animate}) {
  const changes = {id, rect, ops: draw !== undefined ? record(draw) : undefined, zIndex, parentId, alpha, hidden, childrenClipShape};
  const sprite = layer.sprites.get(id);
  if (sprite) changeSprite(renderer, layer, sprite, changes, animate);
}

function removeSprite(layer, sprite) {
  forEachTilePos(layer, sprite.rect, pos => removeFromTile(layer, sprite, pos));
  cancelAnimation(sprite);
  layer.sprites.delete(sprite.id);
  removeChild(layer, sprite);
}

// ---------------------------------------------------------------------------
// Hit testing

function spriteAtPoint(layer, point) {
  const tile = getTile(layer, {x: Math.floor(point.x / layer.tileSize), y: Math.floor(point.y / layer.tileSize)});
  if (!tile) return null;
  for (let i = tile.sprites.length - 1; i >= 0; i--) {
    const s = tile.sprites[i];
    if (!s || s.hidden || s.clip == null) continue;
    if (rectContainsPoint(shapeBoundingRect(s.clip) ?? s.rect, point)) return s.id;
  }
  return null;
}

function spritesInRect(layer, rect) {
  const seen = new Set(), ids = [];
  forEachTile(layer, rect, (pos, tile) => {
    for (const s of tile.sprites) {
      if (s.hidden || s.clip == null || seen.has(s.id)) continue;
      if (rectsIntersect(shapeBoundingRect(s.clip) ?? s.rect, rect)) { seen.add(s.id); ids.push(s.id); }
    }
  });
  return ids;
}

// ---------------------------------------------------------------------------
// Stats panel: tile counts and cache memory across all layers

const MEMORY_PANEL_SIZE = {width: 120, height: 48};

const tileMemoryPanel = {
  key: 'tileMemory',
  size: MEMORY_PANEL_SIZE,
  create({canvas, pixelRatio: pr, onUpdate}) {
    const width = MEMORY_PANEL_SIZE.width * pr, height = MEMORY_PANEL_SIZE.height * pr;
    const x = 3 * pr, line1 = 2 * pr, line2 = 16 * pr, line3 = 30 * pr;
    const ctx = canvas.getContext('2d');
    if (!ctx) { console.warn('Failed to get canvas 2D context for tile stats'); return; }
    ctx.font = 'bold ' + 9 * pr + 'px Helvetica,Arial,sans-serif';
    ctx.textBaseline = 'top';
    ctx.fillStyle = '#112';
    ctx.fillRect(0, 0, width, height);
    let stopped = false;
    requestAnimationFrame(function tick() {
      if (stopped) return;
      let tiles = 0, cached = 0, bytes = 0;
      for (const layer of liveLayers) {
        tiles += layer.tiles.size;
        cached += layer.cachedCount;
        for (const tile of layer.tiles.values()) if (tile.canvas) bytes += tile.canvas.width * tile.canvas.height * 4;
        for (const c of layer.canvasPool) bytes += c.width * c.height * 4;
      }
      ctx.fillStyle = '#112';
      ctx.globalAlpha = 1;
      ctx.fillRect(0, 0, width, height);
      ctx.fillStyle = '#8cf';
      ctx.fillText(tiles + ' tiles', x, line1);
      ctx.fillText('cached: ' + cached, x, line2);
      ctx.fillText('mem: ' + (bytes < 1048576 ? (bytes / 1024).toFixed(0) + ' KB' : (bytes / 1048576).toFixed(1) + ' MB'), x, line3);
      onUpdate();
      requestAnimationFrame(tick);
    });
    return {begin() {}, end() { return now(); }, update() {}, stop() { stopped = true; }};
  }
};

// ---------------------------------------------------------------------------

/** Adds a tiled sprite layer to `renderer`. */
export function createSpriteLayer(renderer, options = {}) {
  const layer = {
    ...DEFAULT_TILE_OPTIONS,
    ...options,
    alpha: 1,
    tiles: new Map(),        // "x,y" -> tile
    canvasPool: [],          // released cache canvases, all of poolSize
    redrawnCount: 0,
    downscaledCount: 0,
    cachedCount: 0,          // tiles holding a cache canvas
    rebalanceTimer: 0,
    needsRebalance: true,
    sprites: new Map(),      // id -> sprite
    children: new Map(),     // parent id -> Set of child sprites
    recentUpdates: new Map(),// id -> {rect, time} (debugHighlightSpriteUpdates)
    contentRectDirty: false,
    lastId: 0,
    lastZ: 0
  };
  let disposed = false;
  function clear(dropPool) {
    layer.sprites.clear();
    layer.tiles.clear();
    if (dropPool) { layer.canvasPool = []; delete layer.poolSize; }
    layer.children.clear();
    layer.recentUpdates.clear();
    delete layer.contentRect;
    layer.contentRectDirty = false;
    layer.cachedCount = 0;
  }
  function dispose() {
    if (disposed) return;
    disposed = true;
    if (layer.rebalanceTimer) { clearTimeout(layer.rebalanceTimer); layer.rebalanceTimer = 0; }
    liveLayers.delete(layer);
    clear(true);
    layer.hidden = true;
  }
  renderer.addFacet({
    onViewportChange: info => updateVisibleTiles(layer, info),
    onScaleChange: ({pixelScale, devicePixelRatio}) => Object.assign(layer, tileSizing(layer, pixelScale, devicePixelRatio)),
    composite: params => compositeTiles(renderer, layer, params),
    redraw: params => redrawTiles(renderer, layer, params),
    predraw: params => predrawTiles(renderer, layer, params),
    get contentRect() {
      if (layer.contentRectDirty) {
        let rect = null;
        for (const tile of layer.tiles.values()) if (tile.contentRect) rect = rect ? unionRects(rect, tile.contentRect) : tile.contentRect;
        if (rect) layer.contentRect = rect; else delete layer.contentRect;
        layer.contentRectDirty = false;
      }
      return layer.contentRect ?? null;
    },
    onColorMapChange: () => { for (const tile of layer.tiles.values()) tile.dirty = true; },
    isHidden: () => layer.hidden,
    statsPanels: [tileMemoryPanel],
    dispose
  });
  liveLayers.add(layer);

  const moveSprite = (id, position, animateOpts) => {
    const sprite = layer.sprites.get(id);
    if (sprite && !pointsEqual(position, sprite.rect)) changeSprite(renderer, layer, sprite, {rect: {...sprite.rect, ...position}}, animateOpts);
  };
  const setFlag = (key, value) => { if (layer[key] !== value) { layer[key] = value; renderer.invalidate(); } };

  return {
    createSprite: spec => createSprite(renderer, layer, spec),
    addOrReplaceSprite: spec => addOrReplaceSprite(renderer, layer, spec),
    updateSprite: spec => updateSprite(renderer, layer, spec),
    removeSprite(id) {
      const sprite = layer.sprites.get(id);
      if (sprite) { removeSprite(layer, sprite); renderer.invalidate(); }
    },
    /** Moves a sprite's rect origin to `position`. */
    moveSpriteTo: moveSprite,
    moveSpriteBy(id, delta, animateOpts) {
      const sprite = layer.sprites.get(id);
      if (sprite) moveSprite(id, {x: sprite.rect.x + delta.x, y: sprite.rect.y + delta.y}, animateOpts);
    },
    clear() { clear(false); renderer.invalidate(); },
    dispose() { dispose(); renderer.invalidate(); },
    setAlpha: alpha => setFlag('alpha', alpha),
    setHidden: hidden => setFlag('hidden', hidden),
    setDebugOutlineActiveTiles: v => setFlag('debugOutlineActiveTiles', v),
    setDebugShowTileSize: v => setFlag('debugShowTileSize', v),
    setDebugLogCache(v) { layer.debugLogCache = v; },
    setDebugHighlightSpriteUpdates(v) {
      if (layer.debugHighlightSpriteUpdates === v) return;
      layer.debugHighlightSpriteUpdates = v;
      if (!v) layer.recentUpdates.clear();
      renderer.invalidate();
    },
    getOptions() {
      const keys = Object.keys(DEFAULT_TILE_OPTIONS);
      return Object.fromEntries(keys.map(k => [k, layer[k]]));
    },
    /** Topmost visible sprite id at a board point, or null. */
    spriteAtPoint: point => spriteAtPoint(layer, point),
    spritesInRect: rect => spritesInRect(layer, rect)
  };
}
