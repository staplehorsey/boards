import {strict as assert} from 'node:assert';
// The doc's hidden live region tells the block the caret is in.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Plan');
    await page.keyboard.press('Enter');
    await page.keyboard.type('# Goals');
    await settle();
    const region = page.locator('[data-wc=screen-reader-region]');
    assert.equal(await region.getAttribute('aria-live'), 'polite');
    await page.waitForTimeout(300);
    const said = await region.innerText().catch(() => '');
    const text = (await region.textContent()) || said;
    assert.ok(/Heading 1, Goals/.test(text), `the heading is announced: ${JSON.stringify(text)}`);
  }
};
