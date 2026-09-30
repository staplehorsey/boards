// Images drawn by URL: a cache that fetches and decodes each URL once, with
// animated GIF/WebP support (WebCodecs ImageDecoder when available, otherwise
// gifuct-js for GIFs).
import {decompressFrames, parseGIF} from 'gifuct-js';
import {createCanvas, now} from './util.js';

// An animated image: `currentFrame` returns what to draw now; onFrame(cb)
// registers a one-shot callback for when the next frame is due.
export const isAnimatedImage = x => x != null && typeof x === 'object' && typeof x.onFrame === 'function';

/** A GIF decoded to patches with gifuct-js, composited frame by frame. */
export const GifImage = class GifImage {
  constructor(frames, width, height) {
    this.frames = frames;
    this.width = width;
    this.height = height;
    this.frameIndex = undefined;
    this.frameStartedAt = undefined;
    this.timer = undefined;
    this.patchData = undefined;
    this.listeners = new Set();
    this.patchCanvas = createCanvas(width, height);
    this.patchCtx = this.patchCanvas.getContext('2d');
    if (!this.patchCtx) throw Error('Failed to get canvas 2D context');
    this.canvas = createCanvas(width, height);
    this.ctx = this.canvas.getContext('2d');
    if (!this.ctx) throw Error('Failed to get canvas 2D context');
  }
  onFrame(callback) { this.listeners.add(callback); }
  drawFrame() {
    const frame = this.frameIndex != null ? this.frames[this.frameIndex] : undefined;
    if (!frame) return;
    const {dims, patch} = frame;
    if (!this.patchData || this.patchData.width !== dims.width || this.patchData.height !== dims.height) {
      try {
        this.patchData = this.patchCtx.createImageData(dims.width, dims.height);
      } catch (e) {
        console.warn(`Failed to draw GIF frame: ${e}`);
        return;
      }
    }
    this.patchData.data.set(patch);
    this.patchCtx.putImageData(this.patchData, dims.left, dims.top);
    this.ctx.drawImage(this.patchCanvas, 0, 0);
  }
  get currentFrame() {
    const t = now(), before = this.frameIndex;
    if (this.frameIndex === undefined) {
      this.frameIndex = 0;
      this.frameStartedAt = t;
      this.drawFrame();
    } else {
      let frame = this.frames[this.frameIndex];
      while (frame && this.frameStartedAt != null && this.frameStartedAt + frame.delay < t) {
        this.frameStartedAt += frame.delay;
        this.frameIndex = (this.frameIndex + 1) % this.frames.length;
        this.drawFrame();
        frame = this.frames[this.frameIndex];
      }
    }
    if (before !== this.frameIndex && this.timer != null) { clearTimeout(this.timer); delete this.timer; }
    const frame = this.frames[this.frameIndex];
    if (frame && this.timer == null) {
      this.timer = setTimeout(() => {
        delete this.timer;
        this.listeners.forEach(cb => cb());
        this.listeners.clear();
      }, frame.delay);
    }
    return this.canvas;
  }
  dispose() {
    if (this.timer != null) { clearTimeout(this.timer); delete this.timer; }
    this.listeners.clear();
  }
}

// Firefox's ImageDecoder can't seek backwards, so it restarts decoding each loop.
const recreateDecoderOnLoop = typeof navigator !== 'undefined' && /\bFirefox\//.test(navigator.userAgent);

