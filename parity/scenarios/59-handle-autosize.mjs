import {tool, drag, rest} from '../lib/ui.mjs';
// Widening a text fixes its width; a double click on its handle sizes it to
// its content again.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await page.mouse.click(700, 650);
    await settle();
    await page.keyboard.type('Hello text');
    await page.keyboard.press('Escape');
    await settle();
    await drag(page, [771, 648], [871, 648]);
    await settle();
    await rest(page);
    await checkpoint('widened');
    await page.mouse.dblclick(876, 648);
    await settle();
    await rest(page);
    await checkpoint('autosized');
  }
};
