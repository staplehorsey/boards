import {drawWith, rest, tool} from '../lib/ui.mjs';
// A connector while it is drawn: the preview, C pressed meanwhile (which
// doesn't switch the mode), and where the end lands near an object's edge.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 500], [950, 570]);
    await tool(page, 'Connector');
    await page.mouse.move(550, 435);
    await page.mouse.down();
    await page.mouse.move(800, 480, {steps: 10});
    await page.mouse.move(903, 540, {steps: 5});
    await settle();
    await rest(page);
    await checkpoint('drawing');
    await page.keyboard.press('c');
    await settle();
    await page.mouse.move(906, 574, {steps: 3});
    await settle();
    await rest(page);
    await checkpoint('near-edge', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('added');
    await tool(page, 'Connector');
    await settle();
    await page.keyboard.press('c');
    await settle();
    await rest(page);
    await checkpoint('toggled', {doc: false});
  }
};
