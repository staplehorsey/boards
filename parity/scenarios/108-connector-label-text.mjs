import {drag, drawWith, rest} from '../lib/ui.mjs';
// Typing right after drawing a connector labels it: the text sits at the
// middle and the line breaks around it. A double click on a selected
// connector opens its label's editor again.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await drag(page, [550, 435], [900, 435]);
    await page.waitForTimeout(600);
    await page.keyboard.type('Hello');
    await settle();
    await checkpoint('typing', {doc: false});
    await page.keyboard.press('Shift+Enter');
    await page.keyboard.type('a longer second line');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('labelled');
    await page.mouse.click(620, 435);
    await settle();
    await page.waitForTimeout(400);
    await page.mouse.dblclick(620, 435);
    await settle();
    await rest(page);
    await checkpoint('editing', {doc: false});
  }
};
