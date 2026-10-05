// Drag a board card from the My boards page onto a folder in the navbar: the
// row shows where it would go while hovered, and dropping moves the board
// into the folder (it leaves the page).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    await page.getByRole('button', {name: '+ New folder'}).click();
    await page.waitForTimeout(800);
    await page.keyboard.type('Alpha');
    await page.keyboard.press('Enter');
    await page.waitForTimeout(500);
    await page.locator('[id^=navbar]').getByRole('link', {name: 'My boards', exact: true}).first().click();
    await settle();
    const card = page.locator('[data-wc=item-card]', {hasText: 'Untitled board'}).first();
    const row = page.locator('[id^=navbar]').locator('[data-wc=item]', {hasText: 'Alpha'}).first();
    const from = await card.boundingBox();
    const to = await row.boundingBox();
    await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
    await page.mouse.down();
    await page.mouse.move(to.x + to.width / 2, to.y + to.height / 2, {steps: 12});
    await page.waitForTimeout(300);
    await checkpoint('hover', {doc: false});
    await page.mouse.up();
    await page.waitForTimeout(800);
    await checkpoint('dropped');
  }
};
