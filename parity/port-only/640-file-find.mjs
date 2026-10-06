// "Search in this board…" (file-find, defmod-f and the command menu): the search
// popup is limited to the open board's objects, and a result selects its object.
import {tool, rest} from '../lib/ui.mjs';
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    for (const [x, y, text] of [[500, 400, 'needle in a haystack'], [800, 600, 'something else']]) {
      await tool(page, 'Text');
      await page.mouse.click(x, y);
      await settle();
      await page.keyboard.type(text);
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.keyboard.press('Escape');
    await page.mouse.move(900, 850);
    await page.keyboard.press('ControlOrMeta+f');
    await settle();
    const field = page.locator('#search-views-popup input');
    if (!(await field.count())) throw new Error('defmod-f did not open the board search');
    const placeholder = await field.getAttribute('placeholder');
    if (!/Search in this board/.test(placeholder || '')) throw new Error('not scoped to the board: ' + placeholder);
    await page.keyboard.type('needle');
    await settle();
    await rest(page);
    const rows = await page.locator('#search-views-popup button:has(span)').allInnerTexts();
    if (!rows.some(r => /needle in a haystack/.test(r))) throw new Error('result missing: ' + JSON.stringify(rows));
    if (rows.some(r => /something else/.test(r))) throw new Error('a non-match is listed');
    await checkpoint('results', {doc: false});
    await page.locator('#search-views-popup button', {hasText: 'needle in a haystack'}).first().click();
    await settle();
    if (await page.locator('#search-views-popup').count()) throw new Error('the popup stayed open');
    await checkpoint('selected');
  }
};
