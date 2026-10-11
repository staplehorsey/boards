// Item icons in server mode: an item without an icon of its own shows its type's
// default (a board's, a doc's, a folder's), the titlebar's picker opens on it with
// icons to choose, and a picked icon draws in the titlebar, the sidebar and a
// second browser, light and dark.
//
//   BOARDS_URL=http://localhost:8915 node tests/server/item-icons-ui.mjs
import {assert, login, run, step, waitFor} from './lib.mjs';

// The drawn shapes of an icon (an empty <svg> or an empty box draws nothing).
const DRAWN = 'svg path, svg polygon, svg circle, svg rect, svg line, svg polyline, svg ellipse';

const titlebarIcon = p => p.locator('[data-wc="changeable-item-icon"]').first();
const popup = p => p.locator('[data-wc="select-icon-popup"]');
const drawn = (p, sel) => p.evaluate(([sel, drawnSel]) => !!document.querySelector(sel)?.querySelector(drawnSel), [sel, DRAWN]);
// The sidebar's row of `title` draws an icon (whose first path starts with `pathStart`). The
// sidebar is the column on the left; a row is the nearest ancestor that has the title.
const sidebarDrawn = (p, title, pathStart = '') => p.evaluate(([title, pathStart]) =>
  [...document.querySelectorAll('svg path')].some(path => {
    if (path.getBoundingClientRect().left > 300 || !(path.getAttribute('d') || '').startsWith(pathStart)) return false;
    let row = path.closest('svg');
    for (let i = 0; i < 4 && row && !row.textContent.includes(title); i++) row = row.parentElement;
    return !!row && row.textContent.includes(title);
  }), [title, pathStart]);

await run('item icons UI', async browser => {
  const alice = await login(browser, 'IconUiAlice');
  const {page} = alice;

  await step('a board without an icon shows the board icon in the titlebar and the sidebar', async () => {
    await titlebarIcon(page).waitFor();
    await waitFor(() => drawn(page, '[data-wc="changeable-item-icon"]'), {message: 'the titlebar board icon to draw'});
    await waitFor(() => sidebarDrawn(page, 'Untitled board'), {message: 'the sidebar board icon to draw'});
  });

  await step('the picker opens on the board icon, with icons to choose', async () => {
    await titlebarIcon(page).click();
    await popup(page).waitFor();
    await waitFor(() => page.evaluate(s => document.querySelectorAll(s).length,
      '[data-wc="select-icon-popup"] [data-wc="icon-button"] svg path, [data-wc="select-icon-popup"] [data-wc="icon-button"] svg rect')
      .then(n => n > 0), {message: 'an icon drawn in the picker'});
    const sets = await popup(page).locator('[role=group] button[aria-label]').count();
    assert.ok(sets > 10, 'the categories are listed: ' + sets);
  });

  await step('a picked icon draws in the titlebar, the sidebar, and after a reload', async () => {
    await page.keyboard.type('rocket');
    await waitFor(() => page.evaluate(() => [...document.querySelectorAll('[data-wc="select-icon-popup"] [data-wc="icon-button"]')]
      .some(b => b.getAttribute('aria-label')?.includes('rocket') && b.querySelector('svg path'))), {message: 'the rocket icon in the results'});
    // Picking keeps the picker open, for a color to go with the icon (as the original's TBe does).
    await popup(page).locator('[data-wc="icon-button"][aria-label*="rocket"]').first().click();
    await page.keyboard.press('Escape');
    await waitFor(async () => (await popup(page).count()) === 0, {message: 'the picker to close'});
    // The titlebar draws the rocket (Lucide's rocket has a path starting "M4.5 16.5").
    const rocket = s => page.evaluate(sel => !!document.querySelector(sel)?.querySelector('svg path[d^="M4.5 16.5"]'), s);
    await waitFor(() => rocket('[data-wc="changeable-item-icon"]'), {message: 'the rocket in the titlebar'});
    await waitFor(() => sidebarDrawn(page, 'Untitled board', 'M4.5 16.5'), {message: 'the rocket in the sidebar'});
    await page.reload();
    await titlebarIcon(page).waitFor();
    await waitFor(() => rocket('[data-wc="changeable-item-icon"]'), {message: 'the rocket in the titlebar after a reload'});
  });

  await step('a second browser, in dark mode, draws the picked icon too', async () => {
    const second = await login(browser, 'IconUiAlice');
    await second.page.emulateMedia({colorScheme: 'dark'});
    await titlebarIcon(second.page).waitFor();
    await waitFor(() => second.page.evaluate(() =>
      !!document.querySelector('[data-wc="changeable-item-icon"] svg path[d^="M4.5 16.5"]')), {message: 'the rocket in the other browser'});
    // Not the empty hover box: the glyph has a size and a color.
    const box = await second.page.locator('[data-wc="changeable-item-icon"] svg').first().boundingBox();
    assert.ok(box && box.width === 16 && box.height === 16, 'a 16px glyph: ' + JSON.stringify(box));
    await second.ctx.close();
  });
});
