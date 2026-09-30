// Unicanvas public API (the original's `c7` export object), required from
// ClojureScript as ["/red/canvas/index.js" :as uc].
export {createRenderer, RedrawResult, DEFAULT_OPTIONS} from './renderer.js';
export {createSpriteLayer, DEFAULT_TILE_OPTIONS} from './sprites.js';
export {createRectLayer, createPatternLayer, createLabelLayer, createFillLayer} from './layers.js';
export {createInput, DEFAULT_INPUT_OPTIONS} from './input.js';
export {RecordingContext, applyOps, describeOps, OP} from './ops.js';
export {Path} from './path.js';
export {Bottom, Top, compareZ} from './clip.js';
export {Easing, animate, cancelAnimation} from './timing.js';
export {estimateCost} from './cost.js';
export {setFont} from './fonts.js';
export {budgetSpent} from './renderer.js';
export {
  now as getTime, createCanvas, lerp, pointsEqual, addPoints, lerpPoint, sizesEqual, rectsEqual, rectsIntersect,
  rectContainsPoint, insetRect, outsetRect, rectCenter, intersectRects, lerpRect, unionRects, boundsContainPoint
} from './util.js';
