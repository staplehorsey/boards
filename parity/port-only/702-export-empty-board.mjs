import assert from 'node:assert/strict';
// Export on an empty board previews a small blank image of the canvas (the
// original's 42px square plus its 8px margin) with Download and Copy, as the
// reference does, rather than "Something went wrong".
export default {
  async run({page, settle, checkpoint}) {
    await page.locator('[data-wc=share-menu-button]').click();
    await settle();
    const img = page.locator('[data-wc="share-dialog"] img').first();
    await img.waitFor();
    await page.waitForFunction(() => document.querySelector('[data-wc="share-dialog"] img')?.naturalWidth > 0);
    const size = await img.evaluate(e => [e.naturalWidth, e.naturalHeight]);
    assert.ok(size[0] >= 58 && size[0] === size[1], `a small square (${size})`);
    assert.equal(await page.getByText("Something went wrong and we couldn't export your board.").count(), 0);
    assert.equal(await page.locator('[data-wc="share-dialog"]').getByText('Download').count(), 1);
    await checkpoint('export', {doc: false});
  }
};
