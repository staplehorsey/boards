import {items} from '../lib/doc.mjs';
import {drawWith} from '../lib/ui.mjs';
// Semantic audit checks (docs/SEMANTIC-AUDIT.md) that need an empty board. Each states what the
// reference does (found by parity/doc-audit.mjs and by hand); some FAIL while their finding stands.
export default {
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const failures = [];
    const check = async (id, what, test) => {
      try { const result = await test(); if (result !== true) failures.push(`${id}: ${what} (${result})`); }
      catch (e) { failures.push(`${id}: ${what}: ${String(e.message).split('\n')[0]}`); }
    };

    // B2: the copy an alt-arrow makes is above the shape it was made from (22-shape-alt-arrows:
    // reference orders 1, 2 and the connector 3; the port 1, 0 and 2).
    await check('B2', 'the alt-arrow copy is above its source', async () => {
      await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
      await page.keyboard.press('Alt+ArrowRight');
      await settle();
      await page.keyboard.type('Next');
      await page.keyboard.press('Escape');
      await settle();
      const shapes = (await items(page)).filter(i => i['item-type'] === 'object' && !i.deleted && i.data?.['object-type'] === 'shape')
        .sort((a, b) => a.data.rect.x - b.data.rect.x);
      const [source, copy] = shapes.map(s => s.data.order?.[0]);
      return copy > source || `source order ${source}, copy order ${copy}`;
    });

    // C1: what a board copies is in the original's format (data-whi-clipboard, EDN), so the original
    // and the port paste each other's objects.
    await check('C1', 'copied objects are on the clipboard as data-whi-clipboard', async () => {
      await page.keyboard.press('n');
      await page.mouse.click(700, 400);
      await page.waitForTimeout(800);
      await page.keyboard.type('abc');
      await page.keyboard.press('Escape');
      await page.waitForTimeout(500);
      await page.mouse.click(800, 450);
      await page.waitForTimeout(400);
      await page.keyboard.press('Control+c');
      await page.waitForTimeout(500);
      const html = await page.evaluate(async () => {
        const out = [];
        for (const it of await navigator.clipboard.read()) if (it.types.includes('text/html')) out.push(await (await it.getType('text/html')).text());
        return out.join('') || 'no html on the clipboard';
      });
      return /data-whi-clipboard/.test(html) || 'the html carries ' + (html.match(/data-[a-z-]+=/) || ['no data attribute'])[0];
    });

    // D8: what the table editor keeps in the table while a cell is open is not saved with it.
    await check('D8', 'a table being edited is saved without :edit-cell and :content', async () => {
      await page.keyboard.press('Escape');
      await page.mouse.move(700, 500);
      await page.keyboard.press('w');
      await settle();
      await page.keyboard.press('e');
      await settle();
      await page.getByText('Table', {exact: true}).first().click();
      await settle();
      await page.mouse.move(400, 300);
      await page.mouse.click(400, 300);
      await settle();
      await page.mouse.dblclick(440, 360);
      await settle();
      await page.keyboard.type('One');
      await settle();
      const table = (await items(page)).find(i => i['item-type'] === 'object' && !i.deleted && i.data?.['object-type'] === 'fresh-table');
      const keys = Object.keys(table?.data ?? {}).filter(k => k === 'edit-cell' || k === 'content');
      return keys.length === 0 || 'saved with ' + keys.join(', ');
    });

    // D10: a link in a text object has a hitbox, so a click on it can open it (132-paste-markdown-board).
    await check('D10', 'a pasted link has a hitbox', async () => {
      await page.keyboard.press('Escape');
      await page.evaluate(() => navigator.clipboard.writeText('Some **bold** and [docs](https://d.com)'));
      await page.mouse.click(1000, 800);
      await settle();
      await page.keyboard.press('ControlOrMeta+v');
      await settle();
      const text = (await items(page)).find(i => i['item-type'] === 'object' && !i.deleted && i.data?.['object-type'] === 'text');
      const boxes = text?.data?.hitboxes; return ((boxes?.rep ?? boxes)?.length > 0) || 'hitboxes: ' + JSON.stringify(text?.data?.hitboxes);
    });

    if (failures.length) throw new Error(failures.length + ' audit checks fail: ' + failures.join(' | '));
  }
};
