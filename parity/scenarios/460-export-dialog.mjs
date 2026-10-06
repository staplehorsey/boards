// The Export button opens the export dialog; the size, the background and the selection change the preview.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=share-menu-button]').click();
    await page.waitForTimeout(1500);
    await checkpoint('open');
    await page.getByRole('radio', {name: '2x'}).click();
    await page.waitForTimeout(1200);
    await checkpoint('2x');
    await page.getByRole('switch').nth(1).click();
    await page.waitForTimeout(1200);
    await checkpoint('transparent');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('closed');
    // With a selection the dialog starts with "Selection only" on.
    await page.mouse.click(750, 420);
    await settle();
    await page.locator('[data-wc=share-menu-button]').click();
    await page.waitForTimeout(1500);
    await checkpoint('selection');
  }
};
