// Copy a selected board into a folder from the folder page's selection
// banner, choosing the folder in the picker with the keyboard.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.press('Enter');
    await page.waitForTimeout(150);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.locator('[data-wc=item-card]').last().hover();
    await page.getByRole('checkbox', {name: 'Select Untitled board'}).click();
    await checkpoint('selected');
    await page.getByText('Copy', {exact: true}).click();
    await page.waitForTimeout(300);
    await checkpoint('picker');
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(150);
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(150);
    await page.keyboard.press('ArrowRight');
    await page.waitForTimeout(150);
    await page.waitForTimeout(200);
    await checkpoint('keys');
    await page.keyboard.press('ArrowDown');
    await page.waitForTimeout(150);
    await page.keyboard.press('Enter');
    await page.waitForTimeout(150);
    await page.waitForTimeout(800);
    await checkpoint('copied');
  }
};
