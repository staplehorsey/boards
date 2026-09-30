import {tool} from '../lib/ui.mjs';
// Place a sticky note, type into it, and leave editing.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Sticky note');
    await checkpoint('tool-selected', {doc: false});
    await page.mouse.click(1000, 650);
    await settle();
    await checkpoint('placed', {doc: false});
    await page.keyboard.type('Hello parity');
    await checkpoint('typed', {doc: false});
    await page.keyboard.press('Escape');
    await checkpoint('done');
  }
};
