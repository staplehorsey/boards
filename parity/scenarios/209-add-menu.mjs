import {rest} from '../lib/ui.mjs';
// The All tools menu: "/" opens it, typing searches the tools and enter picks
// the focused one; its Diagram shapes item lists the shapes, the arrows move
// the focus, and enter picks that shape.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('/');
    await settle();
    await rest(page);
    await checkpoint('open', {doc: false});
    await page.keyboard.type('sti');
    await settle();
    await checkpoint('search', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('picked', {doc: false});
    await page.keyboard.press('Escape');
    await page.mouse.move(700, 500);
    await page.keyboard.press('/');
    await settle();
    await page.getByText('Diagram shapes', {exact: true}).click();
    await settle();
    await rest(page);
    await checkpoint('shapes', {doc: false});
    await page.keyboard.press('ArrowDown');
    await page.keyboard.press('ArrowDown');
    await settle();
    await checkpoint('focused', {doc: false});
    await page.keyboard.press('Enter');
    await settle();
    await rest(page);
    await checkpoint('shape-tool', {doc: false});
  }
};
