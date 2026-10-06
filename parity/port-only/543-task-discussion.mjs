import assert from 'node:assert/strict';
import {rest} from '../lib/ui.mjs';
// A card's page has a discussion: a thread is started in place, replied to
// under its comment, and resolving it closes it to replies.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('a');
    await settle();
    await page.mouse.click(600, 400);
    await settle();
    await page.keyboard.type('Write the plan');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await page.locator('[aria-description="Expand card"]').first().click();
    await settle();
    await page.waitForTimeout(1500);
    const discussion = page.locator('[data-wc="discussion"]');
    await discussion.getByText('Start a new thread…').click();
    await settle();
    await page.keyboard.type('Who takes this?');
    await checkpoint('writing', {doc: false});
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    const thread = discussion.locator('[data-wc="discussion-thread"]');
    assert.equal(await thread.count(), 1);
    await thread.getByText('Reply…').click();
    await settle();
    await page.keyboard.type('I do');
    await page.locator('[data-wc="comment-save-button"]').click();
    await settle();
    await page.mouse.move(700, 500);
    await rest(page);
    assert.equal(await thread.locator('[data-wc="comment-container"]').count(), 2, 'the reply is under the comment');
    await checkpoint('replied', {doc: false});
    await page.locator('[aria-label="Resolve"]').first().click();
    await settle();
    await rest(page);
    assert.equal(await thread.getByText('Reply…').count(), 0, 'a resolved thread takes no replies');
    assert.equal(await thread.getByText('Re-Open').count(), 1);
    await checkpoint('resolved', {doc: false});
  }
};
