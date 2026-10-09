import {items} from '../lib/doc.mjs';
import {drawWith, place} from '../lib/ui.mjs';
// Semantic audit checks (docs/SEMANTIC-AUDIT.md) on what boards store, each stating what the reference
// does (found by parity/doc-audit.mjs). Some FAIL while their finding stands; the scenario runs all
// of them and reports every failure at the end.
export default {
  fixture: 'basic',
  async run({page, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    const failures = [];
    const check = async (id, what, test) => {
      try { const result = await test(); if (result !== true) failures.push(`${id}: ${what} (${result})`); }
      catch (e) { failures.push(`${id}: ${what}: ${String(e.message).split('\n')[0]}`); }
    };
    const live = async type => (await items(page)).filter(i => i['item-type'] === 'object' && !i.deleted && i.data?.['object-type'] === type);

    // B4: a drag that starts 4px inside an edge of a note moves it (the resize handle is the edge itself).
    await check('B4', 'a drag from just inside the edge moves the note', async () => {
      await page.keyboard.press('Escape');
      await place(page, settle, 'Sticky note', 1100, 700);
      const [note] = (await live('simple-note')).filter(n => n.data.rect.x > 900);
      const {x, y, width, height} = note.data.rect;
      await page.mouse.move(x + 4, y + height / 2);
      await page.mouse.down();
      await page.mouse.move(x + 104, y + height / 2 + 50, {steps: 5});
      await page.mouse.up();
      await settle();
      const [after] = (await live('simple-note')).filter(n => n['item-id'] === note['item-id']);
      return after.data.rect.width === width || `resized to ${after.data.rect.width} wide`;
    });

    // B1: pasting a style makes it the board's default style for that kind of shape (105-paste-style).
    await check('B1', 'paste style saves the board default style', async () => {
      await drawWith(page, settle, 'Diagram shapes', [600, 400], [760, 500]);
      await drawWith(page, settle, 'Diagram shapes', [900, 400], [1060, 500]);
      await page.mouse.click(680, 410);
      await settle();
      await page.waitForTimeout(400);
      await page.locator('[data-wc="contextbar"] [aria-label="color"]').first().click();
      await settle();
      await page.locator('[data-wc="contextbar"] [aria-label="Blue"]').first().click();
      await settle();
      await page.keyboard.press('ControlOrMeta+Alt+c');
      await settle();
      await page.keyboard.press('Escape');
      await page.mouse.click(980, 410);
      await settle();
      await page.keyboard.press('ControlOrMeta+Alt+v');
      await settle();
      await page.keyboard.press('Escape');
      await settle();
      const file = (await items(page)).find(i => i['item-type'] === 'file' && i.data?.['default-style']);
      return !!file || 'the board has no :default-style';
    });

    // B3: a duplicated card is titled "<title> (copy)" (490-card-duplicate).
    await check('B3', 'a duplicated card is titled with (copy)', async () => {
      await page.locator('[aria-description="Card mode"]').first().click();
      await settle();
      await page.mouse.dblclick(400, 700);
      await settle();
      await page.keyboard.type('Original');
      await page.keyboard.press('Escape');
      await settle();
      await page.keyboard.press('ControlOrMeta+d');
      await settle();
      const titles = JSON.stringify((await items(page)).filter(i => i['item-type'] === 'task' && !i.deleted).map(i => i.data?.title));
      return /Original \(copy\)/.test(titles) || titles;
    });

    if (failures.length) throw new Error(failures.length + ' audit checks fail: ' + failures.join(' | '));
  }
};
