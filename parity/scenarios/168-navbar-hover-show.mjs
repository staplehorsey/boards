// An unpinned navbar shows while the pointer is over its toggle button and
// the navbar, and hides once the pointer moves away.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.waitForTimeout(1000);
    await page.mouse.click(1000, 800);
    await page.keyboard.press('ControlOrMeta+e');
    await page.waitForTimeout(600);
    await page.mouse.move(28, 24, {steps: 5});
    await page.waitForTimeout(600);
    await checkpoint('shown', {doc: false});
    await page.mouse.move(120, 300, {steps: 5});
    await page.waitForTimeout(600);
    await checkpoint('over-navbar', {doc: false});
    await page.mouse.move(900, 500, {steps: 5});
    await page.waitForTimeout(800);
    await checkpoint('hidden', {doc: false});
  }
};
