// The titlebar's item icon opens the icon picker; a color is chosen; Escape closes it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=changeable-item-icon]').click();
    await page.waitForTimeout(1200);
    await checkpoint('picker');
    await page.getByRole('radio').nth(1).click();
    await page.waitForTimeout(600);
    await checkpoint('color');
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('closed');
  }
};
