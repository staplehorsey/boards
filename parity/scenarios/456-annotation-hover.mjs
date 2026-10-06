import {rest} from '../lib/ui.mjs';
// An annotation is hovered and picked by its box and by its arrow, and a move
// takes the arrow with it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.mouse.move(700, 500);
    await page.keyboard.press('w');
    await settle();
    await page.keyboard.press('a');
    await settle();
    await page.mouse.move(600, 300);
    await settle();
    await page.mouse.click(600, 300);
    await settle();
    await page.keyboard.type('Note');
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(592, 300);
    await settle();
    await rest(page);
    await checkpoint('hover-arrow', {doc: false});
    await page.mouse.click(592, 300);
    await settle();
    await rest(page);
    await checkpoint('selected');
    await page.mouse.move(540, 300);
    await page.mouse.down();
    await page.mouse.move(640, 400, {steps: 5});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1000, 900);
    await rest(page);
    await checkpoint('moved');
  }
};
