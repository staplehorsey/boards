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
    await page.waitForTimeout(600);
    await page.keyboard.press('Escape');
    await settle();
    // The icon's partition loads on first use, so give it a moment to draw.
    const glyph = await page.waitForFunction(() => document.querySelector('[data-wc=changeable-item-icon] svg path, [data-wc=changeable-item-icon] svg polygon'), null, {timeout: 6000}).then(() => 1, () => 0);
    if (!glyph) throw new Error('the titlebar icon is not drawn after picking');
    await checkpoint('picked');
  }
};
