import {drawWith, rest} from '../lib/ui.mjs';
// Dragging a quick-add arrow of a selected shape draws a connector out of
// that side instead: onto another shape it attaches there, and its label
// opens.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('q');
    await settle();
    await drawWith(page, settle, 'Diagram shapes', [850, 600], [970, 670]);
    await drawWith(page, settle, 'Diagram shapes', [500, 400], [620, 470]);
    await rest(page);
    const box = await page.locator('[data-wc="quickadd-connector-right"]').first().boundingBox();
    const x = box.x + box.width / 2, y = box.y + box.height / 2;
    await page.mouse.move(x, y);
    await page.mouse.down();
    await page.mouse.move(x + 100, y + 50, {steps: 6});
    await page.mouse.move(905, 630, {steps: 8});
    await settle();
    await page.mouse.up();
    await settle();
    await page.keyboard.type('Yes');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(300, 850);
    await rest(page);
    await checkpoint('connected');
  }
};
