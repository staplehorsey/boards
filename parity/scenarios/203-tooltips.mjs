// Hover tooltips: a toolbar tool's (with its key), the action bar's zoom out
// (above, with a modifier chord), and the help button's near the window's
// right edge (shifted to stay inside).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await settle();
    await page.locator('[aria-description="Sticky note"]').first().hover();
    await page.waitForTimeout(900);
    await checkpoint('tool', {doc: false});
    await page.mouse.move(700, 700);
    await page.waitForTimeout(700);
    await page.getByRole('button', {name: 'Zoom out', exact: true}).hover();
    await page.waitForTimeout(900);
    await checkpoint('zoom-out', {doc: false});
    await page.mouse.move(700, 700);
    await page.waitForTimeout(700);
    await page.getByRole('button', {name: 'Help & feedback', exact: true}).hover();
    await page.waitForTimeout(900);
    await checkpoint('help', {doc: false});
  }
};
