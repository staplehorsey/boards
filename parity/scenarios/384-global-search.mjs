// The titlebar's magnifier opens the global search popup; Escape closes it.
// (Typing isn't compared: the original's server search fails locally, while
// the port searches the local library.)
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1000);
    await page.getByRole('button', {name: 'Search', exact: true}).click();
    await page.waitForTimeout(800);
    await checkpoint('open', {doc: false});
    await page.keyboard.press('Escape');
    await page.waitForTimeout(500);
    await checkpoint('closed', {doc: false});
    await page.keyboard.press('ControlOrMeta+j');
    await page.waitForTimeout(500);
    await checkpoint('shortcut', {doc: false});
  }
};
