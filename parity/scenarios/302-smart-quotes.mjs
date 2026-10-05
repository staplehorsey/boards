import {tool, rest} from '../lib/ui.mjs';
// Quotes typed in a note become curly ones that open or close by what is
// before them, and a delimiter typed over a selection wraps it (undo takes
// the wrap back).
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await page.mouse.click(1000, 650);
    await settle();
    await page.keyboard.type(`"hi" and 'yo' (it's) [x"y] "'a'" `);
    await settle();
    await rest(page);
    await checkpoint('quotes');
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.type('(');
    await settle();
    await rest(page);
    await checkpoint('wrapped');
    await page.keyboard.press('ControlOrMeta+z');
    await settle();
    await rest(page);
    await checkpoint('undone');
  }
};
