// Undoing what placing a rectangle and typing into it did: the first undo takes the text back
// (the rectangle stays, selected, with its context bar), the second the rectangle, which leaves
// no context bar behind; redo brings the rectangle back.
import {tool, rest} from '../lib/ui.mjs';

const bar = page => page.evaluate(() => !!document.querySelector('[data-wc=contextbar]'));

export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click({timeout: 5000}).catch(() => {});
    await settle();
    await tool(page, 'Diagram shapes');
    await page.mouse.click(600, 450);
    await settle();
    await page.waitForFunction(() => document.activeElement?.isContentEditable);
    await page.keyboard.type('Hi');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Control+z');
    await settle();
    await rest(page);
    await checkpoint('text-undone');
    if (!(await bar(page))) throw new Error('no context bar for the rectangle after undoing its text');
    await page.keyboard.press('Control+z');
    await settle();
    await rest(page);
    await checkpoint('creation-undone');
    if (await bar(page)) throw new Error('a context bar is left after undoing the creation');
    await page.keyboard.press('Control+Shift+z');
    await settle();
    await rest(page);
    await checkpoint('redone');
  }
};
