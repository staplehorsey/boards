// The Export… command is in the command menu (with its shortcut), and runs.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.mouse.move(700, 600);
    await page.keyboard.press('Control+k');
    await settle();
    await page.keyboard.type('Export');
    await settle();
    await checkpoint('menu');
    await page.keyboard.press('Enter');
    await page.waitForTimeout(1500);
    await checkpoint('run');
  }
};
