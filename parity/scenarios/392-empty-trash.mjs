// The Trash's Empty trash button asks for confirmation, then empties the trash.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Delete board'}).click();
    await page.waitForTimeout(500);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'Trash', exact: true}).first().click();
    await page.waitForTimeout(500);
    await checkpoint('trash');
    await page.getByRole('button', {name: 'Empty trash', exact: true}).click();
    await settle();
    await checkpoint('confirm');
    await page.getByRole('button', {name: 'Yes, empty trash'}).click();
    await page.waitForTimeout(800);
    await checkpoint('emptied');
  }
};
