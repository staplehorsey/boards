// Easing and property animation driven by the renderer's frame loop.
import bezierEasing from 'bezier-easing';
import {now} from './util.js';

export const Easing = {Linear: 'linear', Ease: 'ease', EaseIn: 'ease-in', EaseOut: 'ease-out', EaseInOut: 'ease-in-out'};

export function easingFunction(name) {
  switch (name) {
    case 'linear': return t => t;
    case 'ease': return bezierEasing(0.25, 0.1, 0.25, 1);
    case 'ease-in': return bezierEasing(0.42, 0, 1, 1);
    case 'ease-out': return bezierEasing(0, 0, 0.58, 1);
    case 'ease-in-out': return bezierEasing(0.42, 0, 0.58, 1);
  }
}

/**
 * Animates `target` (any object; its current animation is target.animation)
 * over opts.duration ms, calling onProgress(t) each frame with eased t in [0, 1].
 * A newer animate() on the same target cancels this one.
 */
export function animate(renderer, target, opts, onProgress) {
  const animation = {...opts, startTime: now()};
  target.animation = animation;
  const ease = easingFunction(opts.easing || 'linear');
  const step = () => {
    if (target.animation !== animation) return;
    const t = ease(Math.min(1, (now() - animation.startTime) / animation.duration));
    onProgress(t);
    if (t < 1) renderer.requestFrame(step); else delete target.animation;
  };
  renderer.requestFrame(step);
}

export function cancelAnimation(target) {
  delete target.animation;
}
