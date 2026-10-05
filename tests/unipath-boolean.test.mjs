import {test} from 'node:test';
import assert from 'node:assert/strict';
import {Unipath as U, fromPaperJSON as originalFromPaperJSON, toPaperJSON as originalToPaperJSON} from '../src/js/geom/unipath.js';

const rect = (x, y, width, height) => U.rectangle({x, y, width, height});
const close = (a, b) => assert.ok(Math.abs(a - b) < 1e-6, `${a} vs ${b}`);

test('subtract leaves the part of a shape outside the other', () => {
  const r = rect(0, 0, 10, 10).subtract(rect(5, 5, 10, 10));
  close(Math.abs(r.area), 75);
  assert.equal(r.contains({x: 1, y: 1}), true);
  assert.equal(r.contains({x: 8, y: 8}), false);
});

test('unite joins overlapping shapes', () => {
  close(Math.abs(rect(0, 0, 10, 10).unite(rect(5, 5, 10, 10)).area), 175);
});

test('subtracting a disjoint shape changes nothing', () => {
  close(Math.abs(rect(0, 0, 10, 10).subtract(rect(20, 20, 5, 5)).area), 100);
});

test('subtracting everything leaves nothing', () => {
  assert.equal(rect(2, 2, 4, 4).subtract(rect(0, 0, 10, 10)).isEmpty(), true);
});

test('subtract without a trace cuts an open stroke into pieces', () => {
  const line = U.fromPoints([{x: 0, y: 0}, {x: 20, y: 0}]);
  const cut = line.subtract(rect(8, -1, 4, 2), {trace: false});
  assert.equal(cut.subpathCount, 2);
  close(cut.length, 16);
});

test('expandStroke of a line is a bar around it', () => {
  const bar = U.fromPoints([{x: 0, y: 0}, {x: 20, y: 0}]).expandStroke(2);
  assert.deepEqual(bar.bounds, {x: 0, y: -2, width: 20, height: 4});
});

test('expandStroke with round caps extends past the ends', () => {
  const bar = U.fromPoints([{x: 0, y: 0}, {x: 20, y: 0}]).expandStroke(2, {cap: 'round'});
  close(bar.bounds.x, -2);
  close(bar.bounds.width, 24);
});

test('paper JSON round-trips through the library', () => {
  const json = originalToPaperJSON(rect(1, 2, 3, 4));
  assert.deepEqual(originalToPaperJSON(originalFromPaperJSON(json)), json);
});
