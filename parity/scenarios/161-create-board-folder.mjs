// Create a board and then a folder from the My boards page buttons: the
// board opens with its title being renamed, the folder opens empty.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await checkpoint('folder');
    await page.getByRole('button', {name: '+ New Board'}).click();
    await page.waitForTimeout(1500);
    await checkpoint('board');
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(1000);
    await checkpoint('folder2');
  }
};
