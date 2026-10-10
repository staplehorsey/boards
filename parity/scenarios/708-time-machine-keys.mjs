// With the time machine open the board is only a viewer, as the original's:
// a tool's key and a press add nothing, select all and Delete delete nothing,
// Enter edits nothing, and the board is as it was once the time machine closes.
export default {
  fixture: 'basic',
  async run({page, settle, checkpoint}) {
    await page.locator('[aria-description="Time machine"]').click();
    await page.locator('[aria-description="Play"]').waitFor();
    await settle();
    await page.keyboard.press('n');
    await page.mouse.click(900, 500);
    await settle();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.press('Delete');
    await settle();
    await page.keyboard.press('Enter');
    await settle();
    await checkpoint('keys');
    await page.locator('[aria-description="Close"]').last().click();
    await page.locator('[aria-description="Play"]').waitFor({state: 'detached'});
    await settle();
    await checkpoint('closed');
  }
};