/** An animated image decoded with WebCodecs' ImageDecoder. */
export const DecodedAnimatedImage = class DecodedAnimatedImage {
  constructor(decoder, frameCount, width, height, createDecoder) {
    this.decoder = decoder;
    this.createDecoder = createDecoder;
    this.recreateOnLoop = recreateDecoderOnLoop;
    this.frameCount = frameCount;
    this.width = width;
    this.height = height;
    this.bitmap = undefined;
    this.frameIndex = undefined;
    this.decodedIndex = undefined;
    this.disposed = false;
    this.decoding = false;
    this.timer = undefined;
    this.listeners = new Set();
  }
  onFrame(callback) { this.listeners.add(callback); }
  notify() {
    this.listeners.forEach(cb => cb());
    this.listeners.clear();
  }
  scheduleNextFrame(delay) {
    if (this.timer != null) { clearTimeout(this.timer); delete this.timer; }
    this.timer = setTimeout(() => {
      delete this.timer;
      if (this.disposed) return;
      if (this.frameIndex != null) {
        const next = (this.frameIndex + 1) % this.frameCount;
        if (this.recreateOnLoop && next < this.frameIndex && this.createDecoder) {
          const old = this.decoder;
          this.decoder = this.createDecoder();
          try { old.close(); } catch {}
        }
        this.frameIndex = next;
      }
      this.notify();
    }, delay);
  }
  decodeFrame(index) {
    if (this.decoding || this.disposed) return;
    this.decoding = true;
    this.decoder.decode({frameIndex: index}).then(async ({image}) => {
      if (this.disposed) { image.close(); return; }
      try {
        const delay = image.duration != null ? image.duration / 1000 : 100;
        const bitmap = await createImageBitmap(image);
        if (this.disposed) { bitmap.close(); return; }
        if (this.bitmap) this.bitmap.close();
        this.bitmap = bitmap;
        this.decodedIndex = index;
        this.decoding = false;
        this.scheduleNextFrame(delay);
        this.notify();
      } finally {
        image.close();
      }
    }).catch(() => {
      this.decoding = false;
      if (!this.disposed && this.frameIndex != null) this.scheduleNextFrame(100);
    });
  }
  get currentFrame() {
    if (this.frameIndex === undefined) { this.frameIndex = 0; this.decodeFrame(0); }
    else if (this.decodedIndex !== this.frameIndex && !this.decoding) this.decodeFrame(this.frameIndex);
    if (this.bitmap === undefined) throw Error('AnimatedImage has no current bitmap');
    return this.bitmap;
  }
  dispose() {
    if (this.disposed) return;
    this.disposed = true;
    if (this.timer != null) { clearTimeout(this.timer); delete this.timer; }
    this.listeners.clear();
    try { this.decoder.close(); } catch {}
    if (this.bitmap) { this.bitmap.close(); delete this.bitmap; }
  }
}

function createImageDecoder(buffer, type) {
  const data = new ReadableStream({start(controller) { controller.enqueue(new Uint8Array(buffer)); controller.close(); }});
  return new ImageDecoder({type, data});
}

/** An animated image via ImageDecoder, or null for single-frame or undecodable data. */
async function decodeAnimated(buffer, type) {
  const create = () => createImageDecoder(buffer, type);
  const decoder = create();
  try { await decoder.completed; } catch { decoder.close(); return null; }
  const track = decoder.tracks.selectedTrack;
  if (!track || track.frameCount <= 1) { decoder.close(); return null; }
  let first;
  try {
    first = (await decoder.decode({frameIndex: 0})).image;
    const width = first.displayWidth, height = first.displayHeight;
    const delay = first.duration != null ? first.duration / 1000 : 100;
    const bitmap = await createImageBitmap(first);
    first.close();
    first = undefined;
    const image = new DecodedAnimatedImage(decoder, track.frameCount, width, height, create);
    image.bitmap = bitmap;
    image.frameIndex = 0;
    image.decodedIndex = 0;
    image.scheduleNextFrame(delay);
    return image;
  } catch {
    if (first) first.close();
    decoder.close();
    return null;
  }
}

function decodeGif(buffer) {
  const frames = decompressFrames(parseGIF(buffer), true);
  const first = frames[0];
  return first ? new GifImage(frames, first.dims.width, first.dims.height) : null;
}

export const isImageBitmap = x => typeof ImageBitmap !== 'undefined' && x instanceof ImageBitmap;
export const isImageElement = x => typeof HTMLImageElement !== 'undefined' && x instanceof HTMLImageElement;
export const isImageLoaded = img => img.complete && img.naturalWidth > 0 && img.naturalHeight > 0;

const imageLoadListeners = new WeakMap();

