import {drawWith, rest} from '../lib/ui.mjs';
// While a sticky is dragged over a section it would join, the section is
// highlighted, and nothing else under the pointer is (MMg).
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await drawWith(page, settle, 'Section', [500, 300], [1000, 650]);
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(100, 400);
    await page.keyboard.press('n');
    await settle();
    await page.mouse.move(100, 402);
    await settle();
    await page.mouse.click(100, 402);
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(120, 420);
    await page.mouse.down();
    await page.mouse.move(300, 480, {steps: 8});
    await page.mouse.move(600, 520, {steps: 8});
    await settle();
    await rest(page);
    await checkpoint('over-section', {doc: false});
    await page.mouse.up();
    await settle();
    await rest(page);
    await checkpoint('dropped');
  }
};
