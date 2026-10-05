// Move a board into a new folder with the titlebar menu's "Move to...":
// the picker lists Recent and My boards, expands to show the folder, and
// moving the board changes its parent.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.press('Enter');
    await page.locator('[id^=navbar]').getByRole('link', {name: 'Untitled board'}).first().click();
    await page.waitForTimeout(800);
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.getByRole('menuitem', {name: 'Move to...'}).click();
    await checkpoint('picker', {doc: false});
    await page.locator('[role=option][aria-label="My boards"] button').first().click();
    await page.waitForTimeout(300);
    await checkpoint('expanded', {doc: false});
    await page.locator('[role=option]').nth(2).click();
    await page.waitForTimeout(800);
    await checkpoint('moved');
  }
};
