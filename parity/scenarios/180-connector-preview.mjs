import {drawWith, rest} from '../lib/ui.mjs';
// While a connector is being drawn it shows as the placeholder: a checkpoint
// mid-drag, from a shape to empty board, then onto a second shape.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 550], [950, 620]);
    await page.mouse.move(700, 300);
    await page.keyboard.press('c');
    await settle();
    await page.mouse.move(550, 435);
    await page.mouse.down();
    await page.mouse.move(750, 700, {steps: 10});
    await rest(page);
    await checkpoint('dragging-free', {doc: false});
    await page.mouse.move(900, 585, {steps: 10});
    await rest(page);
    await checkpoint('dragging-onto-shape', {doc: false});
    await page.mouse.up();
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('connected');
  }
};
