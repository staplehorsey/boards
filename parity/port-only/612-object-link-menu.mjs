import {strict as assert} from 'node:assert';
import {rest, tool} from '../lib/ui.mjs';
// The bar's Add link on an object that is not being edited starts editing it
// with all of its text selected and opens the editor's link menu ("Enter a URL
// or search files..."); confirming links the text, and Edit link then offers
// Remove link. Original: zNg (with PEd), tNg and the editor's link menu.
const docText = page => page.evaluate(() => JSON.stringify(window.__parity.document().data));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await settle();
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.type('Link me');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    // A press on the note: it lies with its top left at the placing click, snapped to the grid,
    // so (as in the original) that click point itself is just above it.
    await page.mouse.click(800, 600);
    await settle();
    await rest(page);
    await page.locator('[aria-description="Add link"]').first().click();
    await page.waitForTimeout(900);
    const input = page.getByPlaceholder('Enter a URL or search files…');
    assert.equal(await input.count(), 1, 'the link menu is open');
    await checkpoint('menu', {doc: false});
    await page.keyboard.type('example.com/page');
    await page.keyboard.press('Enter');
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    assert.ok((await docText(page)).includes('example.com/page'), 'the text is linked');
    await page.mouse.click(800, 600);
    await settle();
    await rest(page);
    await checkpoint('linked', {doc: false});
    await page.locator('[aria-description="Edit link"]').first().click();
    await page.waitForTimeout(900);
    await checkpoint('edit', {doc: false});
    await page.getByRole('button', {name: 'Remove link'}).click();
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    assert.ok(!(await docText(page)).includes('example.com/page'), 'the link is gone');
  }
};
