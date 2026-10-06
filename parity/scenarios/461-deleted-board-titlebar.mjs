// Opening a board from the Trash: its titlebar offers Restore and says Deleted.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Delete board'}).click();
    await page.waitForTimeout(800);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'Trash', exact: true}).first().click();
    await page.waitForTimeout(800);
    await page.getByRole('link', {name: /Untitled board/}).last().click();
    await page.waitForTimeout(1500);
    await checkpoint('deleted');
    await page.getByRole('button', {name: 'Restore'}).click();
    await page.waitForTimeout(800);
    await checkpoint('restored');
  }
};
