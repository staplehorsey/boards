// Web font loading for canvas text: canvas text drawn before its font loads
// uses a fallback, so callers wait (up to a timeout) and redraw when it loads.

const fonts = new Map(); // font string -> {state, ...}

function runCallbacks(callbacks) {
  callbacks.forEach(cb => {
    try { cb(); } catch (e) { console.error('Font load callback failed', e); }
  });
}

function addCallback(entry, callback, owner) {
  if (owner) {
    if (entry.owners.has(owner)) return;
    entry.owners.add(owner);
  }
  entry.callbacks.add(callback);
}

function loadFont(font, onLoad, owner) {
  const existing = fonts.get(font);
  if (existing?.state === 'loaded') return existing;
  const fontSet = typeof document === 'undefined' ? null : document.fonts || null;
  if (!fontSet) return {state: 'unsupported'};
  if (existing?.state === 'failed') return existing;
  if (existing?.state === 'loading') { addCallback(existing, onLoad, owner); return existing; }
  let promise;
  try {
    promise = fontSet.load(font);
  } catch (error) {
    console.warn('Failed to load font', font, error);
    const failed = {state: 'failed', error};
    fonts.set(font, failed);
    return failed;
  }
  const entry = {state: 'loading', callbacks: new Set(), owners: new WeakSet(), promise, startedAt: Date.now(), timeoutScheduled: false};
  addCallback(entry, onLoad, owner);
  fonts.set(font, entry);
  promise.then(() => {
    fonts.set(font, {state: 'loaded'});
    runCallbacks(entry.callbacks);
  }).catch(error => {
    console.warn('Failed to load font', font, error);
    fonts.set(font, {state: 'failed', error});
    runCallbacks(entry.callbacks);
  });
  return entry;
}

/**
 * Sets ctx.font and reports whether text can be drawn now: true once the font
 * is loaded, failed, or has been loading longer than timeoutMs. Otherwise
 * returns false and calls onLoad when it loads (or when the timeout passes).
 */
export function setFont(ctx, font, onLoad, timeoutMs, owner) {
  ctx.font = font;
  const normalized = ctx.font;
  const entry = loadFont(normalized, onLoad, owner);
  if (entry.state !== 'loading' || timeoutMs <= 0) return true;
  const elapsed = Date.now() - entry.startedAt;
  if (elapsed >= timeoutMs) return true;
  if (!entry.timeoutScheduled) {
    entry.timeoutScheduled = true;
    setTimeout(() => {
      const current = fonts.get(normalized);
      if (current?.state === 'loading') runCallbacks(current.callbacks);
    }, timeoutMs - elapsed);
  }
  return false;
}
