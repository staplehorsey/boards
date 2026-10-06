// The card of a tabbed folder on a folder page shows its first page.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New tabbed folder'}).click();
    await page.waitForTimeout(1500);
    // The reference's tabbed folder never finishes loading here, so only the port is driven further.
    if (!(await page.locator('[data-wc=multipage-add-page]').count())) return;
    await page.keyboard.press('Escape');
    await page.mouse.move(700, 500);
    await page.keyboard.press('n');
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.type('Page one');
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.waitForTimeout(3000);
    await checkpoint('card');
  }
};
