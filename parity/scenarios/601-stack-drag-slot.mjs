import {rest} from '../lib/ui.mjs';
// A card dragged out of a stack leaves the others closed up; dragged over the
// stack it takes a slot, shown as a placeholder where it would land. The
// stack's bottom button and the default card color are on its bar.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 900);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.click(500, 140);
    await settle();
    await page.keyboard.type('Backlog');
    await page.keyboard.press('Escape');
    await settle();
    for (const title of ['One', 'Two', 'Three', 'Four', 'Five', 'Six']) {
      await page.mouse.move(534, 170);
      await settle();
      await page.mouse.click(534, 170);
      await settle();
      await page.keyboard.type(title);
      await page.keyboard.press('Escape');
      await settle();
    }
    await page.mouse.move(1200, 900);
    await rest(page);
    await checkpoint('full');
    await page.mouse.move(620, 720);
    await rest(page);
    await checkpoint('more-hover', {doc: false});
    await page.mouse.click(1200, 900);
    await settle();
    await page.mouse.move(600, 260);
    await page.mouse.down();
    await page.mouse.move(700, 300, {steps: 5});
    await page.mouse.move(1000, 400, {steps: 8});
    await rest(page);
    await checkpoint('out', {doc: false});
    await page.mouse.move(640, 450, {steps: 8});
    await rest(page);
    await checkpoint('over', {doc: false});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1200, 900);
    await rest(page);
    await checkpoint('dropped');
  }
};
