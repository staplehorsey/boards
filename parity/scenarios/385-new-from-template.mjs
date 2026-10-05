// The create-new modal's "From template..." opens the template browser.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=create-new]').first().click();
    await settle();
    await checkpoint('modal');
    await page.keyboard.press('t');
    await settle();
    await checkpoint('templates');
  }
};
