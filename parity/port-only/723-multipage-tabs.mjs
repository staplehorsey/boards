// A tabbed folder's tabs (original: multipage.views IHi/HHi/FHi, EHi/DHi): the + opens its menu
// over the page (not clipped by the tab row), in the original's order; a new board page starts
// renaming in its tab; the selected tab's title renames the page; its chevron opens the page's
// actions menu, and shift-defmod-i its info; another tab's click switches pages. An untitled page's
// tab says "untitled".
// Fixture: My boards > Tabs (pages Alpha, Beta).
import assert from 'node:assert/strict';

const visible = (page, locator) => locator.evaluate(el => {
  const r = el.getBoundingClientRect();
  const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  return r.width > 0 && r.height > 0 && r.bottom <= innerHeight && (el === hit || el.contains(hit));
});

export default {
  fixture: 'multipage',
  async run({page, checkpoint, settle}) {
    const tabs = page.locator('[data-wc=multipage-tab]');
    const labels = async () => (await tabs.allInnerTexts()).map(s => s.trim());
    const current = () => page.locator('[data-wc=multipage-tab][aria-current=page]').innerText();
    const doc = () => page.evaluate(() => window.__parity.document().data);
    await page.locator('[id^=navbar]').getByText('Tabs', {exact: true}).first().click();
    await tabs.first().waitFor();
    await settle();
    assert.deepEqual(await labels(), ['Alpha', 'Beta']);
    assert.equal(await current(), 'Alpha', 'the first page opens');
    await checkpoint('tabs');

    // The + menu shows over the board, its rows in the original's order.
    await page.locator('[data-wc=multipage-add-page]').click();
    const menu = page.locator('[data-wc=multipage-new-tab]');
    await menu.waitFor();
    assert.deepEqual((await menu.getByRole('menuitem').allInnerTexts()).map(s => s.trim()), ['Board', 'Doc', 'From template', 'Folder']);
    for (const row of await menu.getByRole('menuitem').all()) assert.ok(await visible(page, row), 'an add menu row is visible');
    await checkpoint('add-menu', {doc: false});
    await menu.getByText('Board', {exact: true}).click();
    await page.waitForFunction(() => document.activeElement?.getAttribute('data-wc') === 'item-name-input');
    assert.equal(await tabs.count(), 3, 'the new page is the last tab');
    await page.keyboard.type('Gamma');
    await page.keyboard.press('Enter');
    await page.waitForFunction(() => [...document.querySelectorAll('[data-wc=multipage-tab]')].some(t => t.innerText.trim() === 'Gamma'));
    assert.equal(await current(), 'Gamma');
    await checkpoint('added');

    // Another tab switches pages; its title then renames it.
    await tabs.nth(0).click();
    await page.waitForFunction(() => document.querySelector('[data-wc=multipage-tab][aria-current=page]')?.innerText.trim() === 'Alpha');
    await tabs.nth(0).locator('[data-wc=item-name]').click();
    const input = page.locator('[data-wc=item-name-input]');
    await input.waitFor();
    await input.fill('First');
    await page.keyboard.press('Enter');
    await input.waitFor({state: 'detached'});
    assert.deepEqual(await labels(), ['First', 'Beta', 'Gamma']);
    assert.match(await doc(), /"First"/, 'the new title is saved');
    assert.equal(await current(), 'First', 'renaming stays on the page');
    await checkpoint('renamed');

    // The chevron opens the page's actions menu, whose Delete takes the page out.
    await tabs.nth(0).locator('[data-wc=multipage-tab-more]').click();
    const del = page.locator('[data-wc=delete-file-menu-item]');
    await del.waitFor();
    assert.ok(await visible(page, del), 'the tab menu is visible');
    await checkpoint('tab-menu', {doc: false});
    await page.keyboard.press('Escape');
    await del.waitFor({state: 'detached'});

    // shift-defmod-i opens the selected page's info.
    await page.mouse.click(900, 600);
    await page.keyboard.press('Shift+ControlOrMeta+i');
    await page.getByText('Board info', {exact: true}).waitFor();
    await checkpoint('info', {doc: false});
    await page.keyboard.press('Escape');

    // A doc page doesn't start renaming; untitled, its tab says so.
    await page.locator('[data-wc=multipage-add-page]').click();
    await menu.getByText('Doc', {exact: true}).click();
    await page.waitForFunction(() => document.querySelectorAll('[data-wc=multipage-tab]').length === 4);
    await page.waitForFunction(() => document.querySelector('[data-wc=multipage-tab][aria-current=page]')?.innerText.trim() === 'untitled');
    await checkpoint('doc-page');
  }
};
