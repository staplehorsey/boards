// Found by parity/fuzz.mjs (docs mode): the board toolbar's icon picker open (the Icon tool), the
// workspace search, then the titlebar's Change icon picker over it. Escape closed the titlebar's
// picker and left the focus on its button, so no later Escape reached the toolbar's picker: the Icon
// tool and its picker stayed. As in the original, the focus goes back into the picker still open
// under it, whose Escape then closes it.
export default {
  async run({page, checkpoint, settle}) {
    const press = async label => {
      await page.locator(`[aria-label="${label}"], [aria-description="${label}"]`).first().click();
      await settle();
    };
    await press('Icon');
    await press('Search');
    await page.locator('[data-wc=changeable-item-icon]').first().click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    const after1 = await page.evaluate(() => document.activeElement?.getAttribute('placeholder'));
    if (after1 !== 'Search icons') throw new Error(`the focus is not back in the toolbar's picker after the first Escape: ${after1}`);
    await page.keyboard.press('Escape');
    await settle();
    const f = await page.evaluate(() => window.__parity.fuzz());
    if (/:icon/.test(String(f.tool))) throw new Error(`the Icon tool is still active after the second Escape: ${f.tool}`);
    const menus = await page.evaluate(() => document.querySelectorAll('[role=menu]').length);
    if (menus) throw new Error(`${menus} picker(s) still open after two Escapes`);
    await checkpoint('closed');
  }
};
