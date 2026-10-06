import {tool, rest} from '../lib/ui.mjs';
// A text object with headings, a paragraph and a code block, as typed with
// the markdown shortcuts: its layout and drawing.
export default {
  fixture: 'basic',
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await tool(page, 'Text');
    await page.mouse.click(900, 300);
    await settle();
    for (const t of ['# Big head', 'plain para', '## Mid head', '### Small head', '```', 'code line']) {
      await page.keyboard.type(t);
      await page.keyboard.press('Enter');
    }
    await page.keyboard.type('x');
    await settle();
    await rest(page);
    await checkpoint('editing');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.click(300, 700);
    await rest(page);
    await checkpoint('done');
  }
};
