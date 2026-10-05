// A board two folders deep: the titlebar shows its folder, and the further
// ancestors in a menu behind the ellipsis button, shown on hover.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.press('Enter');
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.press('Enter');
    await checkpoint('inner-folder');
    await page.getByRole('button', {name: '+ New Board'}).click();
    await page.waitForTimeout(1500);
    await page.keyboard.press('Enter');
    await page.waitForTimeout(300);
    await checkpoint('board');
    await page.locator('[aria-haspopup=menu][aria-expanded]').first().hover();
    await page.waitForTimeout(500);
    await checkpoint('ancestors', {doc: false});
  }
};
