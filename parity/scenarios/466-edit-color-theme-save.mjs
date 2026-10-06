// Changing a theme color in the dialog recolors the board's objects; Save changes keeps it.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Edit color theme...'}).click();
    await page.waitForTimeout(1500);
    await page.getByText('Purple', {exact: true}).click();
    await page.waitForTimeout(600);
    const hex = page.locator('input').filter({hasText: /^$/}).nth(0);
    const inputs = page.locator('[role=dialog] input, [data-wc=color-theme-editor] input');
    const field = (await inputs.count()) ? inputs.first() : page.locator('input').first();
    await field.fill('2FA84F');
    await page.waitForTimeout(800);
    await checkpoint('edited');
    await page.keyboard.press('Escape');
    await settle();
    await page.getByRole('button', {name: 'Save changes'}).click();
    await page.waitForTimeout(1000);
    await checkpoint('saved');
  }
};
