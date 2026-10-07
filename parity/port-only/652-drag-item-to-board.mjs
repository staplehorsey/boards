// A board dragged from the sidebar over the canvas shows a link card at the pointer, and dropping it adds
// a link to that board.
import assert from 'node:assert/strict';
import {items, objectsOfType} from '../lib/doc.mjs';

export default {
  async run({page, checkpoint, settle}) {
    await settle();
    const row = page.locator('[id^=navbar]').locator('[data-wc=item]').first();
    await row.waitFor();
    const box = await row.boundingBox();
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.mouse.move(700, 400, {steps: 12});
    await page.mouse.move(720, 420, {steps: 4});
    await settle();
    await checkpoint('dragging');
    await page.mouse.up();
    await settle();
    const links = objectsOfType(await items(page), 'link');
    assert.equal(links.length, 1, 'a link to the dragged board');
    await checkpoint('dropped');
  }
};
