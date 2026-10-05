// Select boards on a folder page with the card checkboxes, Escape and
// select-all, then move the selection to the Trash with the Delete key.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.locator('[data-wc=item-card]').first().hover();
    await checkpoint('hover');
    await page.getByRole('checkbox', {name: 'Select Untitled board'}).click();
    await checkpoint('selected');
    await page.keyboard.press('Escape');
    await checkpoint('cleared');
    await page.mouse.move(900, 700);
    await page.keyboard.press('ControlOrMeta+a');
    await checkpoint('all');
    await page.locator('[data-wc=item-card]').first().click();
    await checkpoint('toggled');
    await page.locator('[data-wc=item-card]').first().hover();
    await page.getByRole('checkbox', {name: 'Select Untitled board'}).click();
    await page.keyboard.press('Delete');
    await page.waitForTimeout(500);
    await checkpoint('deleted');
  }
};
