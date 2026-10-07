import {strict as assert} from 'node:assert';
// The slash menu opens on a "/" typed in the empty paragraph a doc ends with,
// also when the doc is opened again and the caret is put there by the keyboard.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.locator('[aria-label="Open sidebar"]').first().click().catch(() => {});
    await page.waitForTimeout(800);
    await page.locator('[aria-label="Create new..."]').first().click({force: true});
    await page.waitForTimeout(800);
    await page.getByText('Doc', {exact: true}).first().click();
    await page.waitForTimeout(2000);
    await page.keyboard.type('Back');
    await page.keyboard.press('Enter');
    await page.keyboard.type('para');
    await settle();
    await page.locator('[id^=navbar]').getByText('Untitled board', {exact: true}).first().click();
    await page.waitForTimeout(1500);
    await page.locator('[id^=navbar]').getByText('Back', {exact: true}).first().click();
    await page.waitForSelector('[data-wc=page-viewport] [data-block-id]');
    await settle();
    await page.locator('[data-wc=page-viewport] h1[data-block-id]').click();
    await page.keyboard.press('ControlOrMeta+End');
    await settle();
    await page.keyboard.type('/');
    await settle();
    assert.ok(await page.getByText('Heading 1', {exact: true}).count() > 0, 'the menu opens');
  }
};
