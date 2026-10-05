// A folder page adds its view, sort and selection commands to the command
// menu: searching for "view" lists the Grid and List view commands, and
// running "List view" switches the page to a list.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.mouse.move(700, 700);
    await page.keyboard.press('ControlOrMeta+k');
    await settle();
    await page.keyboard.type('sort');
    await settle();
    await page.waitForTimeout(500);
    await checkpoint('sort', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('list view');
    await settle();
    await page.waitForTimeout(500);
    await checkpoint('list-view', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await page.waitForTimeout(800);
    await checkpoint('listed');
  }
};
