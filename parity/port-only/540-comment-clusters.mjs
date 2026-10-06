import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
// Comments whose badges overlap make a cluster: a round badge with the
// avatars of the threads. Clicking it zooms in on them (they sit 20 pixels
// apart), and threads on one spot open to a column with a button that closes it.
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
    await comment(500, 400, 'First');
    assert.equal(await page.locator('[data-wc="comment-cluster"]').count(), 0, 'one thread is a badge');
    await comment(520, 400, 'Second');
    await page.mouse.move(900, 700);
    await rest(page);
    const cluster = page.locator('[data-wc="comment-cluster"]');
    assert.equal(await cluster.count(), 1, 'two overlapping badges make a cluster');
    assert.equal(await cluster.getAttribute('data-count'), '2');
    await checkpoint('cluster', {doc: false});
    // The two are 20 pixels apart: a click zooms in on them.
    await cluster.dispatchEvent('click');
    await settle();
    await rest(page);
    await checkpoint('zoomed', {doc: false});
    // Threads on one spot can't part: the cluster opens to a column.
    await page.keyboard.press('Control+0');
    await settle();
    await comment(600, 600, 'Third');
    await comment(601, 600, 'Fourth');
    await page.mouse.move(900, 300);
    await rest(page);
    const spot = page.locator('[data-wc="comment-cluster"]').last();
    await spot.dispatchEvent('click');
    await settle();
    await rest(page);
    assert.equal(await page.locator('[data-wc="comment-cluster-expanded"]').count(), 1, 'it opens');
    await checkpoint('open', {doc: false});
    await page.locator('[data-wc="comment-cluster-collapse"]').dispatchEvent('click');
    await settle();
    assert.equal(await page.locator('[data-wc="comment-cluster-expanded"]').count(), 0, 'and closes');
  }
};
