import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
// The comments panel: "Show comments panel" in the command menu opens it, it
// lists the threads, its settings fold out, resolved threads leave the board
// and the list until "Show resolved comments" is on, a row opens its thread.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.waitForTimeout(1200);
    const comment = async (x, y, text) => {
      await page.mouse.move(x, y);
      await page.keyboard.press('Control+Alt+m');
      await settle();
      await page.keyboard.type(text);
      await page.locator('[data-wc="comment-save-button"]').click();
      await settle();
      await page.keyboard.press('Escape');
      await settle();
    };
    await comment(450, 350, 'Why this colour?');
    await comment(750, 500, 'Move it left');
    await page.mouse.move(900, 700);
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('comments panel');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    const panel = page.locator('[data-wc="comments-panel"]');
    assert.equal(await panel.count(), 1);
    const rows = panel.locator('[data-wc="comment-sidebar-thread"]');
    assert.equal(await rows.count(), 2);
    assert.match(await panel.textContent(), /2 comments/);
    await checkpoint('panel', {doc: false});
    await panel.getByText('Comment settings').click();
    await settle();
    await checkpoint('settings', {doc: false});
    // A row opens its thread on the board.
    await rows.first().click();
    await settle();
    await rest(page);
    assert.equal(await page.locator('[data-wc="comment-container"]').count() > 0, true, 'the thread is open');
    await checkpoint('focused', {doc: false});
    // Resolving hides the thread's badge and its row until resolved comments are shown.
    await page.locator('[aria-label="Resolve"]').first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    assert.equal(await rows.count(), 1, 'the resolved thread leaves the list');
    await panel.getByRole('switch', {name: 'Show resolved comments'}).click();
    await settle();
    assert.equal(await rows.count(), 2, 'and comes back when shown');
    await checkpoint('resolved-shown', {doc: false});
    await panel.getByRole('button', {name: 'Close'}).click();
    await settle();
    assert.equal(await page.locator('[data-wc="comments-panel"]').count(), 0);
  }
};
