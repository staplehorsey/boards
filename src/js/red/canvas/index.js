// Unicanvas public API (the original's `c7` export object), required from
// ClojureScript as ["/red/canvas/index.js" :as unicanvas].
// (Imported then exported: Closure mishandles `export {…} from` re-exports.)
import {createRenderer, RedrawResult, DEFAULT_OPTIONS, budgetSpent} from './renderer.js';
import {createSpriteLayer, DEFAULT_TILE_OPTIONS} from './sprites.js';
import {createRectLayer, createPatternLayer, createLabelLayer, createFillLayer} from './layers.js';
import {createInput, DEFAULT_INPUT_OPTIONS} from './input.js';
import {RecordingContext, applyOps, describeOps, OP} from './ops.js';
import {Path} from './path.js';
import {Bottom, Top, compareZ} from './clip.js';
import {Easing, animate, cancelAnimation} from './timing.js';
import {estimateCost} from './cost.js';
import {setFont} from './fonts.js';
import {
  now, createCanvas, lerp, pointsEqual, addPoints, lerpPoint, sizesEqual, rectsEqual, rectsIntersect,
  rectContainsPoint, insetRect, outsetRect, rectCenter, intersectRects, lerpRect, unionRects, boundsContainPoint
} from './util.js';

export {
  createRenderer, RedrawResult, DEFAULT_OPTIONS, budgetSpent,
  createSpriteLayer, DEFAULT_TILE_OPTIONS,
  createRectLayer, createPatternLayer, createLabelLayer, createFillLayer,
  createInput, DEFAULT_INPUT_OPTIONS,
  RecordingContext, applyOps, describeOps, OP,
  Path, Bottom, Top, compareZ,
  Easing, animate, cancelAnimation,
  estimateCost, setFont,
  now as getTime, createCanvas, lerp, pointsEqual, addPoints, lerpPoint, sizesEqual, rectsEqual, rectsIntersect,
  rectContainsPoint, insetRect, outsetRect, rectCenter, intersectRects, lerpRect, unionRects, boundsContainPoint
};
