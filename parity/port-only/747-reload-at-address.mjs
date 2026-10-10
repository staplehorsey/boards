// A reload at an item's address opens that item, in the local library: a new board, a new doc
// and a page in a tabbed folder (the folder opens on that tab). An address that names no item
// opens what the app opens at /.
import assert from 'node:assert/strict';

export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    const ready = () => page.waitForFunction(() => window.__parity?.ready?.(), null, {timeout: 20000});
    const selected = () => page.evaluate(() => window.__parity.document().selected);
    const reload = async () => {
      await page.waitForTimeout(600); // the library saves after a short delay
      await page.reload();
      await ready();
      await settle();
    };
    const create = async kind => {
      const before = await selected();
      await page.locator('[aria-label="Create new..."]').first().click({force: true});
      await page.getByText(kind, {exact: true}).first().click();
      await page.waitForFunction(b => window.__parity.document().selected !== b && location.pathname.length > 1, before, {timeout: 10000});
      return selected();
    };

    for (const kind of ['Board', 'Doc']) {
      const made = await create(kind);
      const address = new URL(page.url()).pathname;
      await reload();
      assert.equal(new URL(page.url()).pathname, address, `the ${kind} keeps its address`);
      assert.equal(await selected(), made, `the reload opens the ${kind}`);
    }
    if (await page.locator('[data-wc=editor-page]').count() === 0) throw new Error('the doc does not show after the reload');

    // A tabbed folder: the board's Add page makes one, its new page the open tab.
    await page.locator('[id^=navbar]').getByText('Untitled board', {exact: true}).first().click();
    await page.waitForFunction(() => document.querySelector('[data-wc=titlebar-overflow]'));
    await page.locator('[data-wc=titlebar-overflow]').first().click();
    await page.locator('[data-wc=add-page-submenu]').click();
    await page.locator('[data-wc=add-board-page]').click();
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 2, null, {timeout: 10000});
    await page.keyboard.press('Escape');
    const tab = await selected();
    await page.waitForFunction(() => location.pathname.length > 1, null, {timeout: 10000});
    await reload();
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 2, null, {timeout: 10000});
    assert.equal(await selected(), tab, 'the reload opens the tabbed page');
    const current = await page.locator('[data-wc=multipage-tab][aria-current=page]').count();
    assert.equal(current, 1, 'its tab is the open one');
    await checkpoint('tabbed');

    // No such item: the app opens as at /.
    await page.goto(new URL('/nothing-here-AAAAAAAAAAAAAAAAAAAAAA?parity=1', page.url()).href);
    await ready();
    assert.ok(await selected(), 'an item opens');
  }
};
