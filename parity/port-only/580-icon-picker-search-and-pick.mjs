// The icon picker over the packaged Lucide set: its categories, a search, keyboard focus and
// picking an icon, which the titlebar's icon then draws. (The reference can't load its icon
// partitions locally, so there is nothing to compare with.)
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.waitForTimeout(1200);
    await page.locator('[data-wc=changeable-item-icon]').click();
    await page.waitForTimeout(1200);
    const buttons = page.locator('[data-wc=select-icon-popup] [data-wc=icon-button]');
    // Without a search the picker lists the sets, not icons.
    const sets = await page.locator('[data-wc=select-icon-popup] [role=group] button[aria-label]').count();
    if (sets < 10) throw new Error('expected the icon categories, got ' + sets);
    await checkpoint('categories');
    // Searching lists icons that draw.
    await page.keyboard.type('star');
    // The partitions load on first use: wait for the results to draw.
    await page.waitForFunction(() => {
      const b = [...document.querySelectorAll('[data-wc=select-icon-popup] [data-wc=icon-button]')];
      return b.length >= 3 && b.every(e => e.querySelector('svg path, svg polygon, svg circle, svg rect, svg line'));
    }, null, {timeout: 8000}).catch(() => {});
    await page.waitForTimeout(500);
    const found = await buttons.count();
    if (found < 3) throw new Error('expected icons for "star", got ' + found);
    const drawn = await buttons.evaluateAll(els => els.filter(e => e.querySelector('svg path, svg polygon, svg circle, svg rect, svg line')).length);
    if (drawn < found) throw new Error(`only ${drawn} of ${found} icons are drawn`);
    const names = await buttons.evaluateAll(els => els.map(e => e.getAttribute('aria-label')));
    if (!names.some(n => /star/i.test(n))) throw new Error('no star among ' + names.slice(0, 8));
    await checkpoint('search');
    // The first result is focused; the arrow keys move on, Enter picks.
    await page.keyboard.press('ArrowRight');
    await page.waitForTimeout(300);
    await page.keyboard.press('Enter');
    // Picking closes the popup: wait for that, not for a time (the results may re-render as
    // partitions load, so press Enter again while it is still open).
    for (let i = 0; i < 5 && await page.locator('[data-wc=select-icon-popup]').count(); i++) {
      await page.waitForSelector('[data-wc=select-icon-popup]', {state: 'detached', timeout: 1500}).catch(() => {});
      if (await page.locator('[data-wc=select-icon-popup]').count()) await page.keyboard.press('Enter');
    }
    await page.keyboard.press('Escape');
    await settle();
    // The icon's partition loads on first use, so give it a moment to draw.
    const glyph = await page.waitForFunction(() => document.querySelector('[data-wc=changeable-item-icon] svg path, [data-wc=changeable-item-icon] svg polygon'), null, {timeout: 20000}).then(() => 1, () => 0);
    if (!glyph) throw new Error('the titlebar icon is not drawn after picking: ' + await page.evaluate(() => (document.querySelector('[data-wc=changeable-item-icon]') || {outerHTML: 'none'}).outerHTML.slice(0, 300)));
    // The page's icon becomes the board's icon.
    const favicon = await page.evaluate(() => document.querySelector('link[rel~=icon]').href);
    if (!favicon.startsWith('data:image/svg+xml,') || !/%3Csvg/.test(favicon)) throw new Error('the page icon is not the board icon: ' + favicon.slice(0, 80));
    await checkpoint('picked');
  }
};
