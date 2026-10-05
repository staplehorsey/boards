import {drawWith, rest} from '../lib/ui.mjs';
// Escape while dragging a connector's end handle cancels the drag: the
// connector is as it was and still selected (the handle machine, PHh/yVc).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Diagram shapes', [680, 620], [780, 690]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await page.mouse.move(900, 435);
    await page.mouse.down();
    await page.mouse.move(730, 655, {steps: 16});
    await settle();
    await rest(page);
    await checkpoint('dragging', {doc: false});
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('cancelled');
  }
};
