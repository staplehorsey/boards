// The titlebar's icon picker starts on the icon the item shows, its type's default when it has
// none (a board's wx-boards-board-v3): that icon is the picker's one recent icon, focused, above
// the categories. A picked icon becomes the item's :icon-name.
//
// The reference loads its icon index from its CDN once signed in, so locally it has none: it is
// given the packaged one through its own loader (xUd) to start from the same index. It can't
// load the icons' drawings either, so the drawings are compared by the port-only
// 592-item-icons-drawn; here the picker's choices, its focus and the picked icon are.
import {readFile} from 'node:fs/promises';
import {ROOT} from '../lib/harness.mjs';

const choices = page => page.evaluate(() =>
  [...document.querySelectorAll('[data-wc=select-icon-popup] [data-wc=icon-button]')].map(b => b.getAttribute('aria-label')));

export default {
  fixture: 'basic',
  path: '/?debug=1',
  async run({page, checkpoint, settle, target}) {
    const index = JSON.parse(await readFile(`${ROOT}/public/s/icons/lucide/index.json`, 'utf8'));
    if (target === 'reference') {
      // Its loader (xUd, which signing in runs) fetches the index this answers with (on the
      // context: the reference's service worker makes the request).
      await page.context().route('**/s/icons/icons_*.json', route => route.fulfill({json: index}));
      await page.evaluate(() => window.recovery.evaluate('$W.Kc(Vr, xUd($W.l(Vr)))'));
      await page.waitForFunction(() => window.recovery.evaluate('$W.Ue.I($W.x([$W.He.B($W.l(Vr), localVector([KKd, Dkc]))]))') !== 'nil');
    } else {
      await page.waitForFunction(() => window.__parity.get(['icon.state/root', 'icon.state/index']) !== 'nil');
    }
    await settle();
    await page.locator('[data-wc=changeable-item-icon]').click();
    await page.locator('[data-wc=select-icon-popup] [data-wc=icon-button]').first().waitFor();
    await settle();
    const opened = await choices(page);
    if (opened.length !== 1 || opened[0] !== 'boards board v3') throw new Error('the picker should offer the board icon only, not ' + JSON.stringify(opened));
    await checkpoint('picker', {png: false});
    await page.keyboard.type('rocket');
    await page.waitForFunction(() => [...document.querySelectorAll('[data-wc=select-icon-popup] [data-wc=icon-button]')]
      .some(b => b.getAttribute('aria-label') === 'rocket'));
    await settle();
    await checkpoint('search', {png: false});
    await page.locator('[data-wc=select-icon-popup] [data-wc=icon-button][aria-label=rocket]').click();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await checkpoint('picked', {png: false});
    // Opened again, it starts on the picked icon.
    await page.locator('[data-wc=changeable-item-icon]').click();
    await page.locator('[data-wc=select-icon-popup] [data-wc=icon-button]').first().waitFor();
    await settle();
    const again = await choices(page);
    if (again[0] !== 'rocket') throw new Error('the picker should start on the picked icon, not ' + JSON.stringify(again));
    await checkpoint('reopened', {png: false});
  }
};
