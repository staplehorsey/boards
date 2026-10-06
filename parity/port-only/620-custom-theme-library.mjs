// Save as custom theme keeps the board's theme in the workspace library; the Current theme list
// applies it (to this board here) and names it. The reference's dialog has no library.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Edit color theme...'}).click();
    await page.waitForTimeout(1200);
    const current = page.locator('[data-wc=current-theme]');
    if (!(await current.count())) return; // the reference
    if (!/Default theme/.test(await current.innerText())) throw new Error('current theme: ' + (await current.innerText()));
    await page.getByText('Purple', {exact: true}).click();
    await page.waitForTimeout(500);
    const inputs = page.locator('[role=dialog] input, [data-wc=color-theme-editor] input');
    await ((await inputs.count()) ? inputs.first() : page.locator('input').first()).fill('2FA84F');
    await page.waitForTimeout(500);
    await page.keyboard.press('Escape');
    await page.locator('[data-wc=save-custom-theme]').click();
    await page.getByText('Saved as a custom theme').waitFor();
    await current.click();
    const rows = page.locator('[data-wc=theme-list] [role=menuitem]');
    await page.waitForTimeout(300);
    const texts = await rows.allInnerTexts();
    if (texts.length !== 2 || !/^Theme from /.test(texts[1])) throw new Error('theme list: ' + JSON.stringify(texts));
    await checkpoint('list');
    await rows.nth(1).click();
    await page.waitForTimeout(500);
    if (!/^Theme from /.test(await current.innerText())) throw new Error('current theme not applied');
    await page.getByRole('button', {name: 'Save changes'}).click();
    await settle();
    await checkpoint('applied');
  }
};
