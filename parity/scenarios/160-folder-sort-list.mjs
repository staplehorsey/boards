// Sort a folder page from the sort options menu and the list headings,
// and switch between the grid and list views with the L and G keys.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: 'Sort options'}).click();
    await checkpoint('sortopts');
    await page.getByRole('menuitem', {name: 'Name'}).click();
    await checkpoint('byname');
    await page.keyboard.press('l');
    await checkpoint('list');
    await page.getByRole('button', {name: 'Modified', exact: true}).click();
    await checkpoint('bymodified');
    await page.getByRole('button', {name: 'Modified', exact: true}).click();
    await checkpoint('reversed');
    await page.getByRole('button', {name: 'Remove sort'}).click();
    await checkpoint('removed');
    await page.keyboard.press('g');
    await checkpoint('grid');
  }
};
