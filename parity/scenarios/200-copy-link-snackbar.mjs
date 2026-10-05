// Copy link from the titlebar's item actions menu: the "Link copied to
// clipboard" snackbar shows at the bottom, then goes away after its duration.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.waitForTimeout(1500);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Copy link'}).click();
    await page.waitForTimeout(400);
    await checkpoint('shown', {doc: false});
    await page.waitForTimeout(1800);
    await checkpoint('gone', {doc: false});
  }
};
