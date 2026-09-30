// Frame-time statistics and the debug stats overlay (stats.js-style panels
// drawn into the bottom-left corner of the onscreen canvas).
import {now} from './util.js';

export const emptyStats = () => ({
  totalFrames: 0, totalFrameTime: 0, frames20msPlus: 0, frames40msPlus: 0,
  totalFrames20msPlusTime: 0, totalFrames40msPlusTime: 0, slowestFrameTime: 0
});

/** Frames only count while the page is visible and focused. */
export const isPageActive = () =>
  typeof document === 'undefined' ? true : document.visibilityState === 'visible' && document.hasFocus();

export function recordFrame(r, ms) {
  const s = r.stats;
  if (!s || ms > 10000) return;
  s.totalFrames += 1;
  s.totalFrameTime += ms;
  s.slowestFrameTime = Math.max(s.slowestFrameTime, ms);
  if (ms > 20) { s.frames20msPlus += 1; s.totalFrames20msPlusTime += ms; }
  if (ms > 40) { s.frames40msPlus += 1; s.totalFrames40msPlusTime += ms; }
}

export function stopStats(r) {
  r.stats = undefined;
  r.frameStartedAt = undefined;
  r.frameCounted = false;
}

// ---------------------------------------------------------------------------
// Overlay panels

const PANEL_SIZE = {width: 80, height: 48};
const BUILT_IN_PANELS = new Set(['fps', 'compositeTime', 'redrawTime', 'memory']);
const PanelType = {Fps: 0, Ms: 1, Memory: 2};

function addPanelCanvas(size, panels, dpr) {
  const canvas = document.createElement('canvas');
  canvas.width = size.width * dpr;
  canvas.height = size.height * dpr;
  panels.push({canvas, size});
  return canvas;
}

/** A graph panel; returns {begin, end, update, stop?} or undefined. */
function createPanel({type, name, color, backgroundColor, canvas, pixelRatio: pr, onUpdate}) {
  const round = Math.round;
  const width = PANEL_SIZE.width * pr, height = PANEL_SIZE.height * pr;
  const textX = 3 * pr, textY = 2 * pr, graphX = 3 * pr, graphY = 15 * pr, graphWidth = 74 * pr, graphHeight = 30 * pr;
  const ctx = canvas.getContext('2d');
  if (!ctx) { console.warn('Failed to get canvas 2D context for stats'); return; }
  ctx.font = 'bold ' + 9 * pr + 'px Helvetica,Arial,sans-serif';
  ctx.textBaseline = 'top';
  ctx.fillStyle = backgroundColor;
  ctx.fillRect(0, 0, width, height);
  ctx.fillStyle = backgroundColor;
  ctx.fillText(name, textX, textY);
  ctx.fillRect(graphX, graphY, graphWidth, graphHeight);
  ctx.fillStyle = backgroundColor;
  ctx.globalAlpha = 0.9;
  ctx.fillRect(graphX, graphY, graphWidth, graphHeight);

  let min = Infinity, max = 0, beginTime = now(), prevTime = beginTime, frames = 0;
  function draw(value, maxValue) {
    min = Math.min(min, value);
    max = Math.max(max, value);
    ctx.fillStyle = backgroundColor;
    ctx.globalAlpha = 1;
    ctx.fillRect(0, 0, width, graphY);
    ctx.fillStyle = color;
    ctx.fillText(round(value) + ' ' + name + ' (' + round(min) + '-' + round(max) + ')', textX, textY);
    // Scroll the graph left by one column and draw the new bar.
    ctx.drawImage(canvas, graphX + pr, graphY, graphWidth - pr, graphHeight, graphX, graphY, graphWidth - pr, graphHeight);
    ctx.fillRect(graphX + graphWidth - pr, graphY, pr, graphHeight);
    ctx.fillStyle = backgroundColor;
    ctx.globalAlpha = 0.9;
    ctx.fillRect(graphX + graphWidth - pr, graphY, pr, round((1 - value / maxValue) * graphHeight));
    onUpdate();
  }
  function end() {
    frames += 1;
    const t = now();
    if (type === PanelType.Ms) draw(t - beginTime, 200);
    else if (t >= prevTime + 1000) {
      if (type === PanelType.Fps) { draw(frames * 1000 / (t - prevTime), 100); prevTime = t; frames = 0; }
      else { const m = performance.memory; draw(m.usedJSHeapSize / 1048576, m.jsHeapSizeLimit / 1048576); }
    }
    return t;
  }
  function update() { beginTime = end(); }
  const panel = {begin() { beginTime = now(); }, end, update};
  if (type === PanelType.Fps || type === PanelType.Memory) {
    let stopped = false;
    requestAnimationFrame(function tick() {
      if (stopped) return;
      if (type === PanelType.Fps) update();
      else { const m = performance.memory; if (m) draw(m.usedJSHeapSize / 1048576, m.jsHeapSizeLimit / 1048576); }
      requestAnimationFrame(tick);
    });
    panel.stop = () => { stopped = true; };
  }
  return panel;
}

