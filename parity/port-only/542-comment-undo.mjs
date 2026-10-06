import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
// Comments are board changes the board's undo takes back: undo removes a
// comment that was added, redo brings it back, undo restores a deleted one.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1200);
    const badges = () => page.locator('[data-wc="comments-overlay"] > g').count();
    await page.mouse.move(600, 400);
    await page.keyboard.press('Control+Alt+m');
    await settle();
    await page.keyboard.type('Take this back');
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(900, 700);
    await rest(page);
    assert.equal(await badges(), 1, 'a badge');
    await checkpoint('added', {doc: false});
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await rest(page);
    assert.equal(await badges(), 0, 'undo removes the comment');
    await checkpoint('undone', {doc: false});
    await page.keyboard.press('ControlOrMeta+Shift+z');
    await settle();
    await rest(page);
    assert.equal(await badges(), 1, 'redo brings it back');
    // Delete it from its menu; undo restores it.
    await page.locator('[data-wc="comments-overlay"] > g').first().dispatchEvent('click');
    await settle();
    await page.locator('[aria-label="More"]').first().click();
    await settle();
    await page.getByText('Delete', {exact: true}).first().click();
    await settle();
    await rest(page);
    assert.equal(await badges(), 0, 'deleted');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await rest(page);
    assert.equal(await badges(), 1, 'undo restores the deleted comment');
    await checkpoint('restored', {doc: false});
  }
};
