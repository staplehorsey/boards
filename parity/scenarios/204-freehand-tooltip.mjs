// A freehand tool's tooltip: for an inactive tool it points at the marker
// beside the picture, for the active one at the picture itself.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('h');
    await settle();
    await page.locator('[aria-description="Eraser"]').first().hover();
    await page.waitForTimeout(900);
    await checkpoint('inactive', {doc: false});
    await page.mouse.move(700, 700);
    await page.waitForTimeout(700);
    await page.locator('[aria-description="Marker"]').first().hover();
    await page.waitForTimeout(900);
    await checkpoint('active', {doc: false});
  }
};
