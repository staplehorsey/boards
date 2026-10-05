import {drawWith, rest, tool} from '../lib/ui.mjs';
// Escape while drawing a connector drops it and leaves the connector tool.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await tool(page, 'Connector');
    await page.mouse.move(550, 435);
    await page.mouse.down();
    await page.mouse.move(800, 435, {steps: 10});
    await page.mouse.move(900, 435, {steps: 5});
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(910, 440, {steps: 3});
    await page.mouse.up();
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('cancelled');
  }
};
