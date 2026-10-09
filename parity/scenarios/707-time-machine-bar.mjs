// The time machine's bar: one group of load older and newer, the timeline,
// play, previous and next step, the current state and close (Esc); the board
// hides its toolbar and grid while it shows. Esc closes it.
export default {
  fixture: 'basic',
  async run({page, checkpoint}) {
    await page.locator('[aria-description="Time machine"]').click();
    await page.locator('[aria-description="Play"]').waitFor();
    await checkpoint('open', {doc: false});
    await page.keyboard.press('Escape');
    await checkpoint('closed', {doc: false});
  }
};
