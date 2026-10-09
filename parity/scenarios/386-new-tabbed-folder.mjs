// "+ New tabbed folder" creates a tabbed folder with a first page under a tab row; the + opens
// what to add (Board, Doc, Folder, From template) and Board adds a page.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    await page.waitForTimeout(1500);
    await checkpoint('created');
    // The reference's tabbed folder never finishes loading here, so only the port is driven further.
    const add = page.locator('[data-wc=multipage-add-page]');
    if (!(await add.count())) return;
    await add.click();
    await page.waitForTimeout(500);
    await checkpoint('add-menu', {doc: false});
    await page.locator('[data-wc=multipage-new-tab]').getByText('Board', {exact: true}).click();
    await page.waitForTimeout(1000);
    await checkpoint('second-page');
    await page.locator('[data-wc=multipage-tab]').first().click();
    await settle();
    await checkpoint('first-page');
  }
};
