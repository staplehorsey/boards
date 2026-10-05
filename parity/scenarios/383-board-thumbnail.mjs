// A board's card on a folder page shows its objects as an image, in the grid
// and in the dark color mode too.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.waitForTimeout(2000);
    await checkpoint('thumbnail');
  }
};
