// The Export shortcut (defmod-shift-e) opens the export dialog with the canvas focused.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.mouse.click(700, 600);
    await settle();
    await page.keyboard.press('Control+Shift+E');
    await page.waitForTimeout(1500);
    await checkpoint('dialog');
  }
};
