// Item icons draw wherever items show: an item without an icon of its own shows its type's
// default (original: items.icon.model/default-icon-name, YSa, through $W.Ao) in the sidebar,
// the tabs, the titlebar and search; the titlebar's picker opens with icons to choose (the shown
// one first); a picked icon draws in the tab, the titlebar, the sidebar and search, in light and
// dark. (The reference can't load its icons' drawings, so 471-item-icon-defaults compares the
// picker and the picked icon's name with it, and this checks the drawings.)
// Fixture: My boards > Tabs (pages Alpha, Beta).
import assert from 'node:assert/strict';

// A path of each icon, as the packaged Lucide index draws it.
const PATH_OF = {
  board: 'M2 3h20',            // presentation (wx-boards-board-v3)
  doc: 'M6 22a2 2 0 0 1-2-2V4', // file-text (wx-boards-doc-v3)
  tabs: 'M20 5a2 2 0 0 1 2 2v7', // folders (wx-boards-folder-tabbed)
  rocket: 'M4.5 16.5'
};

// The paths drawn in the elements of `selector` whose text is `text` (any, without one).
const pathsIn = (page, selector, text) => page.evaluate(([selector, text]) =>
  [...document.querySelectorAll(selector)].filter(e => text == null || e.textContent.trim() === text)
    .map(e => [...e.querySelectorAll('svg path')].map(p => p.getAttribute('d').slice(0, 12))), [selector, text]);
// Waits for one of them to draw a path starting `start` (the icon's partition loads on first use).
const drawsIcon = async (page, selector, text, start) => {
  const drawn = await page.waitForFunction(([selector, text, start]) =>
    [...document.querySelectorAll(selector)].some(e => (text == null || e.textContent.trim() === text)
      && [...e.querySelectorAll('svg path')].some(p => p.getAttribute('d')?.startsWith(start))),
  [selector, text, start], {timeout: 8000}).then(() => true, () => false);
  assert.ok(drawn, `${selector} "${text}" draws ${start}: ${JSON.stringify(await pathsIn(page, selector, text))}`);
};

const SIDEBAR_ROW = '[id^=navbar] [data-wc=item]';
const TAB = '[data-wc=multipage-tab]';

export default {
  fixture: 'multipage',
  async run({page, checkpoint, settle}) {
    await page.locator('[id^=navbar]').getByText('Tabs', {exact: true}).first().click();
    await page.locator(TAB).first().waitFor();
    await settle();

    // Defaults: the tabbed folder's in the sidebar, the board pages' in their tabs.
    await drawsIcon(page, SIDEBAR_ROW, 'Tabs', PATH_OF.tabs);
    await drawsIcon(page, TAB, 'Alpha', PATH_OF.board);
    await drawsIcon(page, TAB, 'Beta', PATH_OF.board);
    // A doc page shows the doc icon.
    await page.locator('[data-wc=multipage-add-page]').click();
    await page.locator('[data-wc=multipage-new-tab]').getByText('Doc', {exact: true}).click();
    await page.locator(TAB).nth(2).waitFor();
    await settle();
    await drawsIcon(page, TAB, 'untitled', PATH_OF.doc);
    await checkpoint('defaults');

    // The picker of the board page Alpha opens on a search of its title (as the original's VBe
    // starts it), with the icons found drawn.
    await page.locator(TAB).filter({hasText: 'Alpha'}).click();
    await page.waitForFunction(() => document.querySelector('[data-wc=multipage-tab][aria-current=page]')?.textContent.includes('Alpha'));
    await settle();
    await page.locator(`${TAB}[aria-current=page] [data-wc=changeable-item-icon]`).click();
    const choice = '[data-wc=select-icon-popup] [data-wc=icon-button]';
    await page.locator(choice).first().waitFor();
    assert.equal(await page.locator('[data-wc=select-icon-popup] input').inputValue(), 'alpha');
    await drawsIcon(page, choice, null, 'M');
    await checkpoint('picker');

    // A picked icon draws in the tab, and in search.
    await page.keyboard.type('rocket');
    await drawsIcon(page, choice, null, PATH_OF.rocket);
    await page.locator(`${choice}[aria-label=rocket]`).click();
    await page.keyboard.press('Escape');
    await page.locator('[data-wc=select-icon-popup]').waitFor({state: 'detached'});
    await drawsIcon(page, `${TAB}[aria-current=page]`, 'Alpha', PATH_OF.rocket);
    await checkpoint('picked');

    // The tabbed folder's own icon, picked in its titlebar, draws in the sidebar; in dark mode
    // with the sidebar's elevated color.
    await page.locator('[data-wc=changeable-item-icon]').first().click();
    await page.locator(choice).first().waitFor();
    assert.equal(await page.locator('[data-wc=select-icon-popup] input').inputValue(), 'tabs');
    await page.keyboard.type('rocket');
    await drawsIcon(page, choice, null, PATH_OF.rocket);
    await page.locator(`${choice}[aria-label=rocket]`).click();
    await page.keyboard.press('Escape');
    await page.locator('[data-wc=select-icon-popup]').waitFor({state: 'detached'});
    await drawsIcon(page, SIDEBAR_ROW, 'Tabs', PATH_OF.rocket);
    await page.emulateMedia({colorScheme: 'dark'});
    await settle();
    const color = await page.evaluate(([sel, start]) => [...document.querySelectorAll(sel)].find(e => e.textContent.trim() === 'Tabs')
      .querySelector(`svg path[d^="${start}"]`).closest('svg').style.color, [SIDEBAR_ROW, PATH_OF.rocket]);
    assert.match(color, /elevated/, 'the sidebar icon takes the elevated color: ' + color);
    await checkpoint('sidebar-dark');
  }
};
