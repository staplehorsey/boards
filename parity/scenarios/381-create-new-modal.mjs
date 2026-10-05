// The + button in the navbar opens the create-new modal. The arrow keys move
// through the kinds of item, a letter creates one, and Escape closes it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=create-new]').first().click();
    await page.waitForTimeout(500);
    await checkpoint('open', {doc: false});
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(300);
    await checkpoint('moved', {doc: false});
    await page.keyboard.press('Escape');
    await page.waitForTimeout(500);
    await checkpoint('closed', {doc: false});
    await page.locator('[data-wc=create-new]').first().click();
    await page.waitForTimeout(500);
    await page.keyboard.press('f');
    await page.waitForTimeout(800);
    await checkpoint('folder');
  }
};
