import {drawWith, rest, tool} from '../lib/ui.mjs';
// With the Pan tool, the pointer over a connector shows the pointer cursor
// and a press on it glides the view to the connector's far end instead of
// panning (clickable-in-pan-mode?, handle-nav-click); over a shape the press
// pans.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await drawWith(page, settle, 'Connector', [550, 435], [900, 435]);
    await page.waitForTimeout(400);
    await page.mouse.click(1100, 800);
    await settle();
    await tool(page, 'Pan');
    await settle();
    await page.mouse.move(700, 500, {steps: 4});
    await page.mouse.move(725, 435, {steps: 4});
    await settle();
    await rest(page);
    await checkpoint('over-connector', {doc: false});
    await page.mouse.down();
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('pressed-connector', {doc: false});
    await page.mouse.move(550, 435, {steps: 4});
    await page.mouse.down();
    await page.mouse.move(600, 485, {steps: 6});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('panned');
  }
};
