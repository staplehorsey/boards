// The Copy to… and Move to… commands open the item menu on the destination picker.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.mouse.move(700, 600);
    await page.keyboard.press('Control+k');
    await settle();
    await page.keyboard.type('Copy to');
    await settle();
    await checkpoint('menu');
    await page.keyboard.press('Enter');
    await page.waitForTimeout(1200);
    await checkpoint('picker');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Control+k');
    await settle();
    await page.keyboard.type('Move to');
    await page.keyboard.press('Enter');
    await page.waitForTimeout(1200);
    await checkpoint('move');
  }
};
