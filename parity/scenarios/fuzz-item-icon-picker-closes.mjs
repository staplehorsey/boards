// Found by parity/fuzz.mjs: the board's icon picker (Change icon, in the title bar) only closed on
// its own button or Escape, so a press on the canvas left it open, and with the freehand tool on,
// the Escapes meant for the tool went to the picker. A press outside closes it, as in the original.
export default {
  async run({page, checkpoint, settle}) {
    const change = page.locator('[aria-description="Change icon"]').first();
    await change.click();
    await settle();
    await checkpoint('open', {doc: false});
    await page.mouse.click(900, 600);
    await settle();
    await checkpoint('pressed-canvas', {doc: false});
    // With the freehand tool: a stroke closes the picker, then Escape leaves the tool.
    await page.locator('[aria-description="Freehand drawing"]').first().click();
    await settle();
    await change.click();
    await settle();
    await page.mouse.move(1100, 450);
    await page.mouse.down();
    await page.mouse.move(800, 380, {steps: 8});
    await page.mouse.up();
    await settle();
    await checkpoint('stroke');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('escaped');
  }
};
