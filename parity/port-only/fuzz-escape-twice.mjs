// Two Escapes typed quickly after typing into a new sticky: the first ends the edit, the second
// unselects it, as in the original. The keyboard bindings read the db while the first Escape's
// events were still queued, so the second ended the (already ended) edit again and the note stayed
// selected (found through port-only 612).
export default {
  async run({page, checkpoint, settle}) {
    await page.locator('[aria-description="Sticky note"]').first().click();
    await settle();
    await page.mouse.click(700, 500);
    await settle();
    await page.keyboard.type('Two escapes');
    await settle();
    await page.keyboard.press('Escape');
    await page.keyboard.press('Escape');
    await settle();
    const f = await page.evaluate(() => window.__parity.fuzz());
    if (f.inputObject) throw new Error('still editing after two Escapes');
    const selected = f.viewports.flatMap(v => v.selected);
    if (selected.length) throw new Error(`still selected after two Escapes: ${selected}`);
    await checkpoint('unselected');
  }
};
