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
    assert.deepEqual([rect('Start').x, rect('Start').y], [636, 156]);
    assert.deepEqual([rect('Decide').x, rect('Decide').y, rect('Decide').height], [636, 384, 144]);
    assert.deepEqual([rect('Done').x, rect('Done').y], [612, 696]);
    await checkpoint('pasted');
    // One undo takes all of it back.
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    assert.equal(objectsOfType(await items(page), 'shape').length, 0, 'undone in one step');
  }
};
