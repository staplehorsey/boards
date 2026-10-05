// Right-click navbar rows: a board's menu, Trash's menu and My boards',
// then duplicate the board from its menu.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar] [data-wc=item]').first().click({button: 'right'});
    await checkpoint('item-menu', {doc: false});
    await page.keyboard.press('Escape');
    await page.locator('[id^=navbar]').getByRole('link', {name: 'Trash', exact: true}).first().click({button: 'right'});
    await checkpoint('trash-menu', {doc: false});
    await page.keyboard.press('Escape');
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
    await checkpoint('section-menu', {doc: false});
    await page.keyboard.press('Escape');
    await page.mouse.click(150, 700);
    await page.locator('[id^=navbar] [data-wc=item]').first().click({button: 'right'});
    await page.getByRole('menuitem', {name: 'Duplicate board'}).click();
    await page.waitForTimeout(1000);
    await checkpoint('duplicated');
  }
};
