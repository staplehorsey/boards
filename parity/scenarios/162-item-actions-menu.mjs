// The titlebar's item actions menu: open it, show the board info panel,
// then delete the board from the menu (it goes to the Trash and My boards
// opens).
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    // Let the icon sprites load first, so they come before the menu's layer.
    await page.waitForTimeout(1500);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await checkpoint('menu');
    await page.getByRole('menuitem', {name: 'Get board info'}).click();
    await checkpoint('info', {doc: false});
    await page.keyboard.press('Escape');
    await checkpoint('closed', {doc: false});
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Delete board'}).click();
    await page.waitForTimeout(500);
    await checkpoint('deleted');
  }
};
