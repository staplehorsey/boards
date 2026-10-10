// Found by parity/fuzz.mjs: defmod-l in the template browser (focus its search) took an event its
// key binding never gets, and threw. It focuses the search field.
export default {
  async run({page, settle}) {
    await page.locator('[aria-description="Template"]').first().click();
    await settle();
    await page.mouse.move(700, 500);
    await page.keyboard.press('ControlOrMeta+l');
    await settle();
    const focused = await page.evaluate(() => document.activeElement?.tagName);
    if (focused !== 'INPUT') throw new Error(`defmod-l did not focus the template search: focus on ${focused}`);
  }
};
