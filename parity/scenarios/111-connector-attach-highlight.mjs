import {drawWith, tool} from '../lib/ui.mjs';
// With the connector tool, the object under the pointer is outlined, also
// while dragging out the connector (the object it would attach to).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [600, 470]);
    await drawWith(page, settle, 'Diagram shapes', [850, 400], [950, 470]);
    await tool(page, 'Connector');
    await page.mouse.move(540, 430, {steps: 5});
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('hover', {doc: false});
    await page.mouse.move(550, 435);
    await page.mouse.down();
    await page.mouse.move(800, 435, {steps: 10});
    await page.mouse.move(890, 430, {steps: 5});
    await settle();
    await page.waitForTimeout(300);
    await checkpoint('dragging', {doc: false});
    await page.mouse.up();
    await settle();
  }
};
