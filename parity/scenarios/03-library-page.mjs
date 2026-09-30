// The My boards folder page lists boards as cards.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await checkpoint('folder-page');
  }
};
