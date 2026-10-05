// A tabbed folder's titlebar menu offers Move to / Copy to / Delete.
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
    await page.getByRole('button', {name: /actions|more/i}).first().click();
    await settle();
    await checkpoint('menu');
  }
};
