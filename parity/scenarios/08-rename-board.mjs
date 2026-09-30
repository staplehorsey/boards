// Rename the open board through the title control.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-description="Click to rename"]').first().click();
    await settle();
    await checkpoint('editing', {doc: false});
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('Renamed board');
    await page.keyboard.press('Enter');
    await checkpoint('renamed');
  }
};
