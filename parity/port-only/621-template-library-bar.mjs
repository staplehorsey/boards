// The template library folder (made by the first custom theme) shows a bar with New template and
// New color theme above its items. The reference has no such folder.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Edit color theme...'}).click();
    await page.waitForTimeout(1200);
    const save = page.locator('[data-wc=save-custom-theme]');
    if (!(await save.count())) return; // the reference
    await save.click();
    await page.getByText('Saved as a custom theme').waitFor();
    await page.getByRole('button', {name: 'Cancel'}).click();
    await settle();
    await page.locator('[id^=navbar]').getByText('Templates & color themes').first().click();
    await settle();
    await page.locator('[data-wc=library-bar]').waitFor();
    await page.locator('[data-wc=library-new-theme]').click();
    await settle();
    await checkpoint('library');
    await page.locator('[data-wc=library-new-template]').click();
    await page.waitForTimeout(800);
    const title = await page.locator('[data-wc=titlebar-overflow]').count();
    if (!title) throw new Error('the new template did not open');
    await checkpoint('template');
  }
};
