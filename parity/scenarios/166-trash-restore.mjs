// Delete the board, open the Trash, select it and restore it.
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
    await page.getByRole('checkbox', {name: 'Select Untitled board'}).click();
    await checkpoint('selected');
    await page.getByText('Restore', {exact: true}).click();
    await page.waitForTimeout(500);
    await checkpoint('restored');
  }
};