// Facets can contribute extra panels: facet.statsPanels = [{key, size, create}].
function facetPanels(r) {
  const panels = new Map();
  for (const facet of r.facets) for (const p of facet.statsPanels ?? []) panels.set(p.key, p);
  return panels;
}

function cancelPanelsFrame(r) {
  if (r.panelsFrame !== undefined) { cancelAnimationFrame(r.panelsFrame); r.panelsFrame = undefined; }
}

/** Copies the panels onto the bottom-left of the onscreen canvas. */
export function drawPanels(r) {
  cancelPanelsFrame(r);
  if (r.panelCanvases.length === 0) return;
  const canvas = r.canvas, ctx = r.ctx, dpr = r.devicePixelRatio;
  ctx.save();
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.globalAlpha = 1;
  ctx.globalCompositeOperation = 'source-over';
  let x = 0;
  for (const {canvas: panel, size} of r.panelCanvases) {
    const w = size.width * dpr, h = size.height * dpr;
    ctx.drawImage(panel, 0, 0, panel.width, panel.height, x, canvas.height - h, w, h);
    x += w;
  }
  ctx.restore();
}

function schedulePanelsDraw(r) {
  if (r.panelsFrame === undefined) r.panelsFrame = requestAnimationFrame(() => { r.panelsFrame = undefined; drawPanels(r); });
}

export function removePanels(r) {
  Object.values(r.panels).forEach(p => p?.stop?.());
  r.panels = {};
  r.extraPanels.forEach(p => p.stop?.());
  r.extraPanels = [];
  cancelPanelsFrame(r);
  r.panelCanvases.forEach(({canvas}) => canvas.remove());
  r.panelCanvases.length = 0;
}

export function setStatsUIConfig(r, config) {
  removePanels(r);
  r.statsUIConfig = {...config};
  const pr = r.devicePixelRatio, onUpdate = () => schedulePanelsDraw(r);
  const add = (key, type, name, color, backgroundColor) => {
    const panel = createPanel({type, name, color, backgroundColor, canvas: addPanelCanvas(PANEL_SIZE, r.panelCanvases, pr), pixelRatio: pr, onUpdate});
    if (panel) r.panels[key] = panel;
  };
  if (config.fps) add('fps', PanelType.Fps, 'FPS', '#0ff', '#002');
  if (config.compositeTime) add('compositeTime', PanelType.Ms, 'CMP', '#fa5', '#210');
  if (config.redrawTime) add('redrawTime', PanelType.Ms, 'RDR', '#f5a', '#201');
  if (config.memory && performance.memory) add('memory', PanelType.Memory, 'MB', '#F08', '#201');
  const extra = facetPanels(r);
  for (const key of Object.keys(config)) {
    if (BUILT_IN_PANELS.has(key) || !config[key]) continue;
    const def = extra.get(key);
    if (!def) continue;
    const panel = def.create({canvas: addPanelCanvas(def.size, r.panelCanvases, pr), pixelRatio: pr, onUpdate});
    if (panel) r.extraPanels.push(panel);
  }
}
