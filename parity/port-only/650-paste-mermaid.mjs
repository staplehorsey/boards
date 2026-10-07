// Pasting Mermaid flowchart text adds its shapes and connectors, laid out in layers around the middle
// of the view; the positions are those the original makes for the same text.
import assert from 'node:assert/strict';
import {objectsOfType, items} from '../lib/doc.mjs';

const TEXT = 'flowchart TD\n  A[Start] --> B{Decide}\n  B -->|yes| C(Done)\n  B -->|no| A';

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.context().grantPermissions(['clipboard-read', 'clipboard-write']).catch(() => {});
    await page.waitForTimeout(600);
    await page.evaluate(t => navigator.clipboard.writeText(t), TEXT);
    await page.mouse.move(700, 500);
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await settle();
    const all = await items(page);
    const shapes = objectsOfType(all, 'shape');
    assert.equal(shapes.length, 3, 'three shapes');
    assert.equal(objectsOfType(all, 'connector').length, 3, 'three connectors');
    const rect = text => shapes.find(s => JSON.stringify(s.data.content).includes(text)).data.rect;
    // The offsets between the shapes are those the original lays out for this text (the whole is
    // centered on the view, whose width varies).
    const start = rect('Start'), decide = rect('Decide'), done = rect('Done');
    assert.deepEqual([decide.x - start.x, decide.y - start.y, decide.height], [0, 228, 144]);
    assert.deepEqual([done.x - start.x, done.y - start.y], [-24, 540]);
    await checkpoint('pasted');
    // One undo takes all of it back.
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    assert.equal(objectsOfType(await items(page), 'shape').length, 0, 'undone in one step');
  }
};
