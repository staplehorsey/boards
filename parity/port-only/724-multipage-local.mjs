// Tabbed folders in the local library (the original's feature :multipage, on everywhere): a
// board's Add page wraps it in a tabbed folder named after it, with the new page; tabs rename,
// reorder, delete and come back from Show deleted pages; all of it stays after a reload; and
// Export all boards / Import boards… bring the tabbed folder back with its pages.
import assert from 'node:assert/strict';

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    const nav = page.locator('[id^=navbar]');
    const tabs = page.locator('[data-wc=multipage-tab]');
    const labels = async () => (await tabs.allInnerTexts()).map(s => s.trim());
    const current = () => page.locator('[data-wc=multipage-tab][aria-current=page]').innerText().then(s => s.trim());
    const until = (fn, arg) => page.waitForFunction(fn, arg, {timeout: 10000});
    const tabsAre = want => until(w => JSON.stringify([...document.querySelectorAll('[data-wc=multipage-tab]')]
      .map(t => t.innerText.trim())) === w, JSON.stringify(want));
    const rename = async title => {
      const input = page.locator('[data-wc=item-name-input]');
      if (!(await input.count())) await page.locator('[data-wc=multipage-tab][aria-current=page] [data-wc=item-name]').click();
      await input.fill(title);
      await page.keyboard.press('Enter');
      await input.waitFor({state: 'detached'});
    };

    // Add page on the board: a tabbed folder in its place, the board and the new page its tabs.
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.locator('[data-wc=add-page-submenu]').click();
    await page.locator('[data-wc=add-board-page]').click();
    await until(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 2);
    await rename('Second');
    await tabsAre(['Untitled board', 'Second']);
    await nav.getByText('Untitled board', {exact: true}).first().waitFor();
    await checkpoint('wrapped');

    // Rename the first tab, add a doc, reorder.
    await tabs.first().click();
    await until(() => document.querySelector('[data-wc=multipage-tab][aria-current=page]')?.innerText.trim() === 'Untitled board');
    await rename('First');
    await page.locator('[data-wc=multipage-add-page]').click();
    await page.locator('[data-wc=multipage-new-tab]').getByText('Doc', {exact: true}).click();
    await until(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 3);
    await rename('Third');
    await tabsAre(['First', 'Second', 'Third']);
    const third = await tabs.nth(2).boundingBox(), first = await tabs.nth(0).boundingBox();
    await page.mouse.move(third.x + third.width / 2, third.y + third.height / 2);
    await page.mouse.down();
    await page.mouse.move(first.x + 4, third.y + third.height / 2, {steps: 8});
    await page.mouse.up();
    await tabsAre(['Third', 'First', 'Second']);
    await settle();
    await checkpoint('reordered');

    // Delete Second from its tab's menu; Show deleted pages puts it back.
    await tabs.filter({hasText: 'Second'}).click();
    await until(() => document.querySelector('[data-wc=multipage-tab][aria-current=page]')?.innerText.trim() === 'Second');
    await tabs.filter({hasText: 'Second'}).locator('[data-wc=multipage-tab-more]').click();
    await page.locator('[data-wc=delete-file-menu-item]').click();
    await tabsAre(['Third', 'First']);
    await page.getByRole('button', {name: /actions|more/i}).first().click();
    await page.locator('[data-wc=show-deleted-menu-item]').click();
    await page.locator('[data-wc=removed-item]').first().hover();
    await page.locator('[data-wc=removed-item-restore]').first().click();
    await tabsAre(['Third', 'First', 'Second']);
    await page.locator('[data-wc=removed-items-close]').click().catch(() => {});

    // A reload keeps it all.
    await page.waitForTimeout(600); // the library saves after a short delay
    await page.reload();
    await page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 20000});
    await nav.getByText('Untitled board', {exact: true}).first().click();
    await tabsAre(['Third', 'First', 'Second']);
    await checkpoint('reloaded');

    // Export all boards, then import the file: a second tabbed folder with the same pages.
    await nav.getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
    const download = page.waitForEvent('download');
    await page.getByRole('menuitem', {name: 'Export all boards'}).click();
    const file = await (await download).path();
    await nav.getByRole('link', {name: 'My boards', exact: true}).first().click({button: 'right'});
    const chooser = page.waitForEvent('filechooser');
    await page.getByRole('menuitem', {name: 'Import boards…'}).click();
    await (await chooser).setFiles(file);
    await until(() => [...document.querySelectorAll('[id^=navbar] [data-wc=item]')]
      .filter(e => e.innerText.trim().startsWith('Untitled board')).length >= 2);
    await tabsAre(['Third', 'First', 'Second']);
    assert.equal(await current(), 'Third', 'the import opens its first page');
    await checkpoint('imported');
  }
};
