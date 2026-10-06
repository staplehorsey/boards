import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
// A doc page has a discussion under its text: Start a discussion… opens a
// box, the thread shows below the page, and the titlebar's Comments button
// opens the panel that lists it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Plan');
    await page.keyboard.press('Enter');
    await page.keyboard.type('Some words');
    await settle();
    await rest(page);
    await checkpoint('page', {doc: false});
    await page.locator('[data-wc="page-discussion-prompt"]').dispatchEvent('click');
    await settle();
    await rest(page);
    assert.equal(await page.locator('[data-wc="page-discussion"]').count(), 1);
    await page.keyboard.type('What about the budget?');
    await page.locator('[data-wc="page-discussion"]').scrollIntoViewIfNeeded();
    await checkpoint('writing', {doc: false});
    await page.locator('[data-wc="comment-save-button"]').dispatchEvent('click');
    await settle();
    await rest(page);
    assert.equal(await page.locator('[data-wc="discussion-thread"]').count(), 1);
    await checkpoint('thread', {doc: false});
    await page.getByRole('button', {name: 'Comments'}).dispatchEvent('click');
    await settle();
    await rest(page);
    const rows = page.locator('[data-wc="comments-panel"] [data-wc="comment-sidebar-thread"]');
    assert.equal(await rows.count(), 1);
    assert.match(await rows.first().textContent(), /What about the budget\?/);
    await checkpoint('panel', {doc: false});
  }
};
