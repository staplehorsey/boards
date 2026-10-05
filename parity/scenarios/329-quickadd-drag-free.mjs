import {drawWith, rest} from '../lib/ui.mjs';
// Dragging a quick-add arrow out to empty space draws a connector with a free
// end, selects it and opens its label for editing.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.keyboard.press('q');
    await settle();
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
    await rest(page);
    await checkpoint('released');
    await page.keyboard.type('Maybe');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await rest(page);
    await checkpoint('typed');
  }
};
