// "Edit color theme..." in the board menu: the swatches, a color's editor, and Cancel.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Edit color theme...'}).click();
    await page.waitForTimeout(1500);
    await checkpoint('dialog');
    await page.getByText('Blue', {exact: true}).click();
    await page.waitForTimeout(800);
    await checkpoint('editor');
    await page.keyboard.press('Escape');
    await settle();
    await page.getByRole('button', {name: 'Cancel'}).click();
    await page.waitForTimeout(800);
    await checkpoint('cancelled');
  }
};
