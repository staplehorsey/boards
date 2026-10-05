// Rename a board in place in the navbar, from its context menu.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar] [data-wc=item]').first().click({button: 'right'});
    await page.getByRole('menuitem', {name: 'Rename board'}).click();
    await checkpoint('renaming', {doc: false});
    await page.keyboard.type('Plans');
    await checkpoint('typed');
    await page.keyboard.press('Enter');
    await checkpoint('renamed');
  }
};
