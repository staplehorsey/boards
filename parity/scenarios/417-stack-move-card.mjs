import {rest} from '../lib/ui.mjs';
// A card dragged out of a stack becomes an ordinary card; one dragged into
// a stack takes a slot in it.
export default {
  async run({page, checkpoint, settle}) {
    await page.getByRole('button', {name: 'Close sidebar', exact: true}).click().catch(() => {});
    await page.locator('[aria-description="Card mode"]').first().click();
    await settle();
    await page.mouse.click(1200, 800);
    await page.keyboard.press('s');
    await settle();
    await page.mouse.click(500, 300);
    await settle();
    await page.keyboard.type('To do');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(534, 330);
    await settle();
    await page.mouse.click(534, 330);
    await settle();
    await page.keyboard.type('Moving');
    await page.keyboard.press('Escape');
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    // Drag it out to the right.
    await page.mouse.move(620, 420);
    await page.mouse.down();
    await page.mouse.move(900, 420, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('out');
    // And back into the stack.
    await page.mouse.move(1000, 420);
    await page.mouse.down();
    await page.mouse.move(640, 560, {steps: 8});
    await page.mouse.up();
    await settle();
    await page.mouse.move(1200, 800);
    await rest(page);
    await checkpoint('in');
  }
};
