// Found by parity/fuzz.mjs (server mode): an object dragged out starts being edited; Undo takes it
// back, but its edit stayed marked in the store (board.input.state) for an object that is gone.
// Unselecting everything ends the edit, as the original's eN does.
const fuzz = page => page.evaluate(() => window.__parity.fuzz());

export default {
  async run({page, checkpoint, settle}) {
    // "." picks the section tool; a drag draws a section out and starts editing its name.
    await page.mouse.move(700, 500);
    await page.keyboard.press('.');
    await settle();
    await page.mouse.move(596, 344);
    await page.mouse.down();
    await page.mouse.move(655, 559, {steps: 8});
    await page.mouse.up();
    await settle();
    const editing = (await fuzz(page)).inputObject;
    if (!editing) throw new Error('drawing the section out did not start editing it');
    await page.locator('[aria-label="Undo"]').first().click();
    await settle();
    const after = await fuzz(page);
    if (after.inputObject) throw new Error(`still editing ${after.inputObject} after Undo took it back`);
    await checkpoint('undone');
  }
};
