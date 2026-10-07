// A board dragged from the sidebar over the canvas shows a link card at the pointer, and dropping it adds
// a link to that board: a card of the board's title over its thumbnail (what the reference makes of it).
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
    // The card of the board, as the reference makes it: its title over its thumbnail, on the grid.
    const {data} = links[0];
    assert.equal(data['link-type'], 'boards');
    assert.deepEqual([data.rect.width, data.rect.height, data.rect.x % 12, data.rect.y % 12], [302, 204, 0, 0]);
    assert.equal(data['enrich-title'], 'Untitled board');
    await checkpoint('dropped');
  }
};