/** Calls onLoad once when an <img> still loading finishes (or fails). */
export function whenImageLoads(img, onLoad) {
  if (img.complete) return;
  let listeners = imageLoadListeners.get(img);
  if (!listeners) {
    listeners = new Set();
    imageLoadListeners.set(img, listeners);
    const done = () => {
      img.removeEventListener('load', done);
      img.removeEventListener('error', done);
      const pending = imageLoadListeners.get(img);
      if (pending) { imageLoadListeners.delete(img); pending.forEach(cb => cb()); }
    };
    img.addEventListener('load', done);
    img.addEventListener('error', done);
  }
  listeners.add(onLoad);
}

function loadImageElement(src) {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.addEventListener('load', () => resolve(img));
    img.addEventListener('error', e => reject(e));
    img.src = src;
  });
}

/**
 * Fetches and decodes images by URL, once each.
 *   get(url, onReady) - the decoded image if ready; otherwise starts loading
 *                       and calls onReady when it is (undefined when failed)
 *   cacheImage(url)   - resolves when loaded or failed
 *   releaseImage(url) - frees it
 */
export function createImageCache() {
  const images = new Map();          // url -> ImageBitmap | HTMLImageElement | animated image
  const objectUrls = new WeakMap();  // <img> made from an SVG blob -> its object URL
  const waiting = new Map();         // url -> [callback]
  const failed = new Set();

  function resolve(url, image) {
    images.set(url, image);
    const callbacks = waiting.get(url);
    if (callbacks) {
      waiting.delete(url);
      try { callbacks.forEach(cb => cb(image)); } catch {}
    }
  }
  function fail(url) {
    failed.add(url);
    const callbacks = waiting.get(url);
    if (callbacks) {
      waiting.delete(url);
      try { callbacks.forEach(cb => cb()); } catch {}
    }
  }
  async function load(url) {
    try {
      const blob = await (await fetch(url)).blob();
      if (blob.size === 0) { fail(url); return; }
      if (blob.type === 'image/svg+xml') {
        // SVGs keep their vector quality when drawn from an <img>.
        const objectUrl = URL.createObjectURL(blob);
        try {
          const img = await loadImageElement(objectUrl);
          objectUrls.set(img, objectUrl);
          resolve(url, img);
        } catch (e) {
          URL.revokeObjectURL(objectUrl);
          throw e;
        }
        return;
      }
      if (typeof ImageDecoder !== 'undefined' && (blob.type === 'image/gif' || blob.type === 'image/webp')) {
        const buffer = await blob.arrayBuffer();
        const animated = await decodeAnimated(buffer, blob.type);
        if (animated) { resolve(url, animated); return; }
        if (blob.type === 'image/gif') {
          const gif = decodeGif(buffer);
          if (gif) { resolve(url, gif); return; }
        }
      }
      if (typeof ImageDecoder === 'undefined' && blob.type === 'image/gif') {
        const gif = decodeGif(await blob.arrayBuffer());
        if (gif) { resolve(url, gif); return; }
      }
      resolve(url, await createImageBitmap(blob));
    } catch {
      fail(url);
    }
  }
  function get(url, onReady) {
    if (failed.has(url)) return undefined;
    const image = images.get(url);
    if (image) return image;
    const callbacks = waiting.get(url);
    if (callbacks) { if (onReady) callbacks.push(onReady); }
    else { waiting.set(url, onReady ? [onReady] : []); load(url); }
    return undefined;
  }
  return {
    get,
    cacheImage(url) {
      return failed.has(url) ? Promise.resolve() : new Promise(done => { if (get(url, () => done())) done(); });
    },
    releaseImage(url) {
      const image = images.get(url);
      if (image instanceof DecodedAnimatedImage || image instanceof GifImage) image.dispose();
      else if (isImageElement(image)) {
        const objectUrl = objectUrls.get(image);
        if (objectUrl) { URL.revokeObjectURL(objectUrl); objectUrls.delete(image); }
      }
      images.delete(url);
      failed.delete(url);
    }
  };
}
