// Defmod-E unpins the navbar (it slides away), and pins it again.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.waitForTimeout(1000);
    await page.mouse.click(1000, 800);
    await page.keyboard.press('ControlOrMeta+e');
    await page.waitForTimeout(600);
    await checkpoint('unpinned');
    await page.keyboard.press('ControlOrMeta+e');
    await page.waitForTimeout(600);
    await checkpoint('pinned');
  }
};
