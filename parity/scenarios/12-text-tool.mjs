import {tool, rest} from '../lib/ui.mjs';
// Place a text object and type into it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await page.mouse.click(700, 650);
    await settle();
    await page.keyboard.type('Hello text');
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('done');
  }
};
