// Searching the icon picker (the icon index ships; the icon partitions do not).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=changeable-item-icon]').click();
    await page.waitForTimeout(1200);
    await page.keyboard.type('star');
    await page.waitForTimeout(1200);
    await checkpoint('search');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('closed');
  }
};
