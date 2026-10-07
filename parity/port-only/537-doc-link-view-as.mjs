import {strict as assert} from 'node:assert';
// A pasted link to a web address (shown as its address) offers View as URL, View as
// title and View as card under the caret; the card makes it an embed block.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Links');
    await page.keyboard.press('Enter');
    await page.keyboard.type('See ');
    await settle();
    await page.waitForTimeout(500);
    await page.evaluate(() => navigator.clipboard.writeText('https://example.com/page'));
    await page.keyboard.press('ControlOrMeta+v');
    await settle();
    await page.waitForTimeout(500);
    await page.keyboard.press('ArrowLeft');
    await settle();
    const menu = page.locator('[data-wc=display-as-menu]');
    await menu.waitFor();
    assert.deepEqual(await menu.locator('[role=option]').allInnerTexts(), ['View as URL', 'View as title', 'View as card']);
    await menu.locator('[data-kind=card]').dispatchEvent('mousedown');
    await settle();
    assert.ok(await page.locator('[data-wc=embed-card]').count() > 0, 'the link is a card now');
    assert.ok(!(await page.locator('[data-wc=page-viewport]').innerText()).includes('https://example.com/page') ||
      (await page.locator('[data-wc=embed-card]').innerText()).includes('https://example.com/page'), 'the address is in the card only');
  }
};
